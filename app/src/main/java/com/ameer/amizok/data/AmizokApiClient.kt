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
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Network layer for the AMIZOK Cloudflare Worker.
 * The base URL stays empty until the Worker is deployed; demo mode keeps working meanwhile.
 */
data class AmizokSound(
    val id: String,
    val title: String,
    val creator: String,
    val genre: String? = null,
    val mood: String? = null,
    val licenseName: String? = null,
    val attributionText: String? = null,
    val licenseUrl: String? = null,
    val sourcePageUrl: String? = null
)

class AmizokApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val baseUrl = BuildConfig.AMIZOK_API_BASE_URL.trim().trimEnd('/')
    private val preferences = appContext.getSharedPreferences("amizok_session", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    val isConfigured: Boolean get() = baseUrl.startsWith("https://")
    val isSignedIn: Boolean get() = !preferences.getString("token", null).isNullOrBlank()
    fun bearerToken(): String? = preferences.getString("token", null)
    fun mediaUrl(path: String): String = if (path.startsWith("http")) path else baseUrl + path

    fun signOut() {
        preferences.edit().remove("token").apply()
    }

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

    suspend fun googleNonce(): String =
        execute("/auth/google/nonce", "POST", jsonBody(JSONObject()), callTimeoutSeconds = 12).getString("nonce")

    suspend fun loginWithGoogle(idToken: String, nonce: String): JSONObject =
        execute("/auth/google", "POST", jsonBody(JSONObject()
            .put("idToken", idToken)
            .put("nonce", nonce))).also(::saveToken)

    suspend fun currentUser(): JSONObject = execute("/auth/me")

    suspend fun changePassword(currentPassword: String, newPassword: String): JSONObject =
        execute("/auth/change-password", "POST", jsonBody(JSONObject()
            .put("currentPassword", currentPassword)
            .put("newPassword", newPassword)))

    suspend fun deleteAccount(password: String): JSONObject =
        execute("/account", "DELETE", jsonBody(JSONObject().put("password", password))).also { signOut() }

    suspend fun uploadAvatar(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val mime = appContext.contentResolver.getType(uri)?.lowercase()
            ?: throw IOException("تعذر تحديد نوع الصورة.")
        if (mime !in setOf("image/jpeg","image/png","image/webp")) throw IOException("اختر صورة JPG أو PNG أو WebP.")
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("تعذر قراءة الصورة.")
        if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) throw IOException("حجم الصورة يجب ألا يتجاوز 5 ميغابايت.")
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
                music = item.optString("sound_title", "الصوت الأصلي"),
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

    suspend fun followRequests(): JSONArray =
        execute("/follow/requests").optJSONArray("requests") ?: JSONArray()

    suspend fun markNotificationsRead(id: String? = null): JSONObject {
        val payload = JSONObject()
        if (id != null) payload.put("id", id)
        return execute("/notifications/read", "POST", jsonBody(payload))
    }

    suspend fun conversations(): JSONArray =
        execute("/conversations").optJSONArray("conversations") ?: JSONArray()

    suspend fun startConversation(handle: String): JSONObject =
        execute("/conversations", "POST", jsonBody(JSONObject().put("handle", handle)))

    suspend fun createGroupConversation(title: String, handles: List<String>): JSONObject {
        val cleanHandles = handles.map { it.trim().removePrefix("@") }.filter { it.isNotBlank() }.distinct()
        if (title.trim().length < 2) throw IOException("اكتب اسماً للمجموعة لا يقل عن حرفين.")
        if (cleanHandles.size < 2) throw IOException("أضف اسمَي مستخدم على الأقل للمجموعة.")
        if (cleanHandles.size > 29) throw IOException("الحد الأعلى للمجموعة 30 عضواً معك.")
        return execute("/conversations", "POST", jsonBody(JSONObject()
            .put("title", title.trim().take(60))
            .put("handles", JSONArray(cleanHandles))))
    }

    suspend fun messages(conversationId: String): JSONArray =
        execute("/conversations/${enc(conversationId)}/messages").optJSONArray("messages") ?: JSONArray()

    suspend fun sendMessage(conversationId: String, body: String): JSONObject =
        execute("/conversations/${enc(conversationId)}/messages", "POST", jsonBody(JSONObject().put("body", body)))

    suspend fun report(targetType: String, targetId: String, reason: String): JSONObject =
        execute("/reports", "POST", jsonBody(JSONObject()
            .put("targetType", targetType)
            .put("targetId", targetId)
            .put("reason", reason)))

    suspend fun block(handle: String, blocked: Boolean): JSONObject =
        execute("/blocks", if (blocked) "POST" else "DELETE", jsonBody(JSONObject().put("handle", handle)))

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

    suspend fun createAdCampaign(title: String, description: String, mediaType: String, mediaUrl: String,
        destinationUrl: String, contactPhone: String, targetProvince: String, packageDays: Int): JSONObject =
        execute("/advertiser/campaigns","POST",jsonBody(JSONObject()
            .put("title",title).put("description",description).put("mediaType",mediaType)
            .put("mediaUrl",mediaUrl).put("destinationUrl",destinationUrl).put("contactPhone",contactPhone)
            .put("targetProvince",targetProvince).put("packageDays",packageDays)))

    suspend fun adminAdvertising(): JSONObject = execute("/admin/advertising")

    suspend fun reviewAdvertiser(userId: String, status: String, note: String = ""): JSONObject =
        execute("/admin/advertisers/${enc(userId)}/review","POST",jsonBody(JSONObject().put("status",status).put("note",note)))

    suspend fun reviewAdCampaign(campaignId: String, status: String, note: String = "", priceIqd: Int = 0): JSONObject =
        execute("/admin/campaigns/${enc(campaignId)}/review","POST",jsonBody(JSONObject().put("status",status).put("note",note).put("priceIqd",priceIqd)))

    suspend fun recordPlatformExpense(amountIqd: Int, category: String, note: String = ""): JSONObject =
        execute("/admin/expenses","POST",jsonBody(JSONObject().put("amountIqd",amountIqd).put("category",category).put("note",note)))

    suspend fun recordAdPayment(campaignId: String, amountIqd: Int, method: String, reference: String = "", note: String = ""): JSONObject =
        execute("/admin/campaigns/${enc(campaignId)}/payment","POST",jsonBody(JSONObject()
            .put("amountIqd",amountIqd).put("method",method).put("reference",reference).put("note",note)))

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

    suspend fun wallet(): JSONObject = execute("/wallet")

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

    suspend fun uploadAdvertiserMedia(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        val descriptor = appContext.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("تعذر فتح ملف الإعلان")
        val length = descriptor.use { it.length }
        if (length <= 0L || length > 30L * 1024L * 1024L) {
            throw IOException("حجم ملف الإعلان يجب ألا يتجاوز 30 ميغابايت")
        }
        val mime = appContext.contentResolver.getType(uri) ?: "image/jpeg"
        if (mime !in setOf("image/jpeg","image/png","image/webp","video/mp4","video/webm","video/quicktime")) {
            throw IOException("صيغة صورة أو فيديو الإعلان غير مدعومة")
        }
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("تعذر قراءة ملف الإعلان")
                input.use { sink.writeAll(it.source()) }
            }
        }
        execute("/advertiser/media","POST",body)
    }

    suspend fun uploadStory(uri: Uri, caption: String = ""): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        val descriptor = appContext.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("تعذر فتح ملف القصة")
        val length = descriptor.use { it.length }
        if (length <= 0L || length > 30L * 1024L * 1024L) {
            throw IOException("حجم القصة يجب أن يكون أقل من 30 ميغابايت")
        }
        val mime = appContext.contentResolver.getType(uri) ?: "image/jpeg"
        if (mime !in setOf("image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm", "video/quicktime")) {
            throw IOException("صيغة القصة غير مدعومة")
        }
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("تعذر قراءة ملف القصة")
                input.use { sink.writeAll(it.source()) }
            }
        }
        execute("/stories/upload?caption=${enc(caption)}", "POST", body)
    }

    suspend fun uploadImage(uri: Uri, caption: String, visibility: String = "public"): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        val descriptor = appContext.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("تعذر فتح الصورة")
        val length = descriptor.use { it.length }
        if (length <= 0L || length > 10L * 1024L * 1024L) throw IOException("حجم الصورة يجب ألا يتجاوز 10 ميغابايت")
        val mime = appContext.contentResolver.getType(uri) ?: "image/jpeg"
        if (mime !in setOf("image/jpeg", "image/png", "image/webp")) throw IOException("صيغة الصورة غير مدعومة؛ استخدم JPG أو PNG أو WebP")
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri) ?: throw IOException("تعذر قراءة الصورة")
                input.use { sink.writeAll(it.source()) }
            }
        }
        execute("/videos/upload?caption=${enc(caption)}&visibility=${enc(visibility)}&duration_ms=0", "POST", body)
    }

    suspend fun loadImageBitmap(source: String, token: String? = null): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (source.startsWith("content:") || source.startsWith("file:")) {
                appContext.contentResolver.openInputStream(Uri.parse(source))?.use { BitmapFactory.decodeStream(it) }
            } else {
                val builder = Request.Builder().url(source).get()
                token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
                client.newCall(builder.build()).execute().use { response ->
                    if (response.isSuccessful) response.body?.byteStream()?.use { BitmapFactory.decodeStream(it) } else null
                }
            }
        }.getOrNull()
    }

    fun soundMediaUrl(soundId: String): String = baseUrl + "/sounds/" + enc(soundId) + "/media"

    suspend fun searchSounds(query: String = ""): List<AmizokSound> {
        val response = execute("/sounds?q=" + enc(query.take(80)))
        val array = response.optJSONArray("sounds") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            AmizokSound(
                id = item.optString("id"),
                title = item.optString("title"),
                creator = item.optString("creator", "AMIZOK"),
                genre = item.optString("genre").takeIf { it.isNotBlank() },
                mood = item.optString("mood").takeIf { it.isNotBlank() },
                licenseName = item.optString("license_name").takeIf { it.isNotBlank() },
                attributionText = item.optString("attribution_text").takeIf { it.isNotBlank() },
                licenseUrl = item.optString("license_url").takeIf { it.isNotBlank() },
                sourcePageUrl = item.optString("source_page_url").takeIf { it.isNotBlank() }
            ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
        }
    }

    suspend fun uploadSound(uri: Uri, title: String): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        if (title.isBlank() || title.length > 80) throw IOException("اكتب اسم الصوت بحد أقصى 80 حرفاً.")
        val descriptor = appContext.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("تعذر فتح الملف الصوتي.")
        val length = descriptor.use { it.length }
        if (length <= 0L || length > 15L * 1024L * 1024L) {
            throw IOException("حجم الصوت يجب ألا يتجاوز 15 ميغابايت.")
        }
        val mime = (appContext.contentResolver.getType(uri) ?: "").lowercase()
        if (mime !in setOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/ogg", "audio/wav", "audio/x-wav")) {
            throw IOException("صيغة الصوت غير مدعومة. استخدم MP3 أو M4A أو AAC أو OGG أو WAV.")
        }
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("تعذر قراءة الملف الصوتي.")
                input.use { sink.writeAll(it.source()) }
            }
        }
        execute("/sounds/upload?title=" + enc(title.trim()) + "&rights_confirmed=true", "POST", body)
    }

    suspend fun downloadSound(soundId: String): File = withContext(Dispatchers.IO) {
        ensureConfigured()
        val builder = Request.Builder().url(soundMediaUrl(soundId)).get()
        preferences.getString("token", null)?.let { builder.header("Authorization", "Bearer $it") }
        var target: File? = null
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("تعذر تنزيل الصوت من مكتبة AMIZOK.")
            val mime = response.header("Content-Type")?.substringBefore(";")?.lowercase()
            val extension = when (mime) {
                "audio/mpeg" -> "mp3"
                "audio/mp4" -> "m4a"
                "audio/aac" -> "aac"
                "audio/ogg" -> "ogg"
                "audio/wav", "audio/x-wav" -> "wav"
                else -> "mp3"
            }
            val outputFile = File(appContext.cacheDir, "amizok_sound_${enc(soundId)}.$extension")
            val input = response.body?.byteStream() ?: throw IOException("ملف الصوت فارغ.")
            input.use { stream -> outputFile.outputStream().use { output -> stream.copyTo(output) } }
            target = outputFile
        }
        val downloaded = target ?: throw IOException("تعذر تجهيز الصوت.")
        if (!downloaded.exists() || downloaded.length() <= 0L) throw IOException("تعذر تجهيز الصوت.")
        downloaded
    }

    suspend fun uploadVideo(
        uri: Uri,
        caption: String,
        visibility: String = "public",
        durationMs: Long = 0,
        remixSourceId: String? = null,
        remixType: String? = null,
        soundId: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        ensureConfigured()
        val descriptor = appContext.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("تعذر فتح ملف الفيديو")
        val length = descriptor.use { it.length }
        if (length <= 0L || length > 50L * 1024L * 1024L) {
            throw IOException("حجم الفيديو يجب أن يكون أقل من 50 ميغابايت")
        }
        val mime = appContext.contentResolver.getType(uri) ?: "video/mp4"
        if (mime !in setOf("video/mp4", "video/webm", "video/quicktime")) {
            throw IOException("صيغة الفيديو غير مدعومة")
        }
        if ((remixSourceId.isNullOrBlank()) != (remixType.isNullOrBlank())) {
            throw IOException("بيانات إعادة المزج غير مكتملة.")
        }
        if (!remixType.isNullOrBlank() && remixType !in setOf("duet", "stitch")) {
            throw IOException("نوع إعادة المزج غير مدعوم.")
        }
        val remixQuery = if (!remixSourceId.isNullOrBlank() && !remixType.isNullOrBlank())
            "&remix_of=${enc(remixSourceId)}&remix_type=${enc(remixType)}" else ""
        val soundQuery = if (!soundId.isNullOrBlank()) "&sound_id=${enc(soundId)}" else ""
        val query = "?caption=${enc(caption)}&visibility=${enc(visibility)}&duration_ms=$durationMs$remixQuery$soundQuery"
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("تعذر قراءة الفيديو")
                input.use { sink.writeAll(it.source()) }
            }
        }
        execute("/videos/upload$query", "POST", body)
    }

    suspend fun downloadVideoForRemix(videoId: String): File = withContext(Dispatchers.IO) {
        ensureConfigured()
        val builder = Request.Builder()
            .url(baseUrl + "/videos/${enc(videoId)}/media")
            .header("Accept", "video/*")
            .get()
        preferences.getString("token", null)?.let { builder.header("Authorization", "Bearer $it") }
        val target = File(appContext.cacheDir, "amizok_remix_source_${System.currentTimeMillis()}.mp4")
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("تعذر تنزيل الفيديو الأصلي لإعادة المزج.")
            val input = response.body?.byteStream() ?: throw IOException("ملف الفيديو الأصلي فارغ.")
            input.use { stream -> target.outputStream().use { output -> stream.copyTo(output) } }
        }
        if (!target.exists() || target.length() <= 0L) throw IOException("تعذر تجهيز الفيديو الأصلي.")
        target
    }

    private fun parseVideos(array: JSONArray): List<VideoItem> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val mediaPath = item.optString("media_url")
            VideoItem(
                id = item.optString("id"),
                creator = item.optString("display_name", item.optString("handle")),
                handle = "@" + item.optString("handle"),
                caption = item.optString("caption"),
                music = item.optString("sound_title", "الصوت الأصلي"),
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
            preferences.getString("token", null)?.let { builder.header("Authorization", "Bearer $it") }
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(body ?: jsonBody(JSONObject()))
                "DELETE" -> builder.delete(body)
                else -> throw IOException("HTTP method not supported")
            }
            val call = client.newCall(builder.build())
            callTimeoutSeconds?.let { call.timeout().timeout(it, TimeUnit.SECONDS) }
            call.execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = if (raw.isBlank()) JSONObject() else try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                if (!response.isSuccessful) {
                    val code = json.optString("error")
                    val message = when (code) {
                        "ACCOUNT_SUSPENDED" -> "تم إيقاف هذا الحساب من الإدارة. تواصل مع الدعم للمراجعة."
                        "CANNOT_SUSPEND_SELF" -> "ما تكدر توقف حسابك الإداري."
                        "FORBIDDEN" -> "ما عندك صلاحية لتنفيذ هذا الإجراء."
                        else -> json.optString("message", code.ifBlank { "تعذر الاتصال بالخادم" })
                    }
                    throw IOException(message)
                }
                json
            }
        }

    private fun ensureConfigured() {
        if (!isConfigured) throw IOException("خادم AMIZOK لم يُنشر أو لم يُضبط عنوانه بعد")
    }

    private fun saveToken(response: JSONObject) {
        response.optString("token").takeIf { it.isNotBlank() }?.let {
            preferences.edit().putString("token", it).apply()
        }
    }

    private fun jsonBody(json: JSONObject): RequestBody =
        json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
