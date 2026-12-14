package com.ameer.amizok.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.ameer.amizok.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/** HTTP failure that preserves the server status and machine-readable error code. */
class ApiHttpException(
    val statusCode: Int,
    val errorCode: String,
    message: String
) : IOException(message)

/**
 * Network layer for the AMIZOK Cloudflare Worker.
 * The base URL stays empty until the Worker is deployed; demo mode keeps working meanwhile.
 */
class AmizokApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val baseUrl = BuildConfig.AMIZOK_API_BASE_URL.trim().trimEnd('/')
    private val sessionStore = SecureSessionStore(appContext)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    val isConfigured: Boolean get() = baseUrl.startsWith("https://")
    val isSignedIn: Boolean get() = !sessionStore.getToken().isNullOrBlank()
    fun bearerToken(): String? = sessionStore.getToken()
    fun mediaUrl(path: String): String = if (path.startsWith("http")) path else baseUrl + path

    fun signOut() {
        sessionStore.clear()
    }

    /**
     * Keep retry identifiers across Activity recreation and process death.
     * Only a SHA-256 fingerprint and the random request ID are persisted; message
     * text and payment details are never written to this preferences file.
     */
    private fun pendingOperationStorageKey(operation: String, fingerprint: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((operation + "\u0000" + fingerprint).toByteArray(Charsets.UTF_8))
        val hash = digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return "v1:$hash"
    }

    private fun pendingOperationIdempotencyKey(operation: String, fingerprint: String): String {
        val preferences = appContext.getSharedPreferences("amizok_pending_operations", Context.MODE_PRIVATE)
        val storageKey = pendingOperationStorageKey(operation, fingerprint)
        val existing = preferences.getString(storageKey, null)
        if (existing != null && existing.matches(Regex("^[A-Za-z0-9_-]{12,80}$"))) return existing

        val created = UUID.randomUUID().toString()
        if (!preferences.edit().putString(storageKey, created).commit()) {
            throw IOException("تعذر حفظ مفتاح إعادة المحاولة على الجهاز. حاول مرة ثانية.")
        }
        return created
    }

    private fun clearPendingOperationIdempotencyKey(
        operation: String,
        fingerprint: String,
        idempotencyKey: String
    ) {
        val preferences = appContext.getSharedPreferences("amizok_pending_operations", Context.MODE_PRIVATE)
        val storageKey = pendingOperationStorageKey(operation, fingerprint)
        if (preferences.getString(storageKey, null) == idempotencyKey) {
            preferences.edit().remove(storageKey).commit()
        }
    }

    fun messageIdempotencyKey(conversationId: String, body: String): String =
        pendingOperationIdempotencyKey("message:$conversationId", body)

    fun clearMessageIdempotencyKey(conversationId: String, body: String, key: String) =
        clearPendingOperationIdempotencyKey("message:$conversationId", body, key)

    fun adPaymentIdempotencyKey(campaignId: String, amountIqd: Int, method: String): String =
        pendingOperationIdempotencyKey("ad-payment:$campaignId", "$amountIqd:$method")

    fun clearAdPaymentIdempotencyKey(campaignId: String, amountIqd: Int, method: String, key: String) =
        clearPendingOperationIdempotencyKey("ad-payment:$campaignId", "$amountIqd:$method", key)

    fun giftIdempotencyKey(recipientHandle: String, giftCode: String): String =
        pendingOperationIdempotencyKey(
            "wallet-gift",
            "${recipientHandle.removePrefix("@").trim().lowercase()}:$giftCode"
        )

    fun clearGiftIdempotencyKey(recipientHandle: String, giftCode: String, key: String) =
        clearPendingOperationIdempotencyKey(
            "wallet-gift",
            "${recipientHandle.removePrefix("@").trim().lowercase()}:$giftCode",
            key
        )

    suspend fun register(handle: String, displayName: String, email: String?, password: String): JSONObject {
        val payload = JSONObject()
            .put("handle", handle)
            .put("displayName", displayName)
            .put("password", password)
        if (!email.isNullOrBlank()) payload.put("email", email)
        return execute("/auth/register", "POST", jsonBody(payload)).also(::saveToken)
    }

    suspend fun login(identity: String, password: String): JSONObject {
        val payload = JSONObject().put("identity", identity).put("password", password)
        return execute("/auth/login", "POST", jsonBody(payload)).also(::saveToken)
    }

    suspend fun googleNonce(): String {
        val nonce = execute(
            "/auth/google/nonce",
            "POST",
            jsonBody(JSONObject()),
            callTimeoutSeconds = 12
        ).optString("nonce").trim()
        if (nonce.length !in 20..200) {
            throw IOException("خادم AMIZOK لم يرجّع رمز تحقق صالحاً لتسجيل Google.")
        }
        return nonce
    }

    suspend fun loginWithGoogle(idToken: String, nonce: String): JSONObject {
        if (idToken.isBlank() || idToken.length > 12000 || nonce.length !in 20..200) {
            throw IOException("بيانات تسجيل Google غير مكتملة. حاول تسجيل الدخول مرة ثانية.")
        }
        return execute(
            "/auth/google",
            "POST",
            jsonBody(JSONObject().put("idToken", idToken).put("nonce", nonce)),
            callTimeoutSeconds = 25
        ).also(::saveToken)
    }

    suspend fun currentUser(): JSONObject = execute("/auth/me")

    suspend fun changePassword(currentPassword: String, newPassword: String): JSONObject {
        if (currentPassword.isBlank()) throw IOException("اكتب كلمة المرور الحالية.")
        if (newPassword.length !in 8..128) throw IOException("كلمة المرور الجديدة يجب أن تكون بين 8 و128 حرفاً.")
        if (currentPassword == newPassword) throw IOException("اختر كلمة مرور جديدة مختلفة عن الحالية.")
        return execute("/auth/change-password", "POST", jsonBody(JSONObject()
            .put("currentPassword", currentPassword)
            .put("newPassword", newPassword)))
    }

    suspend fun deleteAccount(password: String): JSONObject {
        if (password.isBlank()) throw IOException("اكتب كلمة المرور الحالية.")
        return execute("/account", "DELETE", jsonBody(JSONObject().put("password", password))).also { signOut() }
    }

    suspend fun deleteAccountWithGoogle(idToken: String, nonce: String): JSONObject {
        if (idToken.isBlank() || idToken.length > 12000 || nonce.length !in 20..200) {
            throw IOException("بيانات تحقق Google غير مكتملة. حاول مرة ثانية.")
        }
        return execute("/account", "DELETE", jsonBody(
            JSONObject().put("idToken", idToken).put("nonce", nonce)
        )).also { signOut() }
    }

    suspend fun uploadAvatar(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val mime = appContext.contentResolver.getType(uri)?.lowercase()
            ?: throw IOException("تعذر تحديد نوع الصورة.")
        if (mime !in setOf("image/jpeg","image/png","image/webp")) throw IOException("اختر صورة JPG أو PNG أو WebP.")
        val maxBytes = 5 * 1024 * 1024
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw IOException("حجم الصورة يجب ألا يتجاوز 5 ميغابايت.")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IOException("تعذر قراءة الصورة.")
        if (bytes.isEmpty()) throw IOException("ملف الصورة فارغ.")
        execute("/profile/avatar", "POST", bytes.toRequestBody(mime.toMediaType()))
    }

    suspend fun updateProfile(displayName: String? = null, bio: String? = null, isPrivate: Boolean? = null): JSONObject {
        val payload = JSONObject()
        if (displayName != null) payload.put("displayName", displayName)
        if (bio != null) payload.put("bio", bio)
        if (isPrivate != null) payload.put("isPrivate", isPrivate)
        return execute("/profile", "POST", jsonBody(payload))
    }

    suspend fun feed(followingOnly: Boolean = false): List<VideoItem> {
        val suffix = if (followingOnly) "?tab=following" else ""
        val response = execute("/feed$suffix")
        val array = response.optJSONArray("videos") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val mediaPath = item.optString("media_url")
            VideoItem(
                id = item.optString("id"),
                creator = item.optString("display_name", item.optString("handle")),
                handle = "@" + item.optString("handle"),
                caption = item.optString("caption"),
                music = "الصوت الأصلي",
                likes = item.optLong("like_count").toString(),
                comments = item.optLong("comment_count").toString(),
                shares = item.optLong("share_count").toString(),
                backgroundStart = 0xFF32104D,
                backgroundEnd = 0xFF101D43,
                videoUri = if (mediaPath.isNotBlank()) mediaUrl(mediaPath) else null,
                likedByMe = item.optInt("liked") == 1,
                mediaType = item.optString("media_type", "video")
            )
        }
    }

    suspend fun search(query: String): JSONObject = execute("/search?q=${enc(query)}")

    suspend fun userProfile(handle: String): JSONObject =
        execute("/users/${enc(handle.removePrefix("@"))}")

    suspend fun searchVideos(query: String): List<VideoItem> {
        val response = execute("/search?q=${enc(query)}")
        return parseVideos(response.optJSONArray("videos") ?: JSONArray())
    }

    suspend fun searchUsers(query: String): JSONArray =
        execute("/search?q=${enc(query)}").optJSONArray("users") ?: JSONArray()

    suspend fun trending(): List<VideoItem> {
        val response = execute("/trending")
        return parseVideos(response.optJSONArray("videos") ?: JSONArray())
    }

    suspend fun like(videoId: String, liked: Boolean): JSONObject =
        execute("/videos/${enc(videoId)}/like", if (liked) "POST" else "DELETE", if (liked) jsonBody(JSONObject()) else null)

    suspend fun save(videoId: String, saved: Boolean): JSONObject =
        execute("/videos/${enc(videoId)}/save", if (saved) "POST" else "DELETE", if (saved) jsonBody(JSONObject()) else null)

    suspend fun savedVideos(): List<VideoItem> {
        val response = execute("/saved")
        return parseVideos(response.optJSONArray("videos") ?: JSONArray())
    }

    suspend fun profileContent(tab: String, sort: String = "latest"): List<VideoItem> {
        val response = execute("/profile/content?tab=${enc(tab)}&sort=${enc(sort)}")
        return parseVideos(response.optJSONArray("videos") ?: JSONArray())
    }

    suspend fun historyVideos(): List<VideoItem> {
        val response = execute("/history")
        return parseVideos(response.optJSONArray("videos") ?: JSONArray())
    }

    suspend fun removeHistoryVideo(videoId: String): JSONObject =
        execute("/history/${enc(videoId)}", "DELETE", jsonBody(JSONObject()))

    suspend fun clearHistory(): JSONObject =
        execute("/history", "DELETE", jsonBody(JSONObject()))

    suspend fun follow(handle: String, following: Boolean): JSONObject =
        execute("/follow", if (following) "POST" else "DELETE", jsonBody(JSONObject().put("handle", handle)))

    suspend fun comments(videoId: String): JSONArray =
        execute("/videos/${enc(videoId)}/comments").optJSONArray("comments") ?: JSONArray()

    suspend fun addComment(videoId: String, body: String, parentId: String? = null): JSONObject {
        val payload = JSONObject().put("body", body)
        if (parentId != null) payload.put("parentId", parentId)
        return execute("/videos/${enc(videoId)}/comments", "POST", jsonBody(payload))
    }

    suspend fun deleteComment(videoId: String, commentId: String): JSONObject =
        execute("/videos/${enc(videoId)}/comments/${enc(commentId)}", "DELETE", jsonBody(JSONObject()))

    suspend fun respondFollowRequest(handle: String, accept: Boolean): JSONObject =
        execute("/follow/requests", "POST", jsonBody(JSONObject()
            .put("handle",handle)
            .put("action",if (accept) "accept" else "decline")))

    suspend fun notifications(): JSONArray =
        execute("/notifications").optJSONArray("notifications") ?: JSONArray()
    suspend fun notificationsPage(beforeCreatedAt: String? = null, beforeId: String? = null): JSONObject {
        val cursorPath = if (!beforeCreatedAt.isNullOrBlank() && !beforeId.isNullOrBlank()) {
            "/notifications?before=${enc(beforeCreatedAt)}&beforeId=${enc(beforeId)}"
        } else "/notifications"
        return execute(cursorPath)
    }


    suspend fun followRequests(): JSONArray =
        execute("/follow/requests").optJSONArray("requests") ?: JSONArray()

    suspend fun markNotificationsRead(id: String? = null): JSONObject {
        val payload = JSONObject()
        if (id != null) payload.put("id", id)
        return execute("/notifications/read", "POST", jsonBody(payload))
    }

    suspend fun clearNotifications(): JSONObject =
        execute("/notifications", "DELETE")

    suspend fun conversations(): JSONArray =
        execute("/conversations").optJSONArray("conversations") ?: JSONArray()

    suspend fun startConversation(handle: String): JSONObject =
        execute("/conversations", "POST", jsonBody(JSONObject().put("handle", handle)))

    suspend fun deleteConversation(conversationId: String): JSONObject =
        execute("/conversations/${enc(conversationId)}", "DELETE")

    suspend fun messages(conversationId: String): JSONArray =
        execute("/conversations/${enc(conversationId)}/messages").optJSONArray("messages") ?: JSONArray()

    suspend fun sendMessage(conversationId: String, body: String, clientMessageId: String): JSONObject =
        execute("/conversations/${enc(conversationId)}/messages", "POST", jsonBody(JSONObject()
            .put("body", body).put("clientMessageId", clientMessageId)))

    suspend fun report(targetType: String, targetId: String, reason: String): JSONObject =
        execute("/reports", "POST", jsonBody(JSONObject()
            .put("targetType", targetType)
            .put("targetId", targetId)
            .put("reason", reason)))

    suspend fun block(handle: String, blocked: Boolean): JSONObject =
        execute("/blocks", if (blocked) "POST" else "DELETE", jsonBody(JSONObject().put("handle", handle)))

    suspend fun blockedUsers(): JSONArray =
        execute("/blocks").optJSONArray("users") ?: JSONArray()

    suspend fun recordView(videoId: String, watchedMs: Long): JSONObject =
        execute("/videos/${enc(videoId)}/view", "POST", jsonBody(JSONObject().put("watchedMs", watchedMs)))

    suspend fun recordShare(videoId: String): JSONObject =
        execute("/videos/${enc(videoId)}/share", "POST", jsonBody(JSONObject()))

    suspend fun repost(videoId: String, enabled: Boolean): JSONObject =
        execute("/videos/${enc(videoId)}/repost", if (enabled) "POST" else "DELETE", jsonBody(JSONObject()))

    suspend fun creatorAnalytics(): JSONObject = execute("/creator/analytics")

    suspend fun creatorVisitors(): JSONArray =
        execute("/creator/visitors").optJSONArray("visitors") ?: JSONArray()

    suspend fun adminOverview(): JSONObject = execute("/admin/overview")

    suspend fun suspendUser(userId: String, suspended: Boolean): JSONObject =
        execute("/admin/users/${enc(userId)}/suspend", "POST", jsonBody(JSONObject().put("suspended", suspended)))

    suspend fun moderateReport(reportId: String, status: String): JSONObject =
        execute("/admin/reports/${enc(reportId)}", "POST", jsonBody(JSONObject().put("status", status)))

    suspend fun advertiserProfile(): JSONObject = execute("/advertiser/me")

    suspend fun applyAdvertiser(businessName: String, category: String, phone: String, contactUrl: String, province: String): JSONObject =
        execute("/advertiser/apply","POST",jsonBody(JSONObject()
            .put("businessName",businessName).put("category",category).put("phone",phone)
            .put("contactUrl",contactUrl).put("province",province)))

    fun adCampaignIdempotencyKey(
        title: String, description: String, mediaType: String, mediaUrl: String,
        destinationUrl: String, contactPhone: String, targetProvince: String, packageDays: Int
    ): String = pendingOperationIdempotencyKey(
        "ad-campaign",
        listOf(title.trim(),description.trim(),mediaType,mediaUrl.trim(),destinationUrl.trim(),
            contactPhone.trim(),targetProvince,packageDays.toString()).joinToString("\u0000")
    )

    fun clearAdCampaignIdempotencyKey(
        title: String, description: String, mediaType: String, mediaUrl: String,
        destinationUrl: String, contactPhone: String, targetProvince: String, packageDays: Int, key: String
    ) = clearPendingOperationIdempotencyKey(
        "ad-campaign",
        listOf(title.trim(),description.trim(),mediaType,mediaUrl.trim(),destinationUrl.trim(),
            contactPhone.trim(),targetProvince,packageDays.toString()).joinToString("\u0000"),
        key
    )

    suspend fun createAdCampaign(title: String, description: String, mediaType: String, mediaUrl: String,
        destinationUrl: String, contactPhone: String, targetProvince: String, packageDays: Int,
        idempotencyKey: String): JSONObject =
        execute("/advertiser/campaigns","POST",jsonBody(JSONObject()
            .put("title",title).put("description",description).put("mediaType",mediaType)
            .put("mediaUrl",mediaUrl).put("destinationUrl",destinationUrl).put("contactPhone",contactPhone)
            .put("targetProvince",targetProvince).put("packageDays",packageDays)
            .put("idempotencyKey",idempotencyKey)))

    suspend fun adminAdvertising(): JSONObject = execute("/admin/advertising")

    suspend fun reviewAdvertiser(userId: String, status: String, note: String = ""): JSONObject =
        execute("/admin/advertisers/${enc(userId)}/review","POST",jsonBody(JSONObject().put("status",status).put("note",note)))

    suspend fun reviewAdCampaign(campaignId: String, status: String, note: String = "", priceIqd: Int = 0): JSONObject =
        execute("/admin/campaigns/${enc(campaignId)}/review","POST",jsonBody(JSONObject().put("status",status).put("note",note).put("priceIqd",priceIqd)))

    fun platformExpenseIdempotencyKey(amountIqd: Int, category: String, note: String): String =
        pendingOperationIdempotencyKey("platform-expense", "$amountIqd:${category.trim()}:${note.trim()}")

    fun clearPlatformExpenseIdempotencyKey(amountIqd: Int, category: String, note: String, key: String) =
        clearPendingOperationIdempotencyKey("platform-expense", "$amountIqd:${category.trim()}:${note.trim()}", key)

    suspend fun recordPlatformExpense(amountIqd: Int, category: String, note: String = "", idempotencyKey: String): JSONObject =
        execute("/admin/expenses","POST",jsonBody(JSONObject().put("amountIqd",amountIqd).put("category",category).put("note",note).put("idempotencyKey",idempotencyKey)))

    suspend fun recordAdPayment(campaignId: String, amountIqd: Int, method: String, idempotencyKey: String, reference: String = "", note: String = ""): JSONObject =
        execute("/admin/campaigns/${enc(campaignId)}/payment","POST",jsonBody(JSONObject()
            .put("amountIqd",amountIqd).put("method",method).put("idempotencyKey",idempotencyKey)
            .put("reference",reference).put("note",note)))

    suspend fun activeAds(province: String): JSONArray =
        execute("/ads/active?province=${enc(province)}").optJSONArray("ads") ?: JSONArray()

    suspend fun recordAdEvent(campaignId: String, event: String): JSONObject =
        execute("/ads/${enc(campaignId)}/${enc(event)}","POST",jsonBody(JSONObject()))

    suspend fun moderateVideo(videoId: String, status: String): JSONObject =
        execute("/admin/videos/${enc(videoId)}/moderate", "POST", jsonBody(JSONObject().put("status", status)))

    suspend fun deleteVideo(videoId: String): JSONObject =
        execute("/videos/${enc(videoId)}", "DELETE", jsonBody(JSONObject()))




    suspend fun subscriptionPlans(handle: String): JSONArray =
        execute("/subscription-plans?handle=${enc(handle)}").optJSONArray("plans") ?: JSONArray()

    suspend fun saveSubscriptionPlan(title: String, description: String, monthlyPriceMinor: Int, perks: List<String>): JSONObject =
        execute("/creator/subscription-plan","POST",jsonBody(JSONObject()
            .put("title",title).put("description",description)
            .put("monthlyPriceMinor",monthlyPriceMinor).put("perks",JSONArray(perks))))

    suspend fun disableSubscriptionPlan(): JSONObject =
        execute("/creator/subscription-plan","DELETE")

    suspend fun startSubscriptionCheckout(creatorHandle: String): JSONObject =
        execute("/subscriptions/checkout","POST",jsonBody(JSONObject().put("creatorHandle",creatorHandle)))

    suspend fun wallet(beforeCreatedAt: String? = null, beforeId: String? = null): JSONObject {
        val cursorPath = if (!beforeCreatedAt.isNullOrBlank() && !beforeId.isNullOrBlank()) {
            "/wallet?before=${enc(beforeCreatedAt)}&beforeId=${enc(beforeId)}"
        } else "/wallet"
        return execute(cursorPath)
    }

    suspend fun sendGift(recipientHandle: String, giftCode: String, idempotencyKey: String): JSONObject =
        execute("/wallet/gifts", "POST", jsonBody(JSONObject()
            .put("recipientHandle",recipientHandle)
            .put("giftCode",giftCode)
            .put("idempotencyKey",idempotencyKey)))

    suspend fun stories(): JSONArray =
        execute("/stories").optJSONArray("stories") ?: JSONArray()

    suspend fun recordStoryView(storyId: String): JSONObject =
        execute("/stories/${enc(storyId)}/view", "POST", jsonBody(JSONObject()))

    suspend fun storyViews(storyId: String): JSONArray =
        execute("/stories/${enc(storyId)}/views").optJSONArray("views") ?: JSONArray()

    suspend fun deleteStory(storyId: String): JSONObject =
        execute("/stories/${enc(storyId)}", "DELETE", jsonBody(JSONObject()))

    private suspend fun uploadMediaUri(
        uri: Uri,
        path: String,
        maxBytes: Long,
        defaultMime: String,
        allowedMimes: Set<String>,
        tooLargeMessage: String,
        readErrorMessage: String,
        invalidMimeMessage: String
    ): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        val mime = (appContext.contentResolver.getType(uri) ?: defaultMime)
            .lowercase()
            .substringBefore(';')
        if (mime !in allowedMimes) throw IOException(invalidMimeMessage)

        // Photo Picker providers may not expose AssetFileDescriptor.length.
        // Stage the selected content once to guarantee an exact HTTP Content-Length.
        val stagedFile = java.io.File.createTempFile("amizok-upload-", ".bin", appContext.cacheDir)
        try {
            var totalBytes = 0L
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException(readErrorMessage)
            input.use { source ->
                stagedFile.outputStream().buffered().use { destination ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > maxBytes) throw IOException(tooLargeMessage)
                        destination.write(buffer, 0, count)
                    }
                }
            }
            if (totalBytes <= 0L) throw IOException("الملف المحدد فارغ أو تعذرت قراءته.")
            execute(path, "POST", stagedFile.asRequestBody(mime.toMediaType()))
        } finally {
            stagedFile.delete()
        }
    }

    suspend fun uploadAdvertiserMedia(uri: Uri): JSONObject = uploadMediaUri(
        uri = uri,
        path = "/advertiser/media",
        maxBytes = 30L * 1024L * 1024L,
        defaultMime = "image/jpeg",
        allowedMimes = setOf("image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm", "video/quicktime"),
        tooLargeMessage = "حجم ملف الإعلان يجب ألا يتجاوز 30 ميغابايت.",
        readErrorMessage = "تعذر قراءة ملف الإعلان.",
        invalidMimeMessage = "صيغة صورة أو فيديو الإعلان غير مدعومة."
    )

    suspend fun uploadStory(uri: Uri, caption: String = ""): JSONObject = uploadMediaUri(
        uri = uri,
        path = "/stories/upload?caption=${enc(caption)}",
        maxBytes = 30L * 1024L * 1024L,
        defaultMime = "image/jpeg",
        allowedMimes = setOf("image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm", "video/quicktime"),
        tooLargeMessage = "حجم القصة يجب أن يكون أقل من 30 ميغابايت.",
        readErrorMessage = "تعذر قراءة ملف القصة.",
        invalidMimeMessage = "صيغة القصة غير مدعومة."
    )

    suspend fun uploadImage(uri: Uri, caption: String, visibility: String = "public"): JSONObject = uploadMediaUri(
        uri = uri,
        path = "/videos/upload?caption=${enc(caption)}&visibility=${enc(visibility)}&duration_ms=0",
        maxBytes = 10L * 1024L * 1024L,
        defaultMime = "image/jpeg",
        allowedMimes = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif"),
        tooLargeMessage = "حجم الصورة يجب ألا يتجاوز 10 ميغابايت.",
        readErrorMessage = "تعذر قراءة الصورة.",
        invalidMimeMessage = "صيغة الصورة غير مدعومة؛ استخدم JPG أو PNG أو WebP أو HEIC."
    )

    private fun readBoundedImageBytes(input: java.io.InputStream): ByteArray {
        val maxBytes = 20 * 1024 * 1024
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("حجم الصورة أكبر من الحد المسموح للعرض.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun decodeSampledImage(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 2048) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    suspend fun loadImageBitmap(source: String, token: String? = null): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = if (source.startsWith("content:") || source.startsWith("file:")) {
                appContext.contentResolver.openInputStream(Uri.parse(source))?.use(::readBoundedImageBytes)
            } else {
                val builder = Request.Builder().url(source).get()
                token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
                client.newCall(builder.build()).execute().use { response ->
                    if (response.isSuccessful) response.body?.byteStream()?.use(::readBoundedImageBytes) else null
                }
            }
            bytes?.let(::decodeSampledImage)
        }.getOrNull()
    }

    suspend fun uploadVideo(
        uri: Uri,
        caption: String,
        visibility: String = "public",
        durationMs: Long = 0
    ): JSONObject = uploadMediaUri(
        uri = uri,
        path = "/videos/upload?caption=${enc(caption)}&visibility=${enc(visibility)}&duration_ms=$durationMs",
        maxBytes = 50L * 1024L * 1024L,
        defaultMime = "video/mp4",
        allowedMimes = setOf("video/mp4", "video/webm", "video/quicktime"),
        tooLargeMessage = "حجم الفيديو يجب أن يكون أقل من 50 ميغابايت.",
        readErrorMessage = "تعذر قراءة الفيديو.",
        invalidMimeMessage = "صيغة الفيديو غير مدعومة."
    )

    private fun parseVideos(array: JSONArray): List<VideoItem> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val mediaPath = item.optString("media_url")
            VideoItem(
                id = item.optString("id"),
                creator = item.optString("display_name", item.optString("handle")),
                handle = "@" + item.optString("handle"),
                caption = item.optString("caption"),
                music = "الصوت الأصلي",
                likes = item.optLong("like_count").toString(),
                comments = item.optLong("comment_count").toString(),
                shares = item.optLong("share_count").toString(),
                backgroundStart = 0xFF32104D,
                backgroundEnd = 0xFF101D43,
                videoUri = if (mediaPath.startsWith("http")) mediaPath else if (mediaPath.isNotBlank()) baseUrl + mediaPath else null,
                likedByMe = item.optInt("liked") == 1,
                mediaType = item.optString("media_type", "video")
            )
        }

    private suspend fun execute(path: String, method: String = "GET", body: RequestBody? = null, callTimeoutSeconds: Long? = null): JSONObject =
        withContext(Dispatchers.IO) {
            ensureConfigured()
            val builder = Request.Builder()
                .url(baseUrl + path)
                .header("Accept", "application/json")
            sessionStore.getToken()?.let { builder.header("Authorization", "Bearer $it") }
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(body ?: jsonBody(JSONObject()))
                "DELETE" -> builder.delete(body)
                else -> throw IOException("HTTP method not supported")
            }
            val call = client.newCall(builder.build())
            callTimeoutSeconds?.let { call.timeout().timeout(it, TimeUnit.SECONDS) }
            val response = try {
                call.execute()
            } catch (_: java.net.UnknownHostException) {
                throw IOException("تعذر الوصول إلى خادم AMIZOK. تحقق من اتصال الإنترنت أو حاول لاحقاً.")
            } catch (_: java.net.SocketTimeoutException) {
                throw IOException("انتهت مهلة الاتصال بخادم AMIZOK. جرّب مرة ثانية عند استقرار الإنترنت.")
            } catch (_: java.net.ConnectException) {
                throw IOException("تعذر إنشاء اتصال بخادم AMIZOK. تحقق من الإنترنت وحالة الخادم.")
            }
            response.use {
                val raw = response.body?.string().orEmpty()
                val json = if (raw.isBlank()) JSONObject() else try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                if (!response.isSuccessful) {
                    val code = json.optString("error")
                    val message = when (code) {
                        "UNAUTHORIZED", "SIGN_IN_REQUIRED" -> "انتهت جلسة الدخول أو لم تعد صالحة. سجّل الدخول من جديد ثم حاول مرة ثانية."
                        "ACCOUNT_SUSPENDED" -> "تم إيقاف هذا الحساب من الإدارة. تواصل مع الدعم للمراجعة."
                        "CURRENT_PASSWORD_INCORRECT", "PASSWORD_INCORRECT" -> "كلمة المرور غير صحيحة."
                        "NEW_PASSWORD_INVALID" -> "كلمة المرور الجديدة يجب أن تكون بين 8 و128 حرفاً."
                        "CANNOT_SUSPEND_SELF" -> "ما تكدر توقف حسابك الإداري."
                        "FORBIDDEN", "MESSAGING_UNAVAILABLE" -> "ما عندك صلاحية لتنفيذ هذا الإجراء."
                        "GIFT_REQUEST_INVALID" -> "بيانات الهدية غير مكتملة. تحقق من اسم الحساب والهدية."
                        "RECIPIENT_NOT_FOUND", "USER_UNAVAILABLE" -> "ما لقينا هذا الحساب أو ما متاح للتواصل."
                        "CANNOT_GIFT_SELF" -> "ما تكدر ترسل هدية لنفس حسابك."
                        "INSUFFICIENT_COINS" -> "رصيد العملات ما يكفي لإرسال هذه الهدية."
                        "IDEMPOTENCY_KEY_REUSED" -> "مفتاح العملية مستخدم مسبقاً لطلب مختلف. حدّث البيانات وحاول مرة ثانية."
                        "MESSAGE_NOT_FOUND", "MESSAGE_NOT_AVAILABLE" -> "الرسالة غير موجودة أو ما عندك صلاحية للإبلاغ عنها."
                        "MESSAGE_IDEMPOTENCY_KEY_INVALID" -> "تعذر تجهيز إرسال الرسالة. حاول مرة ثانية."
                        "MESSAGE_IDEMPOTENCY_KEY_REUSED" -> "مفتاح الإرسال مرتبط برسالة مختلفة. حدّث المحادثة وحاول مجدداً."
                        "CANNOT_REPORT_OWN_CONTENT" -> "ما تكدر تبلغ عن محتوى منشور من حسابك."
                        "ADVERTISER_NOT_APPROVED" -> "حساب المعلن بعده ما حاصل موافقة الإدارة."
                        "PAYMENT_DETAILS_INVALID" -> "بيانات الدفعة غير صحيحة. تحقق من المبلغ وطريقة الدفع."
                        "CAMPAIGN_PAYMENT_CONFLICT" -> "تغيرت حالة الحملة أو المبلغ المتبقي. حدّث بيانات الحملة وحاول مرة ثانية."
                        "CAMPAIGN_NOT_AWAITING_PAYMENT" -> "هذه الحملة ما تنتظر تسجيل دفعة حالياً."
                        "AD_MEDIA_INVALID" -> "صيغة الملف غير مدعومة أو حجمه أكبر من الحد المسموح."
                        "AD_MEDIA_UPLOAD_FAILED" -> "تعذر رفع وسائط الإعلان. تحقق من الإنترنت وحاول مرة ثانية."
                        "AD_MEDIA_NOT_OWNED" -> "ملف الإعلان غير تابع لحسابك أو نوعه غير مطابق."
                        "CAMPAIGN_DETAILS_INVALID" -> "راجع تفاصيل الحملة والمحافظة والمدة والروابط."
                        "PAYMENT_PROVIDER_NOT_CONFIGURED" -> "الدفع والاشتراكات غير متاحة حالياً؛ لم يتم خصم أي مبلغ."
                        "MEDIA_STORAGE_NOT_CONFIGURED" -> "خدمة حفظ الصور والفيديو غير مهيأة حالياً. حاول لاحقاً."
                        "MEDIA_UPLOAD_INVALID" -> "ملف الصورة أو الفيديو غير صالح أو تجاوز الحجم المسموح."
                        "FREE_STORAGE_LIMIT_REACHED" -> "وصل التطبيق إلى حد التخزين المتاح حالياً. احذف بعض الملفات ثم حاول مجدداً."
                        "VIDEO_UPLOAD_FAILED" -> "تعذر رفع الفيديو وحفظه. تحقق من الإنترنت وحاول مرة ثانية."
                        "STORY_UPLOAD_INVALID" -> "ملف القصة غير مدعوم أو تجاوز 30 ميغابايت."
                        "STORY_UPLOAD_FAILED" -> "تعذر رفع القصة. تحقق من الإنترنت وحاول مرة ثانية."
                        "AVATAR_UPLOAD_INVALID" -> "صورة الملف الشخصي غير صالحة أو تجاوزت الحجم المسموح."
                        "AVATAR_UPLOAD_FAILED" -> "تعذر تحديث صورة الملف الشخصي. حاول مرة ثانية."
                        "COMMENT_INVALID" -> "اكتب تعليقاً صالحاً لا يتجاوز الحد المسموح."
                        "COMMENT_NOT_FOUND" -> "التعليق غير موجود أو لم تعد تملك صلاحية حذفه."
                        "VIDEO_UNAVAILABLE" -> "هذا الفيديو غير متاح أو لا تملك صلاحية مشاهدته."
                        "STORY_UNAVAILABLE" -> "هذه القصة غير متاحة أو لا تملك صلاحية مشاهدتها."
                        "PROFILE_UNAVAILABLE" -> "هذا الحساب غير متاح حالياً."
                        "CONVERSATION_NOT_FOUND" -> "المحادثة غير موجودة أو لم تعد تملك صلاحية الوصول إليها."
                        "FOLLOW_UNAVAILABLE" -> "لا يمكن تنفيذ المتابعة لهذا الحساب حالياً."
                        "REQUEST_NOT_FOUND" -> "طلب المتابعة غير موجود أو تمت معالجته مسبقاً."
                        "REQUEST_ACTION_INVALID" -> "اختَر إجراءً صالحاً لطلب المتابعة."
                        "LOGIN_FAILED" -> "بيانات تسجيل الدخول غير صحيحة. تحقق منها وحاول مرة ثانية."
                        "ACCOUNT_EXISTS" -> "هذا الحساب أو البريد الإلكتروني مستخدم مسبقاً."
                        "EMAIL_INVALID" -> "صيغة البريد الإلكتروني غير صحيحة."
                        "HANDLE_REQUIRED" -> "اكتب اسم مستخدم صالحاً."
                        "DISPLAY_NAME_REQUIRED" -> "اكتب الاسم الذي سيظهر للآخرين."
                        "VISIBILITY_INVALID" -> "إعداد خصوصية المنشور غير صالح. حدّث الاختيار وحاول مجدداً."
                        "VIEW_TOO_SHORT" -> "مدة المشاهدة قصيرة ولا تُحتسب مشاهدة."
                        "SERVER_NOT_CONFIGURED" -> "خادم AMIZOK غير مهيأ حالياً. حاول لاحقاً."
                        "METHOD_NOT_ALLOWED" -> "هذا الإجراء غير متاح بهذه الطريقة."
                        "ADVERTISER_DETAILS_INVALID" -> "راجع اسم النشاط والتصنيف ورقم الهاتف والمحافظة ورابط التواصل."
                        "AD_MEDIA_NOT_AVAILABLE", "AD_MEDIA_NOT_FOUND" -> "وسائط هذا الإعلان لم تعد متاحة."
                        "AD_MEDIA_READ_FAILED" -> "تعذر تحميل وسائط الإعلان حالياً. حاول مرة ثانية."
                        "CAMPAIGN_CREATE_CONFLICT" -> "تعذر إنشاء الحملة بسبب تعارض بالبيانات. حدّث التفاصيل وحاول مجدداً."
                        "PROVINCE_INVALID" -> "اختَر محافظة عراقية صحيحة."
                        "ADMIN_NOT_CONFIGURED" -> "لوحة الإدارة غير مهيأة على الخادم حالياً."
                        "EXPENSE_DETAILS_INVALID" -> "بيانات المصروف غير صحيحة. تحقق من المبلغ والتصنيف."
                        "EXPENSE_SAVE_FAILED" -> "تعذر حفظ المصروف في سجل الإدارة. لم يتم تأكيد العملية؛ حدّث البيانات وحاول مرة ثانية."
                        "ADVERTISER_STATUS_INVALID" -> "حالة حساب المعلن غير صالحة."
                        "ADVERTISER_NOT_FOUND" -> "حساب المعلن غير موجود."
                        "CAMPAIGN_STATUS_INVALID" -> "حالة الحملة المطلوبة غير صالحة."
                        "CAMPAIGN_PRICE_REQUIRED" -> "حدد سعر الحملة قبل تفعيلها."
                        "CAMPAIGN_NOT_PENDING" -> "هذه الحملة ليست بانتظار المراجعة حالياً."
                        "SUSPENSION_VALUE_INVALID" -> "اختَر حالة إيقاف صالحة للحساب."
                        "REPORT_STATUS_INVALID" -> "اختَر حالة صحيحة للبلاغ."
                        "REPORT_NOT_FOUND" -> "البلاغ غير موجود أو تمت معالجته."
                        "VIDEO_STATUS_INVALID" -> "اختَر حالة صحيحة للفيديو."
                        "VIDEO_NOT_FOUND" -> "الفيديو غير موجود أو لم يعد متاحاً."
                        "INVALID_JSON", "INPUT_INVALID", "INPUT_REQUIRED" -> "بعض البيانات ناقصة أو غير صحيحة. راجع الحقول وحاول مرة ثانية."
                        "PASSWORD_PROCESSING_FAILED" -> "تعذر تجهيز كلمة المرور. حاول مرة ثانية."
                        "REGISTRATION_DATABASE_FAILED" -> "تعذر حفظ الحساب حالياً. حاول مرة ثانية لاحقاً."
                        "SESSION_CREATION_FAILED" -> "تم إنشاء الحساب لكن تعذر بدء الجلسة. سجّل الدخول من جديد."
                        "GOOGLE_AUTH_NOT_CONFIGURED" -> "تسجيل الدخول بواسطة Google غير مهيأ حالياً."
                        "GOOGLE_INPUT_INVALID", "GOOGLE_TOKEN_INVALID" -> "تعذر التحقق من بيانات Google. حاول تسجيل الدخول مرة ثانية."
                        "GOOGLE_NONCE_EXPIRED" -> "انتهت صلاحية محاولة تسجيل Google. ابدأ التحقق من جديد."
                        "GOOGLE_REAUTH_FAILED" -> "تعذر التحقق من حساب Google. حاول مرة ثانية."
                        "ACCOUNT_REAUTH_REQUIRED" -> "أكد هويتك بكلمة المرور أو بحساب Google المرتبط بهذا الحساب."
                        "GOOGLE_ACCOUNT_CREATE_FAILED" -> "تعذر إنشاء الحساب باستخدام Google. حاول مرة ثانية."
                        "GOOGLE_ACCOUNT_LINK_CONFLICT" -> "حساب Google مرتبط بحساب AMIZOK آخر."
                        "AVATAR_NOT_FOUND" -> "صورة الحساب غير موجودة أو لم تعد متاحة."
                        "CANNOT_FOLLOW_SELF" -> "ما تكدر تتابع حسابك الشخصي."
                        "CONVERSATION_CREATE_FAILED" -> "تعذر بدء المحادثة حالياً. حاول مرة ثانية."
                        "STORY_NOT_FOUND" -> "القصة غير موجودة أو انتهت صلاحيتها."
                        "MEDIA_NOT_FOUND" -> "الملف المطلوب غير موجود أو لم يعد متاحاً."
                        "MEDIA_READ_FAILED" -> "تعذر تحميل الملف حالياً. تحقق من الاتصال وحاول مرة ثانية."
                        "SUBSCRIPTION_PLAN_INVALID" -> "تفاصيل خطة الاشتراك غير صحيحة."
                        "PROFILE_TAB_INVALID" -> "قسم الملف الشخصي المطلوب غير صالح."
                        "PARENT_COMMENT_NOT_FOUND" -> "التعليق الأصلي غير موجود أو لم يعد متاحاً."
                        "REPORT_INVALID" -> "بيانات البلاغ غير مكتملة أو غير صحيحة."
                        "RATE_LIMITED" -> "طلبات كثيرة خلال وقت قصير. انتظر قليلاً ثم حاول مرة ثانية."
                        else -> when (response.code) {
                            400 -> "البيانات المرسلة غير مكتملة أو غير صحيحة. راجع المعلومات وحاول مرة ثانية."
                            401 -> "انتهت جلسة الدخول أو لم تعد صالحة. سجّل الدخول من جديد."
                            403 -> "ما عندك صلاحية لتنفيذ هذا الإجراء حالياً."
                            404 -> "المحتوى المطلوب غير موجود أو لم يعد متاحاً."
                            409 -> "صار تعارض بالطلب أو تغيّرت البيانات. حدّث الصفحة وحاول مرة ثانية."
                            413 -> "حجم الملف أكبر من الحد المسموح."
                            429 -> "طلبات كثيرة خلال وقت قصير. انتظر قليلاً ثم حاول مرة ثانية."
                            in 500..599 -> "صار خلل مؤقت بالخادم. حاول مرة ثانية بعد قليل."
                            else -> "تعذر إكمال الطلب حالياً. تحقق من الاتصال وحاول مرة ثانية."
                        }
                    }
                    throw ApiHttpException(response.code, code, message)
                }
                json
            }
        }

    private fun ensureConfigured() {
        if (!isConfigured) throw IOException("خادم AMIZOK لم يُنشر أو لم يُضبط عنوانه بعد")
    }

    private fun saveToken(response: JSONObject) {
        val token = response.optString("token").trim()
        if (token.isBlank()) {
            throw IOException("تمت الاستجابة من الخادم بدون رمز جلسة. لم يتم تسجيل الدخول؛ حاول مرة ثانية.")
        }
        sessionStore.setToken(token)
    }

    private fun jsonBody(json: JSONObject): RequestBody =
        json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
