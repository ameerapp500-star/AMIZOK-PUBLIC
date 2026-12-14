package com.ameer.amizok.ui

// Reference-aligned AMIZOK screens: feed, explore, creator camera, comments, profile and settings.

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import com.ameer.amizok.BuildConfig
import androidx.credentials.CredentialManager
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.ameer.amizok.data.AmizokApiClient
import com.ameer.amizok.data.ApiHttpException
import com.ameer.amizok.data.DemoVideos
import com.ameer.amizok.data.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private suspend fun <T> apiRequestResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: kotlinx.coroutines.CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

private fun makeProfileQr(value: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640)
    val pixels = IntArray(640 * 640)
    for (y in 0 until 640) for (x in 0 until 640) {
        pixels[y * 640 + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    Bitmap.createBitmap(pixels, 640, 640, Bitmap.Config.ARGB_8888)
}.getOrNull()

private fun loadVideoThumbnail(uri: String, token: String?): Bitmap? {
    if (uri.isBlank()) return null
    val retriever = MediaMetadataRetriever()
    return try {
        val headers = if (token.isNullOrBlank()) emptyMap() else mapOf("Authorization" to "Bearer $token")
        retriever.setDataSource(uri, headers)
        retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

@Composable
private fun VideoThumbnail(video: VideoItem, api: AmizokApiClient, modifier: Modifier = Modifier) {
    val token = api.bearerToken()
    val bitmap by produceState<Bitmap?>(null, video.videoUri, video.mediaType, token) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (video.mediaType == "image" && video.videoUri != null) {
                    api.loadImageBitmap(video.videoUri, token)
                } else {
                    loadVideoThumbnail(video.videoUri.orEmpty(), token)
                }
            }.getOrNull()
        }
    }
    Box(modifier.background(
        Brush.linearGradient(listOf(Color(video.backgroundStart), Color(video.backgroundEnd)))
    ), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), contentDescription = "معاينة الفيديو", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text("▶", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun readVideoDurationMs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } finally {
        runCatching { retriever.release() }
    }
}

private suspend fun clearGoogleCredentialState(context: Context) {
    runCatching {
        CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

internal val iraqiAdProvinces = listOf(
    "all_iraq" to "كل العراق", "baghdad" to "بغداد", "basra" to "البصرة",
    "najaf" to "النجف", "karbala" to "كربلاء", "diwaniyah" to "الديوانية",
    "nineveh" to "نينوى / الموصل", "anbar" to "الأنبار", "babil" to "بابل",
    "dhi_qar" to "ذي قار", "maysan" to "ميسان", "wasit" to "واسط",
    "muthanna" to "المثنى", "kirkuk" to "كركوك", "salah_al_din" to "صلاح الدين",
    "diyala" to "ديالى", "duhok" to "دهوك", "erbil" to "أربيل", "sulaymaniyah" to "السليمانية"
)
internal fun adProvinceLabel(code: String): String = iraqiAdProvinces.firstOrNull { it.first == code }?.second ?: "كل العراق"

private enum class MainTab(val label: String) {
    Home("الرئيسية"), Discover("استكشاف"), Create("إنشاء"), Inbox("الرسائل"), Profile("حسابي")
}

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun AmizokApp() {
    val context = LocalContext.current
    var showLaunchIntro by remember { mutableStateOf(true) }
    val api = remember { AmizokApiClient(context) }
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf<JSONObject?>(null) }
    var showAuth by remember { mutableStateOf(false) }
    var showCreateOptions by remember { mutableStateOf(false) }
    var showCreatorCamera by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var sponsoredAds by remember { mutableStateOf(JSONArray()) }
    val appPreferences = remember { context.getSharedPreferences("amizok_ui_settings", Context.MODE_PRIVATE) }
    var dataSaverEnabled by remember { mutableStateOf(appPreferences.getBoolean("data_saver_enabled", false)) }
    var adProvince by remember {
        mutableStateOf(context.getSharedPreferences("amizok_ads", Context.MODE_PRIVATE).getString("province", "all_iraq") ?: "all_iraq")
    }
    var selectedTab by remember { mutableStateOf(MainTab.Home) }
    val videos = remember { mutableStateListOf<VideoItem>().apply { addAll(DemoVideos.items) } }
    val liked = remember { mutableStateListOf<String>() }
    val saved = remember { mutableStateListOf<String>() }
    val savedFeed = remember { mutableStateListOf<VideoItem>() }
    var savedMode by remember { mutableStateOf(false) }
    val followed = remember { mutableStateListOf<String>() }
    var commentVideo by remember { mutableStateOf<VideoItem?>(null) }
    var showMore by remember { mutableStateOf(false) }
    var moreVideo by remember { mutableStateOf<VideoItem?>(null) }
    var privateAccount by remember { mutableStateOf(false) }
    var privacyUpdating by remember { mutableStateOf(false) }
    var followingOnly by remember { mutableStateOf(false) }
    var bio by remember { mutableStateOf("أهلاً بيكم بحسابي على AMIZOK ✨") }
    var pendingVideoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImageUri by remember { mutableStateOf<Uri?>(null) }
    var publishCaption by remember { mutableStateOf("") }
    var publishVisibility by remember { mutableStateOf("public") }
    var isPublishing by remember { mutableStateOf(false) }
    var isTrimming by remember { mutableStateOf(false) }
    var muteOriginalAudio by remember { mutableStateOf(false) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var videoZoom by remember { mutableFloatStateOf(1f) }
    var videoDurationMs by remember { mutableLongStateOf(0L) }
    var trimStartSeconds by remember { mutableFloatStateOf(0f) }
    var trimEndSeconds by remember { mutableFloatStateOf(0f) }
    var hasSavedDraft by remember { mutableStateOf(false) }
    var hasSavedImageDraft by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val imageDraftPrefs = context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE)
        hasSavedImageDraft = !imageDraftPrefs.getString("image_uri", null).isNullOrBlank()
        val prefs = context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE)
        val savedUri = prefs.getString("video_uri", null)
        if (!savedUri.isNullOrBlank()) {
            runCatching {
                val restoredUri = Uri.parse(savedUri)
                pendingVideoUri = restoredUri
                videoDurationMs = withContext(Dispatchers.IO) { readVideoDurationMs(context, restoredUri) }
                val draftDurationSeconds = (videoDurationMs / 1000f).coerceAtLeast(1f)
                trimStartSeconds = prefs.getFloat("trim_start_seconds", 0f)
                    .coerceIn(0f, (draftDurationSeconds - 1f).coerceAtLeast(0f))
                trimEndSeconds = prefs.getFloat("trim_end_seconds", draftDurationSeconds)
                    .coerceIn((trimStartSeconds + 1f).coerceAtMost(draftDurationSeconds), draftDurationSeconds)
                publishCaption = prefs.getString("caption", "") ?: ""
                publishVisibility = prefs.getString("visibility", "public") ?: "public"
                muteOriginalAudio = prefs.getBoolean("mute_original_audio", false)
                rotationDegrees = prefs.getInt("rotation_degrees", 0)
                videoZoom = prefs.getFloat("video_zoom", 1f).coerceIn(1f, 2f)
                hasSavedDraft = true
            }
        }
    }

    fun applyRemoteFeed(remote: List<VideoItem>) {
        videos.clear()
        videos.addAll(remote)
        liked.clear()
        liked.addAll(remote.filter { it.likedByMe }.map { it.id })
    }

    val storyUploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { selectedUri ->
            if (api.isConfigured && !api.isSignedIn) {
                showAuth = true
                notice = "سجّل الدخول حتى تنشر قصة."
            } else {
                scope.launch {
                    runCatching { api.uploadStory(selectedUri) }
                        .onSuccess { notice = "تم نشر القصة بنجاح." }
                        .onFailure { notice = it.message ?: "تعذر نشر القصة." }
                }
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { selectedUri ->
            runCatching { context.contentResolver.takePersistableUriPermission(selectedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (api.isConfigured && !api.isSignedIn) {
                showAuth = true
                notice = "سجّل الدخول حتى تنشر صورة بحسابك."
            } else {
                pendingImageUri = selectedUri
                publishCaption = ""
                publishVisibility = "public"
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { selectedUri ->
            runCatching { context.contentResolver.takePersistableUriPermission(selectedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (api.isConfigured && !api.isSignedIn) {
                showAuth = true
                notice = "سجّل الدخول حتى تنشر الفيديو بحسابك."
            } else {
                pendingVideoUri = selectedUri
                publishCaption = ""
                publishVisibility = "public"
                muteOriginalAudio = false
                rotationDegrees = 0
                videoZoom = 1f
                scope.launch {
                    videoDurationMs = withContext(Dispatchers.IO) { readVideoDurationMs(context, selectedUri) }
                    trimStartSeconds = 0f
                    trimEndSeconds = (videoDurationMs / 1000f).coerceAtLeast(1f)
                }
            }
        }
    }

    val cameraCaptureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val capturedUri = result.data?.data
            if (capturedUri != null) {
                pendingVideoUri = capturedUri
                publishCaption = ""
                publishVisibility = "public"
                muteOriginalAudio = false
                rotationDegrees = 0
                videoZoom = 1f
                scope.launch {
                    videoDurationMs = withContext(Dispatchers.IO) { readVideoDurationMs(context, capturedUri) }
                    trimStartSeconds = 0f
                    trimEndSeconds = (videoDurationMs / 1000f).coerceAtLeast(1f)
                }
            } else {
                notice = "الكاميرا ما رجّعت ملف الفيديو. جرّب اختيار فيديو من المعرض."
            }
        }
    }

    LaunchedEffect(api.isConfigured, api.isSignedIn, followingOnly, savedMode, adProvince) {
        if (api.isConfigured && api.isSignedIn && !savedMode) {
            apiRequestResult { sponsoredAds = api.activeAds(adProvince) }
                .onFailure { sponsoredAds = JSONArray() }
        } else {
            sponsoredAds = JSONArray()
        }
    }

    LaunchedEffect(api.isConfigured) {
        if (api.isConfigured) {
            if (api.isSignedIn) {
                apiRequestResult {
                    val current = api.currentUser().optJSONObject("user")
                    account = current
                    if (current != null) {
                        privateAccount = current.optInt("is_private") == 1
                        bio = current.optString("bio",bio)
                    }
                }.onFailure { error ->
                    // Keep the saved session when the server is temporarily unreachable.
                    // Only clear credentials when the server confirms the session is invalid.
                    if (error is ApiHttpException &&
                        (error.statusCode == 401 || error.errorCode == "USER_NOT_FOUND")
                    ) {
                        api.signOut()
                        account = null
                        scope.launch { clearGoogleCredentialState(context) }
                        notice = "انتهت جلسة الدخول. سجّل الدخول مرة ثانية."
                    } else {
                        notice = error.message ?: "تعذر التحقق من جلسة الدخول حالياً."
                    }
                }
            }
            apiRequestResult {
                val remote = api.feed()
                applyRemoteFeed(remote)
                if (api.isSignedIn) {
                    val remoteSaved = api.savedVideos()
                    saved.clear()
                    saved.addAll(remoteSaved.map { it.id })
                }
            }.onFailure { notice = it.message ?: "تعذر تحميل الخلاصة." }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = Color(0xFF080B10),
        bottomBar = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            NavigationBar(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF142531), Color(0xFF101923), Color(0xFF17212D))
                        )
                    )
                    .border(1.dp, Color(0xFF3A5968), RoundedCornerShape(25.dp)),
                containerColor = Color.Transparent,
                contentColor = Color.White,
                tonalElevation = 14.dp,
            ) {
                MainTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        MainTab.Home -> Icons.Default.Home
                        MainTab.Discover -> Icons.Default.Search
                        MainTab.Create -> Icons.Default.Add
                        MainTab.Inbox -> Icons.Default.ChatBubble
                        MainTab.Profile -> Icons.Default.Person
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = {
                            if (tab == MainTab.Create) {
                                showCreateOptions = true
                            } else {
                                if (tab == MainTab.Home) savedMode = false
                                selectedTab = tab
                            }
                        },
                        icon = {
                            if (tab == MainTab.Create) {
                                Box(
                                    Modifier.size(42.dp)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFF36E8E3), Color(0xFF168FA4))
                                            ),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .border(1.dp, Color(0xFF8AFFFF).copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(icon, contentDescription = tab.label, tint = Color(0xFF071218), modifier = Modifier.size(25.dp))
                                }
                            } else {
                                Icon(icon, contentDescription = tab.label, modifier = Modifier.size(22.dp))
                            }
                        },
                        label = { Text(tab.label, fontSize = 10.sp, fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF36E8E3),
                            selectedTextColor = Color.White,
                            unselectedIconColor = Color.LightGray,
                            unselectedTextColor = Color.LightGray,
                            indicatorColor = Color(0xFF183642)
                        )
                    )
                }
            }
            }
        }
    ) { padding ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        when (selectedTab) {
            MainTab.Home -> VideoFeed(
                videos = if (savedMode) savedFeed else videos, sponsoredAds = sponsoredAds, api = api,
                dataSaverEnabled = dataSaverEnabled,
                adProvince = adProvince,
                onAdProvinceChange = { selected ->
                    adProvince = selected
                    context.getSharedPreferences("amizok_ads", Context.MODE_PRIVATE).edit().putString("province", selected).apply()
                },
                onAdImpression = { campaignId ->
                    if (api.isSignedIn && campaignId.isNotBlank()) scope.launch {
                        apiRequestResult { api.recordAdEvent(campaignId, "impression") }
                    }
                },
                onAdClick = { ad ->
                    val campaignId = ad.optString("id")
                    if (api.isSignedIn && campaignId.isNotBlank()) scope.launch {
                        apiRequestResult { api.recordAdEvent(campaignId, "click") }
                    }
                    val destination = ad.optString("destination_url").ifBlank { "" }
                    val phone = ad.optString("contact_phone").ifBlank { "" }
                    runCatching {
                        when {
                            destination.startsWith("https://", true) -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(destination)))
                            phone.isNotBlank() -> context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone)))
                        }
                    }.onFailure { notice = "تعذر فتح رابط الإعلان أو رقم التواصل." }
                },
                liked = liked, saved = saved, followed = followed,
                authorizationToken = api.bearerToken(),
                followingOnly = followingOnly,
                savedMode = savedMode,
                onExitSaved = {
                    savedMode = false
                    if (api.isConfigured) scope.launch {
                        apiRequestResult { val remote = api.feed(followingOnly); applyRemoteFeed(remote) }
                    }
                },
                onFeedModeChange = { onlyFollowing ->
                    savedMode = false
                    followingOnly = onlyFollowing
                    if (onlyFollowing && api.isConfigured && !api.isSignedIn) showAuth = true
                    else if (api.isConfigured) scope.launch {
                        apiRequestResult {
                            val remote = api.feed(onlyFollowing)
                            applyRemoteFeed(remote)
                        }.onFailure { notice = it.message ?: "تعذر تحميل الخلاصة." }
                    }
                },
                onDiscover = { selectedTab = MainTab.Discover },
                onCreateCamera = { showCreatorCamera = true },
                onInbox = { selectedTab = MainTab.Inbox },
                modifier = Modifier.padding(padding),
                onLike = { id ->
                    val willLike = id !in liked
                    if (api.isConfigured && !api.isSignedIn) showAuth = true
                    else {
                        if (willLike) liked.add(id) else liked.remove(id)
                        if (api.isConfigured && id.toLongOrNull() == null && !id.startsWith("local-")) {
                            scope.launch {
                                apiRequestResult { api.like(id,willLike) }
                                    .onFailure {
                                        if (willLike) liked.remove(id) else liked.add(id)
                                        notice = it.message ?: "تعذر تحديث الإعجاب؛ أعدنا الحالة السابقة."
                                    }
                            }
                        }
                    }
                },
                onSave = { id ->
                    val willSave = id !in saved
                    if (api.isConfigured && !api.isSignedIn) showAuth = true
                    else {
                        if (willSave) saved.add(id) else saved.remove(id)
                        if (savedMode && !willSave) savedFeed.removeAll { it.id == id }
                        if (api.isConfigured && id.toLongOrNull() == null && !id.startsWith("local-")) {
                            scope.launch {
                                apiRequestResult { api.save(id,willSave) }
                                    .onFailure {
                                        if (willSave) saved.remove(id) else saved.add(id)
                                        if (savedMode && !willSave) {
                                            videos.firstOrNull { it.id == id }?.let { item ->
                                                if (savedFeed.none { it.id == id }) savedFeed.add(item)
                                            }
                                        }
                                        notice = it.message ?: "تعذر تحديث المحفوظات؛ أعدنا الحالة السابقة."
                                    }
                            }
                        }
                    }
                },
                onComment = { commentVideo = it },
                onFollow = { handle ->
                    val willFollow = handle !in followed
                    if (api.isConfigured && !api.isSignedIn) showAuth = true
                    else {
                        if (willFollow) followed.add(handle) else followed.remove(handle)
                        if (api.isConfigured && handle != "@my_account") {
                            scope.launch {
                                apiRequestResult { api.follow(handle,willFollow) }
                                    .onFailure {
                                        if (willFollow) followed.remove(handle) else followed.add(handle)
                                        notice = it.message ?: "تعذر تحديث المتابعة؛ أعدنا الحالة السابقة."
                                    }
                            }
                        }
                    }
                },
                onView = { id, watchedMs ->
                    if (api.isConfigured && api.isSignedIn && id.toLongOrNull() == null && !id.startsWith("local-")) {
                        scope.launch { apiRequestResult { api.recordView(id,watchedMs) } }
                    }
                },
                onShare = { video ->
                    if (api.isConfigured && api.isSignedIn && video.id.toLongOrNull() == null && !video.id.startsWith("local-")) {
                        scope.launch {
                            apiRequestResult { api.recordShare(video.id) }
                                .onSuccess { result ->
                                    val updated = video.copy(shares = result.optLong("shares").toString())
                                    val feedIndex = videos.indexOfFirst { it.id == video.id }
                                    if (feedIndex >= 0) videos[feedIndex] = updated
                                    val savedIndex = savedFeed.indexOfFirst { it.id == video.id }
                                    if (savedIndex >= 0) savedFeed[savedIndex] = updated
                                }
                                .onFailure { notice = it.message ?: "تعذر تسجيل مشاركة الفيديو." }
                        }
                    }
                    shareVideo(context, video)
                },
                onMore = { video -> moreVideo = video; showMore = true }
            )
            MainTab.Discover -> DiscoverPage(videos, api, Modifier.padding(padding))
            MainTab.Inbox -> InboxPage(api = api, onNeedAuth = { showAuth = true }, modifier = Modifier.padding(padding))
            MainTab.Profile -> ProfilePage(
                videos.filter { it.handle == "@my_account" || it.creator == "حسابي" || it.handle == "@" + account?.optString("handle") },
                liked.size, followed.size, saved.size, privateAccount, privacyUpdating, bio,
                account = account,
                api = api,
                dataSaverEnabled = dataSaverEnabled,
                onDataSaverChange = { enabled ->
                    dataSaverEnabled = enabled
                    appPreferences.edit().putBoolean("data_saver_enabled", enabled).apply()
                },
                apiConfigured = api.isConfigured,
                onAuthClick = { showAuth = true },
                onAddFriends = { savedMode = false; selectedTab = MainTab.Discover },
                onSignOut = {
                    api.signOut()
                    account = null
                    liked.clear(); saved.clear(); followed.clear(); privateAccount = false
                    // Notify Google credential providers after an explicit in-app sign-out.
                    scope.launch { clearGoogleCredentialState(context) }
                }, 
                onPrivateChange = { value ->
                    if (privacyUpdating) {
                        Unit
                    } else if (api.isConfigured && !api.isSignedIn) {
                        notice = "سجّل الدخول أولاً حتى نحدّث إعداد الخصوصية."
                    } else if (api.isConfigured) {
                        privacyUpdating = true
                        scope.launch {
                            apiRequestResult { api.updateProfile(isPrivate = value) }
                                .onSuccess {
                                    privateAccount = value
                                    account = account?.let {
                                        JSONObject(it.toString()).put("is_private", if (value) 1 else 0)
                                    }
                                    notice = if (value) "تم تفعيل الحساب الخاص." else "أصبح الحساب عاماً."
                                }
                                .onFailure { notice = it.message ?: "تعذر تحديث الخصوصية؛ بقي الإعداد السابق." }
                            privacyUpdating = false
                        }
                    } else {
                        privateAccount = value
                    }
                },
                onProfileSave = { name, newBio ->
                    if (api.isConfigured && api.isSignedIn) scope.launch {
                        apiRequestResult {
                            api.updateProfile(displayName = name, bio = newBio)
                            bio = newBio
                            account = account?.let { JSONObject(it.toString()).put("display_name", name).put("bio", newBio) }
                            notice = "تم تحديث الملف الشخصي."
                        }.onFailure { notice = it.message ?: "تعذر حفظ الملف الشخصي." }
                    }
                },
                onSaved = {
                    if (api.isConfigured && api.isSignedIn) scope.launch {
                        apiRequestResult {
                            val remote = api.savedVideos()
                            savedFeed.clear(); savedFeed.addAll(remote)
                            savedMode = true
                            selectedTab = MainTab.Home
                        }.onFailure { notice = it.message ?: "تعذر تحميل المحفوظات." }
                    } else {
                        savedFeed.clear(); savedFeed.addAll(videos.filter { it.id in saved })
                        savedMode = true
                        selectedTab = MainTab.Home
                    }
                }
            )
            MainTab.Create -> Unit
        }
        }
    }

    if (showCreateOptions) {
        Dialog(
            onDismissRequest = { showCreateOptions = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF070B10),
                shape = RoundedCornerShape(0.dp)
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AmizokBrandMark(Modifier.size(38.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("استوديو أميزوك", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text("حوّل فكرتك إلى محتوى يستحق المشاهدة", color = Color(0xFF9CB2C1), fontSize = 11.sp)
                        }
                        TextButton(onClick = { showCreateOptions = false }) { Text("إغلاق", color = Color.LightGray) }
                    }
                    Spacer(Modifier.height(20.dp))
                    Box(
                        Modifier.fillMaxWidth().weight(1f)
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF102D43), Color(0xFF101B25), Color(0xFF12372F))),
                                RoundedCornerShape(28.dp)
                            )
                            .border(1.dp, Color(0x5535D6A2), RoundedCornerShape(28.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(104.dp).background(Color(0x332D9DCE), CircleShape)
                                    .border(1.dp, Color(0xFF36E8E3), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(com.ameer.amizok.R.drawable.amizok_logo),
                                    contentDescription = "شعار AMIZOK",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(20.dp))
                                )
                            }
                            Text("مساحة الإبداع", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("اختار نوع المحتوى وابدأ من جهازك", color = Color(0xFFB8C6D2), fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("فيديو عمودي", "صورة", "قصة").forEach { label ->
                                    Surface(color = Color(0x332D9DCE), shape = RoundedCornerShape(20.dp)) {
                                        Text(label, color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("شنو تحب تنشر اليوم؟", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("اختار أحد المسارات التالية، وتكمل أدوات التحرير والنشر بعدها.", color = Color(0xFF9CB2C1), fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            showCreateOptions = false
                            if (api.isConfigured && !api.isSignedIn) {
                                showAuth = true
                            } else {
                                showCreatorCamera = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("فتح الكاميرا والتصوير") }
                    Button(
                        onClick = {
                            showCreateOptions = false
                            if (hasSavedDraft && pendingVideoUri == null) {
                                val prefs = context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE)
                                val savedUri = prefs.getString("video_uri", null)
                                if (!savedUri.isNullOrBlank()) {
                                    scope.launch {
                                        runCatching {
                                            val restoredUri = Uri.parse(savedUri)
                                            pendingVideoUri = restoredUri
                                            videoDurationMs = withContext(Dispatchers.IO) { readVideoDurationMs(context, restoredUri) }
                                            val draftDurationSeconds = (videoDurationMs / 1000f).coerceAtLeast(1f)
                                            trimStartSeconds = prefs.getFloat("trim_start_seconds", 0f)
                                                .coerceIn(0f, (draftDurationSeconds - 1f).coerceAtLeast(0f))
                                            trimEndSeconds = prefs.getFloat("trim_end_seconds", draftDurationSeconds)
                                                .coerceIn((trimStartSeconds + 1f).coerceAtMost(draftDurationSeconds), draftDurationSeconds)
                                            publishCaption = prefs.getString("caption", "") ?: ""
                                            publishVisibility = prefs.getString("visibility", "public") ?: "public"
                                            muteOriginalAudio = prefs.getBoolean("mute_original_audio", false)
                                            rotationDegrees = prefs.getInt("rotation_degrees", 0)
                                            videoZoom = prefs.getFloat("video_zoom", 1f).coerceIn(1f, 2f)
                                        }.onFailure { notice = "تعذر استرجاع المسودة المحفوظة." }
                                    }
                                } else {
                                    hasSavedDraft = false
                                    picker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                }
                            } else picker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("اختيار فيديو وتحريره", fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = {
                            showCreateOptions = false
                            if (hasSavedImageDraft) {
                                val prefs = context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE)
                                val savedUri = prefs.getString("image_uri", null)
                                if (!savedUri.isNullOrBlank()) {
                                    runCatching {
                                        pendingImageUri = Uri.parse(savedUri)
                                        publishCaption = prefs.getString("caption", "") ?: ""
                                        publishVisibility = prefs.getString("visibility", "public") ?: "public"
                                    }.onFailure { notice = "تعذر استرجاع مسودة الصورة." }
                                } else {
                                    hasSavedImageDraft = false
                                    imagePicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            } else {
                                imagePicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text(if (hasSavedImageDraft) "استكمال مسودة الصورة" else "نشر صورة في الصفحة الرئيسية") }
                    OutlinedButton(
                        onClick = { showCreateOptions = false; storyUploadPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("نشر قصة صورة أو فيديو") }
                    Text("AMIZOK • اصنعها بطريقتك", color = Color(0xFF36E8E3), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
                }
            }
        }
    }

    if (showCreatorCamera) {
        CreatorCameraScreen(
            onClose = { showCreatorCamera = false },
            onGallery = {
                showCreatorCamera = false
                picker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            },
            onVideoReady = { capturedUri ->
                showCreatorCamera = false
                pendingVideoUri = capturedUri
                publishCaption = ""
                publishVisibility = "public"
                muteOriginalAudio = false
                rotationDegrees = 0
                videoZoom = 1f
                scope.launch {
                    videoDurationMs = withContext(Dispatchers.IO) { readVideoDurationMs(context, capturedUri) }
                    trimStartSeconds = 0f
                    trimEndSeconds = (videoDurationMs / 1000f).coerceAtLeast(1f)
                }
            }
        )
    }

    pendingVideoUri?.let { selectedUri ->
        AlertDialog(
            onDismissRequest = { if (!isPublishing) pendingVideoUri = null },
            title = { Text("تفاصيل الفيديو") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("أضف وصفاً وهاشتاغات حتى يوصل الفيديو للمهتمين.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = publishCaption,
                        onValueChange = { publishCaption = it.take(2000) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("الوصف والهاشتاغات") },
                        placeholder = { Text("اكتب وصف الفيديو... #AMIZOK #ترند") },
                        minLines = 3,
                        maxLines = 6
                    )
                    Text("${publishCaption.length}/2000", modifier = Modifier.align(Alignment.End), style = MaterialTheme.typography.labelSmall)
                    Text("من يمكنه مشاهدة الفيديو؟", fontWeight = FontWeight.Bold)
                    listOf("public" to "الجميع", "followers" to "المتابعون", "private" to "أنا فقط").forEach { (value, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { publishVisibility = value }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = publishVisibility == value, onClick = { publishVisibility = value })
                            Text(label, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (videoDurationMs > 1000L) {
                        Divider()
                        Text("محرر الفيديو • قص البداية والنهاية", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                        Text("المدة الأصلية: ${videoDurationMs / 1000f} ثانية", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text("بداية القص: ${trimStartSeconds.toInt()} ثانية", color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = trimStartSeconds,
                            onValueChange = { trimStartSeconds = it.coerceAtMost(trimEndSeconds - 1f) },
                            valueRange = 0f..(videoDurationMs / 1000f - 1f).coerceAtLeast(0f)
                        )
                        Text("نهاية القص: ${trimEndSeconds.toInt()} ثانية", color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = trimEndSeconds,
                            onValueChange = { trimEndSeconds = it.coerceAtLeast(trimStartSeconds + 1f) },
                            valueRange = (trimStartSeconds + 1f).coerceAtMost(videoDurationMs / 1000f)..(videoDurationMs / 1000f)
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الدوران: ${rotationDegrees}°", color = Color.White, fontSize = 12.sp)
                            OutlinedButton(enabled = !isTrimming && !isPublishing, onClick = { rotationDegrees = (rotationDegrees + 90) % 360 }) { Text("تدوير 90°") }
                        }
                        Text("تكبير الصورة: ${"%.1f".format(videoZoom)}x", color = Color.White, fontSize = 12.sp)
                        Slider(value = videoZoom, onValueChange = { videoZoom = it.coerceIn(1f, 2f) }, valueRange = 1f..2f, enabled = !isTrimming && !isPublishing)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !isTrimming && (muteOriginalAudio || rotationDegrees != 0 || videoZoom > 1.001f || trimStartSeconds > 0f || trimEndSeconds < videoDurationMs / 1000f - 0.5f),
                                onClick = {
                                    isTrimming = true
                                    val startMs = (trimStartSeconds * 1000f).toLong()
                                    val endMs = (trimEndSeconds * 1000f).toLong()
                                    val output = File(context.filesDir, "amizok_edit_${System.currentTimeMillis()}.mp4")
                                    val clipped = MediaItem.Builder()
                                        .setUri(selectedUri)
                                        .setClippingConfiguration(
                                            MediaItem.ClippingConfiguration.Builder()
                                                .setStartPositionMs(startMs)
                                                .setEndPositionMs(endMs)
                                                .build()
                                        )
                                        .build()
                                    runCatching {
                                        Transformer.Builder(context)
                                            .addListener(object : Transformer.Listener {
                                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                                    scope.launch {
                                                        pendingVideoUri = Uri.fromFile(output)
                                                        videoDurationMs = (endMs - startMs).coerceAtLeast(1000L)
                                                        trimStartSeconds = 0f
                                                        trimEndSeconds = videoDurationMs / 1000f
                                                        muteOriginalAudio = false
                                                        rotationDegrees = 0
                                                        videoZoom = 1f
                                                        isTrimming = false
                                                        notice = "تم تطبيق التعديلات وحفظ النسخة المعدّلة."
                                                    }
                                                }
                                                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                                    scope.launch {
                                                        isTrimming = false
                                                        notice = "تعذر قص الفيديو: " + (exportException.message ?: "صيغة الفيديو غير مدعومة.")
                                                    }
                                                }
                                            })
                                            .build()
                                             .start(
                                                EditedMediaItem.Builder(clipped)
                                                    .setRemoveAudio(muteOriginalAudio)
                                                    .setEffects(Effects(emptyList(), if (rotationDegrees == 0 && videoZoom <= 1.001f) emptyList() else listOf(
                                                        ScaleAndRotateTransformation.Builder()
                                                            .setRotationDegrees(rotationDegrees.toFloat())
                                                            .setScale(videoZoom, videoZoom)
                                                            .build()
                                                    )))
                                                    .build(),
                                                output.absolutePath
                                            )
                                    }.onFailure {
                                        isTrimming = false
                                        notice = it.message ?: "تعذر بدء محرر الفيديو."
                                    }
                                }
                            ) { Text(if (isTrimming) "جارٍ تجهيز الفيديو..." else "تطبيق التعديلات") }
                            TextButton(
                                enabled = !isTrimming,
                                onClick = {
                                    trimStartSeconds = 0f
                                    trimEndSeconds = videoDurationMs / 1000f
                                    muteOriginalAudio = false
                                    rotationDegrees = 0
                                    videoZoom = 1f
                                }
                            ) { Text("إعادة ضبط") }
                        }
                        if (isTrimming) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("يتم تجهيز الفيديو المعدّل على الجهاز. لا تغلق التطبيق.", color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                    Divider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("كتم الصوت الأصلي", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("ينشئ نسخة فيديو صامتة قبل النشر.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = muteOriginalAudio, onCheckedChange = { muteOriginalAudio = it }, enabled = !isTrimming && !isPublishing)
                    }
                    Text("الموسيقى الخارجية غير مضافة حالياً؛ لن نستخدم مقاطع غير مرخّصة.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isPublishing && !isTrimming,
                    onClick = {
                        if (isPublishing || isTrimming) return@TextButton
                        isPublishing = true
                        val caption = publishCaption.trim()
                        context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE).edit()
                            .putString("video_uri", selectedUri.toString())
                            .putString("caption", publishCaption)
                            .putString("visibility", publishVisibility)
                            .putBoolean("mute_original_audio", muteOriginalAudio)
                            .putInt("rotation_degrees", rotationDegrees)
                            .putFloat("video_zoom", videoZoom)
                            .putFloat("trim_start_seconds", trimStartSeconds)
                            .putFloat("trim_end_seconds", trimEndSeconds)
                            .apply()
                        hasSavedDraft = true
                        scope.launch {
                            try {
                                if (api.isConfigured) {
                                    api.uploadVideo(selectedUri, caption, publishVisibility, videoDurationMs)
                                    val remote = api.feed(followingOnly)
                                    applyRemoteFeed(remote)
                                } else {
                                    videos.add(0, VideoItem(
                                        id = "local-${System.currentTimeMillis()}",
                                        creator = "حسابي", handle = "@my_account",
                                        caption = caption.ifBlank { "فيديو جديد على AMIZOK 🎬" },
                                        music = "الصوت الأصلي", likes = "0", comments = "0", shares = "0",
                                        backgroundStart = 0xFF24123C, backgroundEnd = 0xFF092C35,
                                        videoUri = selectedUri.toString()
                                    ))
                                }
                                context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE).edit().clear().apply()
                                hasSavedDraft = false
                                pendingVideoUri = null
                                selectedTab = MainTab.Home
                                notice = "تم نشر الفيديو على AMIZOK."
                            } catch (error: Exception) {
                                context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE).edit()
                                    .putString("video_uri", selectedUri.toString())
                                    .putString("caption", publishCaption)
                                    .putString("visibility", publishVisibility)
                                    .putBoolean("mute_original_audio", muteOriginalAudio)
                            .putInt("rotation_degrees", rotationDegrees)
                            .putFloat("video_zoom", videoZoom)
                                    .putFloat("trim_start_seconds", trimStartSeconds)
                                    .putFloat("trim_end_seconds", trimEndSeconds)
                                    .apply()
                                hasSavedDraft = true
                                notice = (error.message ?: "تعذر نشر الفيديو.") + " تم الاحتفاظ بالمسودة حتى لا تفقد الفيديو."
                            } finally {
                                isPublishing = false
                            }
                        }
                    }
                ) { Text(if (isPublishing) "جارٍ النشر..." else "نشر الفيديو") }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !isPublishing && !isTrimming, onClick = {
                        context.getSharedPreferences("amizok_publish_draft", Context.MODE_PRIVATE).edit()
                            .putString("video_uri", selectedUri.toString())
                            .putString("caption", publishCaption)
                            .putString("visibility", publishVisibility)
                            .putBoolean("mute_original_audio", muteOriginalAudio)
                            .putInt("rotation_degrees", rotationDegrees)
                            .putFloat("video_zoom", videoZoom)
                            .putFloat("trim_start_seconds", trimStartSeconds)
                            .putFloat("trim_end_seconds", trimEndSeconds)
                            .apply()
                        hasSavedDraft = true
                        pendingVideoUri = null
                        notice = "تم حفظ المسودة على هذا الجهاز."
                    }) { Text("حفظ كمسودة") }
                    TextButton(enabled = !isPublishing && !isTrimming, onClick = { pendingVideoUri = null }) { Text("إلغاء") }
                }
            }
        )
    }

    pendingImageUri?.let { selectedUri ->
        val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, selectedUri) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(selectedUri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
            }
        }
        AlertDialog(
            onDismissRequest = { if (!isPublishing) pendingImageUri = null },
            title = { Text("تفاصيل الصورة") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (preview != null) Image(bitmap = preview!!, contentDescription = "معاينة الصورة قبل النشر", modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit)
                    else Text("تعذر عرض معاينة الصورة.", color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(value = publishCaption, onValueChange = { publishCaption = it.take(2000) }, modifier = Modifier.fillMaxWidth(), label = { Text("وصف الصورة والهاشتاغات") }, placeholder = { Text("اكتب وصف الصورة... #AMIZOK") }, minLines = 3, maxLines = 6)
                    Text("من يمكنه مشاهدة الصورة؟", fontWeight = FontWeight.Bold)
                    listOf("public" to "الجميع", "followers" to "المتابعون", "private" to "أنا فقط").forEach { (value, label) ->
                        Row(Modifier.fillMaxWidth().clickable { publishVisibility = value }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = publishVisibility == value, onClick = { publishVisibility = value })
                            Text(label, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Text("JPG أو PNG أو WebP • الحد الأقصى 10 ميغابايت", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = !isPublishing && preview != null, onClick = {
                    if (isPublishing) return@TextButton
                    isPublishing = true
                    val caption = publishCaption.trim()
                    context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE).edit()
                        .putString("image_uri", selectedUri.toString())
                        .putString("caption", publishCaption)
                        .putString("visibility", publishVisibility)
                        .apply()
                    hasSavedImageDraft = true
                    scope.launch {
                        try {
                            if (api.isConfigured) {
                                api.uploadImage(selectedUri, caption, publishVisibility)
                                applyRemoteFeed(api.feed(followingOnly))
                            } else {
                                videos.add(0, VideoItem(id = "local-image-${System.currentTimeMillis()}", creator = "حسابي", handle = "@my_account", caption = caption.ifBlank { "صورة جديدة على AMIZOK 📷" }, music = "صورة", likes = "0", comments = "0", shares = "0", backgroundStart = 0xFF24123C, backgroundEnd = 0xFF092C35, videoUri = selectedUri.toString(), mediaType = "image"))
                            }
                            context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE).edit().clear().apply()
                            hasSavedImageDraft = false
                            pendingImageUri = null
                            selectedTab = MainTab.Home
                            notice = "تم نشر الصورة في الصفحة الرئيسية."
                        } catch (error: Exception) {
                            context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE).edit()
                                .putString("image_uri", selectedUri.toString())
                                .putString("caption", publishCaption)
                                .putString("visibility", publishVisibility)
                                .apply()
                            hasSavedImageDraft = true
                            notice = (error.message ?: "تعذر نشر الصورة.") + " تم الاحتفاظ بمسودة الصورة."
                        } finally {
                            isPublishing = false
                        }
                    }
                }) { Text(if (isPublishing) "جارٍ النشر..." else "نشر الصورة") }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !isPublishing, onClick = {
                        context.getSharedPreferences("amizok_image_draft", Context.MODE_PRIVATE).edit()
                            .putString("image_uri", selectedUri.toString())
                            .putString("caption", publishCaption)
                            .putString("visibility", publishVisibility)
                            .apply()
                        hasSavedImageDraft = true
                        pendingImageUri = null
                        notice = "تم حفظ مسودة الصورة على هذا الجهاز."
                    }) { Text("حفظ كمسودة") }
                    TextButton(enabled = !isPublishing, onClick = { pendingImageUri = null }) { Text("إلغاء") }
                }
            }
        )
    }

    commentVideo?.let { video ->
        CommentsDialog(video = video, api = api, onNeedAuth = { showAuth = true }, onDismiss = { commentVideo = null })
    }
    if (showAuth) {
        AuthDialog(
            api = api,
            context = context,
            onDismiss = { showAuth = false },
            onSuccess = { user ->
                account = user
                showAuth = false
                scope.launch {
                    apiRequestResult {
                        val current = api.currentUser().optJSONObject("user")
                        if (current != null) {
                            account = current
                            privateAccount = current.optInt("is_private") == 1
                            bio = current.optString("bio",bio)
                        }
                        val remote = api.feed(followingOnly)
                        applyRemoteFeed(remote)
                        val remoteSaved = api.savedVideos()
                        saved.clear()
                        saved.addAll(remoteSaved.map { it.id })
                    }.onFailure { notice = it.message ?: "تعذر تحميل الخلاصة." }
                }
            }
        )
    }
    notice?.let { message ->
        AlertDialog(
            onDismissRequest = { notice = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("حسناً") } }
        )
    }
    if (showMore) {
        AlertDialog(
            onDismissRequest = { showMore = false },
            title = { Text("خيارات الفيديو") },
            text = {
                Column {
                    Text("اختر الإجراء المطلوب لهذا الفيديو.")
                    if (moreVideo != null && moreVideo?.handle == "@" + account?.optString("handle")) {
                        TextButton(onClick = {
                            val video = moreVideo
                            showMore = false
                            if (video != null && api.isConfigured && api.isSignedIn) {
                                scope.launch {
                                    apiRequestResult {
                                        api.deleteVideo(video.id)
                                        videos.removeAll { it.id == video.id }
                                        savedFeed.removeAll { it.id == video.id }
                                        saved.remove(video.id)
                                    }.onSuccess { notice = "تم حذف الفيديو." }
                                        .onFailure { notice = it.message ?: "تعذر حذف الفيديو." }
                                }
                            } else {
                                notice = "سجّل الدخول لحذف الفيديو."
                            }
                        }) { Text("حذف الفيديو", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = {
                        val video = moreVideo
                        showMore = false
                        if (video != null && api.isConfigured && api.isSignedIn) {
                            scope.launch {
                                apiRequestResult { api.repost(video.id,true) }
                                    .onSuccess { notice = "تمت إعادة نشر الفيديو في حسابك." }
                                    .onFailure { notice = it.message ?: "تعذر إعادة نشر الفيديو." }
                            }
                        } else if (api.isConfigured) showAuth = true
                        else notice = "تحتاج إلى تسجيل الدخول لإعادة النشر."
                    }) { Text("إعادة نشر الفيديو") }
                    TextButton(onClick = {
                        val video = moreVideo
                        showMore = false
                        if (video != null && api.isConfigured && api.isSignedIn) {
                            scope.launch {
                                apiRequestResult { api.report("video",video.id,"inappropriate") }
                                    .onSuccess { notice = "تم إرسال البلاغ للمراجعة." }
                                    .onFailure { notice = it.message ?: "تعذر إرسال البلاغ." }
                            }
                        } else if (api.isConfigured) showAuth = true
                        else notice = "سيتم تفعيل البلاغات بعد نشر الخادم."
                    }) { Text("الإبلاغ عن الفيديو") }
                    TextButton(onClick = {
                        val video = moreVideo
                        showMore = false
                        if (video != null && api.isConfigured && api.isSignedIn) {
                            scope.launch {
                                apiRequestResult {
                                    api.block(video.handle,true)
                                    val remote = api.feed(followingOnly)
                                    applyRemoteFeed(remote)
                                }.onFailure { notice = it.message ?: "تعذر حظر الحساب." }
                            }
                        } else if (api.isConfigured) showAuth = true
                        else notice = "سيتم تفعيل الحظر بعد نشر الخادم."
                    }) { Text("حظر صاحب الحساب",color=MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { showMore = false }) { Text("إغلاق") } }
        )
    }
    if (showLaunchIntro) {
        AmizokLaunchIntro(
            onFinished = { showLaunchIntro = false }
        )
    }
    }
}

@Composable
private fun AmizokLaunchIntro(onFinished: () -> Unit) {
    var revealed by remember { mutableStateOf(false) }
    var fadingOut by remember { mutableStateOf(false) }
    val logoScale by animateFloatAsState(
        targetValue = if (revealed) 1f else 0.76f,
        animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
        label = "amizok-logo-scale"
    )
    val logoAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(durationMillis = 850),
        label = "amizok-logo-alpha"
    )
    val exitAlpha by animateFloatAsState(
        targetValue = if (fadingOut) 0f else 1f,
        animationSpec = tween(durationMillis = 280),
        label = "amizok-intro-exit"
    )
    val glow = rememberInfiniteTransition(label = "amizok-glow")
    val glowScale by glow.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "amizok-glow-scale"
    )

    LaunchedEffect(Unit) {
        delay(180)
        revealed = true
        delay(4520)
        fadingOut = true
        delay(300)
        onFinished()
    }

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = exitAlpha }
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF080B10), Color(0xFF101923), Color(0xFF080B10))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(300.dp)
                .graphicsLayer {
                    scaleX = glowScale
                    scaleY = glowScale
                    alpha = 0.24f
                }
                .background(Color(0xFF123B43), CircleShape)
        )
        Box(
            Modifier.size(220.dp)
                .graphicsLayer {
                    scaleX = glowScale
                    scaleY = glowScale
                    alpha = 0.16f
                }
                .background(Color(0xFF36E8E3), CircleShape)
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp)
        ) {
            Image(
                painter = painterResource(com.ameer.amizok.R.drawable.amizok_logo),
                contentDescription = "شعار AMIZOK",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(174.dp)
                    .graphicsLayer {
                        scaleX = logoScale
                        scaleY = logoScale
                        alpha = logoAlpha
                    }
            )
            Spacer(Modifier.height(25.dp))
            Text(
                "AMIZOK",
                color = Color(0xFFF4F7FA),
                fontSize = 31.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp,
                modifier = Modifier.graphicsLayer { alpha = logoAlpha }
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "عالمك… بإبداعك",
                color = Color(0xFF36E8E3),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.graphicsLayer { alpha = logoAlpha }
            )
        }
        Text(
            "© 2026 AMIZOK • جميع الحقوق محفوظة",
            color = Color(0xFF8FA1AC),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp)
                .graphicsLayer { alpha = logoAlpha }
        )
    }
}

@Composable
private fun AmizokBrandMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = com.ameer.amizok.R.drawable.amizok_logo),
        contentDescription = "شعار AMIZOK",
        modifier = modifier.clip(RoundedCornerShape(9.dp)),
        contentScale = ContentScale.Crop
    )
}

@Composable
private fun VideoFeed(
    videos: List<VideoItem>, sponsoredAds: JSONArray, api: AmizokApiClient,
    adProvince: String, onAdProvinceChange: (String) -> Unit,
    dataSaverEnabled: Boolean,
    onAdImpression: (String) -> Unit, onAdClick: (JSONObject) -> Unit,
    liked: List<String>, saved: List<String>, followed: List<String>,
    authorizationToken: String?, followingOnly: Boolean, savedMode: Boolean, onExitSaved: () -> Unit,
    onFeedModeChange: (Boolean) -> Unit,
    onDiscover: () -> Unit, onCreateCamera: () -> Unit, onInbox: () -> Unit,
    modifier: Modifier, onLike: (String) -> Unit, onSave: (String) -> Unit, onView: (String,Long) -> Unit,
    onComment: (VideoItem) -> Unit, onFollow: (String) -> Unit,
    onShare: (VideoItem) -> Unit, onMore: (VideoItem) -> Unit
) {
    var showProvinceMenu by remember { mutableStateOf(false) }
    val feedPages = remember(videos, sponsoredAds) {
        buildList<Pair<VideoItem?, JSONObject?>> {
            videos.forEachIndexed { index, video ->
                add(video to null)
                if ((index + 1) % 5 == 0 && sponsoredAds.length() > 0) {
                    val adIndex = ((index + 1) / 5 - 1) % sponsoredAds.length()
                    sponsoredAds.optJSONObject(adIndex)?.let { add(null to it) }
                }
            }
        }
    }
    val pagerState = rememberPagerState(pageCount = { feedPages.size })
    LaunchedEffect(pagerState.currentPage, feedPages) {
        feedPages.getOrNull(pagerState.currentPage)?.second?.optString("id")
            ?.takeIf { it.isNotBlank() }?.let(onAdImpression)
    }
    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (feedPages.isNotEmpty()) {
            VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize(), key = { index ->
                feedPages[index].first?.id ?: ("sponsored-" + feedPages[index].second?.optString("id"))
            }) { page ->
                val (video, ad) = feedPages[page]
                if (video != null) VideoCard(
                    video = video,
                    dataSaverEnabled = dataSaverEnabled,
                    isActive = pagerState.currentPage == page && !pagerState.isScrollInProgress,
                    api = api,
                    isLiked = video.id in liked,
                    isSaved = video.id in saved,
                    isFollowed = video.handle in followed,
                    authorizationToken = authorizationToken,
                    onView = { onView(video.id,it) },
                    onLike = { onLike(video.id) },
                    onSave = { onSave(video.id) },
                    onComment = { onComment(video) },
                    onFollow = { onFollow(video.handle) },
                    onShare = { onShare(video) },
                    onMore = { onMore(video) }
                ) else if (ad != null) {
                    SponsoredAdCard(
                        ad = ad,
                        api = api,
                        isActive = pagerState.currentPage == page && !pagerState.isScrollInProgress,
                        onClick = { onAdClick(ad) }
                    )
                }
            }
        } else {
            Text("ماكو فيديوهات حالياً",color=Color.White,modifier=Modifier.align(Alignment.Center))
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (savedMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = Color.White, fontSize = 30.sp,
                        modifier = Modifier.clickable { onExitSaved() })
                    Text("المحفوظات", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                AmizokBrandMark(
                    Modifier.size(38.dp).clickable { onCreateCamera() }
                        .border(1.dp, Color(0xFF36E8E3).copy(alpha = 0.55f), RoundedCornerShape(11.dp))
                )
                Row(
                    Modifier.clip(RoundedCornerShape(22.dp))
                        .background(Color(0x660A1118))
                        .border(1.dp, Color(0x5536E8E3), RoundedCornerShape(22.dp))
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(17.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onFeedModeChange(true) }
                    ) {
                        Text("أتابعهم", color = if (followingOnly) Color.White else Color(0xFFB5C5D1),
                            fontSize = 14.sp, fontWeight = if (followingOnly) FontWeight.Bold else FontWeight.Medium)
                        if (followingOnly) Box(Modifier.padding(top = 4.dp).width(22.dp).height(3.dp)
                            .background(Color(0xFF36E8E3), RoundedCornerShape(4.dp)))
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onFeedModeChange(false) }
                    ) {
                        Text("لك", color = if (!followingOnly) Color.White else Color(0xFFB5C5D1),
                            fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (!followingOnly) Box(Modifier.padding(top = 4.dp).width(22.dp).height(3.dp)
                            .background(Color(0xFF36E8E3), RoundedCornerShape(4.dp)))
                    }
                }
                Row(
                    Modifier.clip(RoundedCornerShape(22.dp))
                        .background(Color(0x660A1118))
                        .border(1.dp, Color(0x5536E8E3), RoundedCornerShape(22.dp)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        TextButton(
                            onClick = { showProvinceMenu = true },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text("📍 " + adProvinceLabel(adProvince), color = Color.White, fontSize = 10.sp, maxLines = 1)
                        }
                        DropdownMenu(
                            expanded = showProvinceMenu,
                            onDismissRequest = { showProvinceMenu = false }
                        ) {
                            iraqiAdProvinces.forEach { (code, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        showProvinceMenu = false
                                        if (code != adProvince) onAdProvinceChange(code)
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDiscover, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Search, contentDescription = "بحث", tint = Color.White,
                            modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onInbox, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.ChatBubble, contentDescription = "الرسائل", tint = Color.White,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}


@Composable
private fun SponsoredAdCard(ad: JSONObject, api: AmizokApiClient, isActive: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val mediaPath = ad.optString("media_url")
    val mediaType = ad.optString("media_type")
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, mediaPath, isActive) {
        if (!isActive) {
            value = null
        } else value = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(api.mediaUrl(mediaPath)).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
    }
    val player = remember(mediaPath, mediaType) {
        if (mediaType == "video" && mediaPath.isNotBlank()) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(api.mediaUrl(mediaPath)))
                repeatMode = ExoPlayer.REPEAT_MODE_ONE
                volume = 0f
                playWhenReady = false
                prepare()
            }
        } else null
    }
    LaunchedEffect(player, isActive) {
        if (isActive) player?.play() else player?.pause()
    }
    DisposableEffect(player) {
        onDispose { player?.release() }
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF10121A)).padding(horizontal = 18.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("إعلان ممول", color = Color(0xFFFFC66D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("AMIZOK", color = Color.LightGray, fontSize = 11.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(ad.optString("title"), color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        if (ad.optString("description").isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(ad.optString("description"), color = Color.LightGray, fontSize = 14.sp)
        }
        Spacer(Modifier.height(16.dp))
        if (mediaType == "video" && player != null) {
            AndroidView(
                factory = { PlayerView(it).apply { this.player = player; useController = false } },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        } else if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = "صورة إعلان ممول",
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentScale = ContentScale.Fit
            )
        } else {
            Box(
                Modifier.fillMaxWidth().weight(1f).background(Color(0xFF202B35), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Text("تعذر تحميل مادة الإعلان", color = Color.LightGray) }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text(if (ad.optString("contact_phone").isNotBlank()) "اعرف المزيد أو تواصل" else "اعرف المزيد")
        }
        Text("محتوى إعلاني مدفوع", color = Color.Gray, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
    }
}

@Composable
private fun VideoCard(
    video: VideoItem, api: AmizokApiClient, dataSaverEnabled: Boolean, isActive: Boolean, isLiked: Boolean, isSaved: Boolean, isFollowed: Boolean,
    authorizationToken: String?, onView: (Long) -> Unit, onLike: () -> Unit, onSave: () -> Unit, onComment: () -> Unit,
    onFollow: () -> Unit, onShare: () -> Unit, onMore: () -> Unit
) {
    val context = LocalContext.current
    val viewTrackingScope = rememberCoroutineScope()
    val autoplayEnabled = remember {
        context.getSharedPreferences("amizok_ui_settings", Context.MODE_PRIVATE).getBoolean("autoplay_enabled", true)
    }
    var clearMode by remember(video.id) { mutableStateOf(false) }
    var playbackSpeed by remember(video.id) { mutableFloatStateOf(1f) }
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(video.backgroundStart), Color(video.backgroundEnd)))
        )
    ) {
        if (video.videoUri != null && video.mediaType == "image") {
            val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, video.videoUri, authorizationToken) {
                value = api.loadImageBitmap(video.videoUri, authorizationToken)?.asImageBitmap()
            }
            if (image != null) {
                Image(bitmap = image!!, contentDescription = "منشور صورة", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF181820)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFF36E8E3))
                }
            }
        } else if (video.videoUri != null) {
            val player = remember(video.videoUri, authorizationToken, dataSaverEnabled) {
                val trackSelector = DefaultTrackSelector(context)
                if (dataSaverEnabled) {
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters().setMaxVideoSize(854, 480).build()
                    )
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                if (!authorizationToken.isNullOrBlank()) {
                    httpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $authorizationToken"))
                }
                val dataSourceFactory = DefaultDataSource.Factory(context,httpFactory)
                val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
                ExoPlayer.Builder(context).setTrackSelector(trackSelector).setMediaSourceFactory(mediaSourceFactory).build().apply {
                    setMediaItem(MediaItem.fromUri(video.videoUri))
                    repeatMode = ExoPlayer.REPEAT_MODE_ONE
                    playWhenReady = false
                    prepare()
                }
            }
            LaunchedEffect(player, isActive, autoplayEnabled) {
                if (isActive && autoplayEnabled) player.play() else player.pause()
            }
            DisposableEffect(player, video.id) {
                var recordedView = false
                var progressJob: Job? = null
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying && !recordedView && progressJob == null) {
                            progressJob = viewTrackingScope.launch {
                                repeat(40) {
                                    if (player.isPlaying && player.currentPosition >= 1000L) {
                                        recordedView = true
                                        onView(player.currentPosition)
                                        progressJob = null
                                        return@launch
                                    }
                                    delay(250)
                                }
                                progressJob = null
                            }
                        } else if (!isPlaying) {
                            progressJob?.cancel()
                            progressJob = null
                        }
                    }
                }
                player.addListener(listener)
                onDispose {
                    progressJob?.cancel()
                    player.removeListener(listener)
                    player.release()
                }
            }
            LaunchedEffect(player, playbackSpeed) { player.setPlaybackSpeed(playbackSpeed) }
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
                modifier = Modifier.fillMaxSize().clickable {
                    if (player.isPlaying) player.pause() else player.play()
                }
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("AMIZOK", color = Color.White.copy(alpha = .13f), fontSize = 42.sp, fontWeight = FontWeight.Black)
                Text("فيديو تجريبي", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("اختَر فيديو من زر النشر حتى تشوفه هنا", color = Color.White.copy(alpha = .7f), fontSize = 13.sp)
            }
        }
        if (!clearMode) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(150.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.48f), Color.Transparent)))
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(300.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
            )
        }
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (video.mediaType != "image") {
                TextButton(onClick = {
                    playbackSpeed = when (playbackSpeed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                }) {
                    Text("السرعة ${playbackSpeed}x", color = Color.White, fontSize = 11.sp)
                }
            }
            TextButton(onClick = { clearMode = !clearMode }) {
                Text(if (clearMode) "إظهار" else "إخفاء", color = Color.White, fontSize = 11.sp)
            }
        }
        if (!clearMode) {
            IconButton(onClick = onMore, modifier = Modifier.align(Alignment.TopEnd).padding(top = 54.dp, end = 8.dp)) {
                Icon(Icons.Default.MoreVert, null, tint = Color.White)
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth(.78f).padding(start = 16.dp, bottom = 22.dp)
            ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(video.creator, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (video.handle != "@my_account") {
                    Spacer(Modifier.width(10.dp))
                    Text(if (isFollowed) "تتابعه" else "+ متابعة", color = Color.White,
                        modifier = Modifier.clickable { onFollow() }.background(Color(0x55FFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 11.sp)
                }
            }
            Text(video.handle, color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Text(video.caption, color = Color.White, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            if (video.mediaType != "image") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.VolumeUp, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(video.music, color = Color.White, fontSize = 12.sp)
                }
            }
        }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(48.dp).background(
                        Brush.sweepGradient(listOf(Color(0xFF36E8E3), Color(0xFFFE2C55), Color(0xFF36E8E3))),
                        CircleShape
                    ).padding(2.dp).background(Color(0xFF151515), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(video.creator.take(1).uppercase().ifBlank { "A" }, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
                }
                if (video.handle != "@my_account") {
                    Box(
                        Modifier.padding(top = 3.dp).background(Color(0xFFFE2C55), CircleShape)
                            .clickable { onFollow() }.padding(horizontal = 9.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black) }
                }
                Spacer(Modifier.height(12.dp))
                ActionStat(Icons.Default.Favorite, if (isLiked) "أعجبك" else video.likes, isLiked, onLike)
                Spacer(Modifier.height(18.dp))
                ActionStat(Icons.Default.ChatBubble, video.comments, false, onComment)
                Spacer(Modifier.height(18.dp))
                ActionStat(Icons.Default.Bookmark, if (isSaved) "محفوظ" else "حفظ", isSaved, onSave)
                Spacer(Modifier.height(18.dp))
                ActionStat(Icons.Default.Share, video.shares, false, onShare)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.size(48.dp).background(Color(0xFF17171D), CircleShape).border(1.dp, Color(0xFF4A4A55), CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(30.dp).background(Brush.sweepGradient(listOf(Color(0xFF36E8E3), Color(0xFFFE2C55), Color(0xFF22232A), Color(0xFF36E8E3))), CircleShape), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(12.dp).background(Color(0xFF17171D), CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionStat(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onClick() }) {
        Icon(icon, contentDescription = null, tint = if (active) Color(0xFFFF426F) else Color.White, modifier = Modifier.size(29.dp))
        Text(value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AmizokScreenHeader(
    title: String,
    subtitle: String,
    eyebrow: String,
    showStatus: Boolean = false
) {
    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = 16.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF142A38), Color(0xFF101923), Color(0xFF171923))
                ),
                RoundedCornerShape(22.dp)
            )
            .border(1.dp, Color(0xFF294553), RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AmizokBrandMark(Modifier.size(46.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(eyebrow, color = Color(0xFF65E6B8), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black)
            Text(subtitle, color = Color(0xFF9CB2C1), fontSize = 10.sp, maxLines = 1)
        }
        if (showStatus) {
            Row(
                Modifier.background(Color(0xFF123B35), RoundedCornerShape(20.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(6.dp).background(Color(0xFF65E6B8), CircleShape))
                Text("نشط", color = Color(0xFFB8F7DF), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DiscoverPage(videos: List<VideoItem>, api: AmizokApiClient, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var remoteVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var remoteUsers by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    val followStates = remember { mutableStateMapOf<String, String>() }
    val discoverScope = rememberCoroutineScope()
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchLoading by remember { mutableStateOf(false) }
    var profileDetails by remember { mutableStateOf<JSONObject?>(null) }
    var profileSubscriptionPlan by remember { mutableStateOf<JSONObject?>(null) }
    var stories by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selectedStory by remember { mutableStateOf<JSONObject?>(null) }
    var storyViewerRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var showStoryViewers by remember { mutableStateOf(false) }
    var loadingStoryViewers by remember { mutableStateOf(false) }
    var showStoryDeleteConfirm by remember { mutableStateOf(false) }
    var deletingStoryId by remember { mutableStateOf<String?>(null) }
    var reportingStoryId by remember { mutableStateOf<String?>(null) }
    var reportedStoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var storyReportFeedback by remember { mutableStateOf<String?>(null) }
    var uploadingStory by remember { mutableStateOf(false) }
    var currentUserId by remember { mutableStateOf("") }
    val storyPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !uploadingStory) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            discoverScope.launch {
                uploadingStory = true
                searchError = null
                try {
                    api.uploadStory(uri)
                    val rows = api.stories()
                    stories = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                    searchError = "تم نشر القصة وتحديث القائمة."
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    searchError = error.message ?: "تعذر نشر القصة."
                } finally {
                    uploadingStory = false
                }
            }
        }
    }
    LaunchedEffect(api.isConfigured,api.isSignedIn) {
        if (api.isConfigured && api.isSignedIn) {
            try {
                currentUserId = api.currentUser().optJSONObject("user")?.optString("id").orEmpty()
                val rows = api.stories()
                stories = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                searchError = error.message ?: "تعذر تحميل القصص."
            }
        }
    }
    val filtered = videos.filter { it.caption.contains(query, true) || it.creator.contains(query, true) || it.handle.contains(query, true) }
    LaunchedEffect(query, api.isConfigured) {
        if (api.isConfigured) {
            val searchTerm = query.trim()
            searchError = null
            searchLoading = searchTerm.length >= 2
            if (searchLoading) {
                remoteVideos = emptyList()
                remoteUsers = emptyList()
            }
            try {
                if (searchTerm.length >= 2) {
                    delay(350)
                    val result = api.search(searchTerm)
                    val videoRows = result.optJSONArray("videos") ?: JSONArray()
                    remoteVideos = (0 until videoRows.length()).mapNotNull { videoRows.optJSONObject(it) }.map { row ->
                        VideoItem(
                            id=row.optString("id"), creator=row.optString("display_name"), handle="@"+row.optString("handle"),
                            caption=row.optString("caption"), music="الصوت الأصلي", likes=row.optLong("like_count").toString(), comments=row.optLong("comment_count").toString(), shares=row.optLong("share_count").toString(),
                            backgroundStart=0xFF102B45, backgroundEnd=0xFF092C35,
                            videoUri=api.mediaUrl(row.optString("media_url")),
                            mediaType=row.optString("media_type", "video")
                        )
                    }
                    val userRows = result.optJSONArray("users") ?: JSONArray()
                    remoteUsers = (0 until userRows.length()).mapNotNull { userRows.optJSONObject(it) }
                } else {
                    searchLoading = false
                    remoteVideos = api.trending()
                    remoteUsers = emptyList()
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                searchError = error.message ?: "تعذر البحث."
            } finally {
                searchLoading = false
            }
        } else {
            searchLoading = false
        }
    }
    val displayVideos = if (api.isConfigured) remoteVideos else filtered
    val trendingTags = remember(remoteVideos) {
        remoteVideos.flatMap { Regex("#[\\p{L}\\p{N}_]+").findAll(it.caption).map { match -> match.value } }
            .groupingBy { it.lowercase() }.eachCount().entries
            .sortedByDescending { it.value }.take(12).map { it.key }
    }
    Column(modifier.fillMaxSize().background(Color(0xFF08090D)).padding(horizontal = 16.dp, vertical = 14.dp)) {
        AmizokScreenHeader(
            title = "استكشاف",
            subtitle = "اكتشف الفيديوهات والحسابات والمواضيع الرائجة",
            eyebrow = "DISCOVER"
        )

        if (trendingTags.isNotEmpty() && query.isBlank()) {
            Text(
                "مواضيع رائجة",
                color = Color(0xFFB8C9D4),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                trendingTags.forEach { tag ->
                    FilterChip(
                        selected = false,
                        onClick = { query = tag },
                        label = { Text(tag, maxLines = 1) },
                        leadingIcon = {
                            Text("#", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            labelColor = Color(0xFFD8E5EC),
                            iconColor = Color(0xFF36E8E3)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = false,
                            borderColor = Color(0xFF294553)
                        )
                    )
                }
            }
        }

        if (api.isConfigured && api.isSignedIn) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = { if (!uploadingStory) storyPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    color = Color(0xFF14212C), shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF294553))
                ) {
                    Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (uploadingStory) "…" else "+", color = Color(0xFF36E8E3), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(if (uploadingStory) "جارٍ نشر القصة..." else "أضف قصة", color = Color.White, fontSize = 11.sp)
                    }
                }
                stories.forEach { story ->
                    Surface(
                        onClick = {
                            selectedStory = story
                            val storyId = story.optString("id")
                            val isOwnStory = story.optString("user_id") == currentUserId
                            if (!isOwnStory && story.optInt("viewed") != 1) {
                                stories = stories.map { item ->
                                    if (item.optString("id") == storyId) {
                                        JSONObject(item.toString()).put("viewed", 1)
                                    } else item
                                }
                                discoverScope.launch {
                                    try {
                                        val result = api.recordStoryView(storyId)
                                        val count = result.optInt("views", -1)
                                        if (count >= 0) {
                                            stories = stories.map { item ->
                                                if (item.optString("id") == storyId) {
                                                    JSONObject(item.toString()).put("view_count", count)
                                                } else item
                                            }
                                        }
                                    } catch (error: Exception) {
                                        stories = stories.map { item ->
                                            if (item.optString("id") == storyId) {
                                                JSONObject(item.toString()).put("viewed", 0)
                                            } else item
                                        }
                                        searchError = error.message ?: "تعذر تسجيل مشاهدة القصة."
                                    }
                                }
                            }
                        },
                        color = Color(0xFF14212C), shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF294553))
                    ) {
                        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(story.optString("display_name").take(12), color = Color.White, fontSize = 11.sp)
                            Text(if (story.optInt("viewed") == 1) "تمت المشاهدة" else "قصة جديدة", color = Color(0xFF36E8E3), fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("ابحث عن منشئين أو فيديوهات أو أصوات...") },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Color(0xFF36E8E3)) },
            trailingIcon = {
                if (query.isNotBlank()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Default.Close, contentDescription = "مسح البحث", tint = Color.LightGray)
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(20.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF36E8E3),
                unfocusedBorderColor = Color(0xFF294553),
                focusedContainerColor = Color(0xFF101923),
                unfocusedContainerColor = Color(0xFF101923),
                cursorColor = Color(0xFF36E8E3),
                focusedLeadingIconColor = Color(0xFF36E8E3),
                unfocusedLeadingIconColor = Color(0xFF36E8E3)
            )
        )
        if (displayVideos.isNotEmpty()) {
            val featuredVideo = displayVideos.first()
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth().height(190.dp)
                    .clickable { query = featuredVideo.handle.removePrefix("@") },
                color = Color(0xFF14212C),
                shape = RoundedCornerShape(20.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF294553))
            ) {
                Box(Modifier.fillMaxSize()) {
                    VideoThumbnail(
                        video = featuredVideo,
                        api = api,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                    )
                    Box(Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(listOf(Color(0xE8000000), Color(0x88000000), Color.Transparent))
                    ))
                    Column(
                        Modifier.align(Alignment.CenterStart).fillMaxWidth(0.78f).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("فيديو مميز من المجتمع", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text("اكتشف محتوى جديداً", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
                        Text("▶  ${featuredVideo.likes}", color = Color(0xFFD4D4D8), fontSize = 12.sp)
                        Surface(
                            onClick = { query = featuredVideo.handle.removePrefix("@") },
                            color = Color(0xFF171522),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF25DDE8))
                        ) {
                            Text("استكشف الآن", color = Color.White,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                repeat(6) { index ->
                    Box(Modifier.padding(horizontal = 3.dp).size(if (index == 0) 18.dp else 6.dp, 6.dp)
                        .clip(RoundedCornerShape(8.dp)).background(if (index == 0) Color(0xFF36E8E3) else Color(0xFF455563)))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (query.isBlank() && displayVideos.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("🔥 #العراق_سياحة", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("منشورات يشاركها المجتمع", color = Color(0xFF92939C), fontSize = 11.sp)
                }
                TextButton(onClick = { query = "العراق سياحة" }) { Text("عرض الكل  ›", color = Color(0xFFB7B7C0)) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                displayVideos.take(8).forEach { video ->
                    Column(Modifier.width(116.dp).clickable { query = video.handle.removePrefix("@") }) {
                        VideoThumbnail(video = video, api = api,
                            modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)))
                        Text("▶  ${video.likes}", color = Color.White, fontSize = 10.sp,
                            modifier = Modifier.padding(start = 7.dp, top = 4.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("♫ أصوات مستخدمة", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { query = "الصوت" }) { Text("عرض الكل  ›", color = Color(0xFFB7B7C0)) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                displayVideos.map { it.music }.filter { it.isNotBlank() }.distinct().take(8).forEachIndexed { index, sound ->
                    Surface(color = Color(0xFF17232E), shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF34353E)),
                        onClick = { query = sound }) {
                        Row(Modifier.width(142.dp).padding(9.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("♫", color = Color(0xFFB8B8C4), fontSize = 20.sp)
                            Text("${index + 1}. ${sound.take(22)}", color = Color.White, fontSize = 11.sp, maxLines = 2)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("⭐ #صناع_المحتوى", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { query = "صناع المحتوى" }) { Text("عرض الكل  ›", color = Color(0xFFB7B7C0)) }
            }
            Text("منشئو محتوى من المجتمع", color = Color(0xFF92939C), fontSize = 11.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                displayVideos.drop(1).take(8).forEach { video ->
                    Column(Modifier.width(116.dp).clickable { query = video.handle.removePrefix("@") }) {
                        VideoThumbnail(video = video, api = api,
                            modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)))
                        Text("▶  ${video.likes}", color = Color.White, fontSize = 10.sp,
                            modifier = Modifier.padding(start = 7.dp, top = 4.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (query.trim().length >= 2) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("نتائج البحث", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (searchLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        color = Color(0xFF36E8E3),
                        strokeWidth = 2.dp
                    )
                    Text("جارٍ البحث...", color = Color(0xFF9CB2C1), fontSize = 10.sp)
                }
            }
            searchError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
            if (!searchLoading && searchError == null && remoteUsers.isEmpty() && displayVideos.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    color = Color(0xFF111F2A),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF294553))
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF36E8E3), modifier = Modifier.size(28.dp))
                        Text("ما لقينا نتائج مطابقة", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("جرّب كلمة ثانية أو اسم حساب مختلف.", color = Color(0xFF9CB2C1), fontSize = 11.sp)
                    }
                }
            }
            LazyColumn {
                if (api.isConfigured && remoteUsers.isNotEmpty()) {
                    item { Text("الحسابات", color = Color.White, fontWeight = FontWeight.Bold) }
                    items(remoteUsers, key = { it.optString("id") }) { user ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                discoverScope.launch {
                                    apiRequestResult {
                                        val details = api.userProfile(user.optString("handle"))
                                        val plans = api.subscriptionPlans(user.optString("handle"))
                                        profileDetails = details
                                        profileSubscriptionPlan = plans.optJSONObject(0)
                                    }.onFailure { searchError = it.message ?: "تعذر تحميل الملف الشخصي." }
                                }
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("@"+user.optString("handle"), color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                                Text(user.optString("display_name"), color = Color.White)
                                if (user.optInt("is_private") == 1) {
                                    Text("حساب خاص", color = Color(0xFF9CB2C1), fontSize = 10.sp)
                                }
                            }
                            if (api.isSignedIn) {
                                val state = followStates[user.optString("handle")] ?: ""
                                TextButton(
                                    enabled = state != "busy" && state != "accepted" && state != "pending",
                                    onClick = {
                                        val handle = user.optString("handle")
                                        followStates[handle] = "busy"
                                        discoverScope.launch {
                                            apiRequestResult { api.follow(handle, true) }
                                                .onSuccess { result -> followStates[handle] = result.optString("status", "accepted") }
                                                .onFailure { followStates[handle] = ""; searchError = it.message ?: "تعذرت المتابعة." }
                                        }
                                    }
                                ) {
                                    Text(when (state) {
                                        "busy" -> "..."
                                        "accepted" -> "تتابعه"
                                        "pending" -> "بانتظار الموافقة"
                                        else -> "متابعة"
                                    })
                                }
                            }
                        }
                        HorizontalDivider(color = Color.DarkGray)
                    }
                }
                items(displayVideos.chunked(3), key = { row -> row.firstOrNull()?.id ?: "empty" }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { video ->
                            Column(
                                Modifier.weight(1f).padding(vertical = 7.dp)
                                    .background(Color(0xFF111F2A), RoundedCornerShape(16.dp))
                                    .border(1.dp, Color(0x332D9DCE), RoundedCornerShape(16.dp))
                                    .padding(12.dp)
                            ) {
                                VideoThumbnail(video = video, api = api,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(0.70f).clip(RoundedCornerShape(9.dp)))
                                Spacer(Modifier.height(8.dp))
                                Text(video.creator, color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                Text(video.caption, color = Color.White, fontSize = 11.sp, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                                Text(video.handle, color = Color(0xFF9CB2C1), fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("🏆 تحديات المجتمع", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("عرض الكل  ›", color = Color(0xFFB7B7C0), fontSize = 12.sp)
            }
        }
    }
    selectedStory?.let { story ->
        val storyId = story.optString("id")
        val storyPlayer = remember(storyId) {
            val httpFactory = DefaultHttpDataSource.Factory()
            api.bearerToken()?.let { httpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Bearer $it")) }
            val sourceFactory = DefaultDataSource.Factory(context,httpFactory)
            ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(sourceFactory)).build().apply {
                setMediaItem(MediaItem.fromUri(api.mediaUrl("/stories/$storyId/media")))
                playWhenReady = true
                prepare()
            }
        }
        DisposableEffect(storyPlayer) { onDispose { storyPlayer.release() } }
        val storyBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, storyId) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val connection = URL(api.mediaUrl("/stories/$storyId/media")).openConnection() as HttpURLConnection
                    try {
                        api.bearerToken()?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                        connection.connectTimeout = 15000
                        connection.readTimeout = 30000
                        connection.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                    } finally { connection.disconnect() }
                }.getOrNull()
            }
        }
        AlertDialog(
            onDismissRequest = { selectedStory = null },
            title = { Text(story.optString("display_name")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (story.optString("media_type") == "image" && storyBitmap != null) {
                        Image(storyBitmap!!, contentDescription = "قصة", modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp), contentScale = ContentScale.Fit)
                    } else if (story.optString("media_type") == "video") {
                        AndroidView(
                            factory = { ctx -> PlayerView(ctx).apply { player = storyPlayer; useController = true } },
                            modifier = Modifier.fillMaxWidth().height(420.dp)
                        )
                    } else {
                        Text("تعذر تحميل صورة القصة.")
                    }
                    Text(story.optString("caption"), color = Color.LightGray)
                    Text("المشاهدات: " + story.optLong("view_count"), color = Color.LightGray, fontSize = 12.sp)
                    storyReportFeedback?.let { Text(it, color = Color(0xFF36E8E3), fontSize = 11.sp) }
                }
            },
            confirmButton = {
                Row {
                    if (story.optString("user_id") == currentUserId) {
                        TextButton(onClick = { showStoryDeleteConfirm = true }) {
                            Text("حذف القصة", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (story.optString("user_id") == currentUserId) {
                        TextButton(
                            enabled = !loadingStoryViewers,
                            onClick = {
                                if (!loadingStoryViewers) discoverScope.launch {
                                    loadingStoryViewers = true
                                    try {
                                        val rows = api.storyViews(storyId)
                                        storyViewerRows = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                        showStoryViewers = true
                                    } catch (error: kotlinx.coroutines.CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        searchError = error.message ?: "تعذر تحميل المشاهدات."
                                    } finally {
                                        loadingStoryViewers = false
                                    }
                                }
                            }
                        ) { Text(if (loadingStoryViewers) "جارٍ تحميل المشاهدين..." else "مشاهدو القصة") }
                    }
                    if (story.optString("user_id") != currentUserId) {
                        TextButton(
                            enabled = reportingStoryId != storyId && storyId !in reportedStoryIds,
                            onClick = {
                                if (reportingStoryId == null && storyId !in reportedStoryIds) {
                                    reportingStoryId = storyId
                                    storyReportFeedback = null
                                    discoverScope.launch {
                                        try {
                                            api.report("story", storyId, "inappropriate_story")
                                            reportedStoryIds = reportedStoryIds + storyId
                                            storyReportFeedback = "تم إرسال بلاغ القصة للمراجعة."
                                        } catch (error: kotlinx.coroutines.CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            storyReportFeedback = error.message ?: "تعذر إرسال البلاغ."
                                        } finally {
                                            reportingStoryId = null
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(
                                when {
                                    storyId in reportedStoryIds -> "تم الإبلاغ"
                                    reportingStoryId == storyId -> "جارٍ الإرسال..."
                                    else -> "إبلاغ"
                                },
                                color = Color.LightGray
                            )
                        }
                    }
                    TextButton(onClick = { selectedStory = null }) { Text("إغلاق") }
                }
            }
        )
    }
    if (showStoryDeleteConfirm && selectedStory != null) {
        val pendingStoryId = selectedStory?.optString("id").orEmpty()
        AlertDialog(
            onDismissRequest = { if (deletingStoryId == null) showStoryDeleteConfirm = false },
            title = { Text("تأكيد حذف القصة") },
            text = { Text("متأكد تريد تحذف هاي القصة؟ ما تگدر تسترجعها بعد الحذف.") },
            confirmButton = {
                TextButton(
                    enabled = deletingStoryId == null,
                    onClick = {
                        if (pendingStoryId.isNotBlank() && deletingStoryId == null) {
                            deletingStoryId = pendingStoryId
                            discoverScope.launch {
                                try {
                                    api.deleteStory(pendingStoryId)
                                    stories = stories.filterNot { it.optString("id") == pendingStoryId }
                                    selectedStory = null
                                    showStoryDeleteConfirm = false
                                } catch (error: kotlinx.coroutines.CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    searchError = error.message ?: "تعذر حذف القصة."
                                } finally {
                                    deletingStoryId = null
                                }
                            }
                        }
                    }
                ) { Text(if (deletingStoryId == pendingStoryId) "جارٍ الحذف..." else "حذف نهائياً", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    enabled = deletingStoryId == null,
                    onClick = { showStoryDeleteConfirm = false }
                ) { Text("إلغاء") }
            }
        )
    }
    if (showStoryViewers) {
        AlertDialog(
            onDismissRequest = { showStoryViewers = false },
            title = { Text("مشاهدو القصة") },
            text = {
                if (storyViewerRows.isEmpty()) Text("ماكو مشاهدات بعد.")
                else Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    storyViewerRows.forEach { viewer ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(
                                viewer.optString("display_name").ifBlank { "@"+viewer.optString("handle") },
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "@"+viewer.optString("handle") + " • " + viewer.optString("viewed_at"),
                                color = Color(0xFF9CB2C1),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStoryViewers = false }) { Text("إغلاق") } }
        )
    }
    profileDetails?.let { details ->
        val profileUser = details.optJSONObject("user")
        val counts = details.optJSONObject("counts")
        AlertDialog(
            onDismissRequest = { profileDetails = null },
            title = { Text("الملف الشخصي") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(profileUser?.optString("display_name").orEmpty(), fontWeight = FontWeight.Bold)
                    Text("@"+profileUser?.optString("handle").orEmpty(), color = Color(0xFF36E8E3))
                    Text(profileUser?.optString("bio").orEmpty())
                    profileSubscriptionPlan?.let { plan ->
                        Divider()
                        Text("اشتراك المنشئ: " + plan.optString("title"), color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                        Text(plan.optString("description"), color = Color.LightGray)
                        Text("السعر: " + (plan.optInt("monthly_price_minor") / 100.0) + " USD شهرياً", color = Color.White)
                        val planPerks = plan.optJSONArray("perks") ?: JSONArray()
                        (0 until planPerks.length()).forEach { perkIndex ->
                            Text("• " + planPerks.optString(perkIndex), color = Color.LightGray, fontSize = 12.sp)
                        }
                        Text("الاشتراك والدفع غير متاحين حالياً إلى أن يتم ربط مزود دفع موثوق.", color = Color.LightGray, fontSize = 11.sp)
                    }
                    if (counts != null) {
                        Text("الفيديوهات: "+counts.optLong("videos")+" • المتابعون: "+counts.optLong("followers")+" • يتابع: "+counts.optLong("following"))
                    }
                    if (details.optBoolean("restricted")) {
                        Text("هذا الحساب خاص. تابع الحساب حتى تتمكن من مشاهدة فيديوهاته بعد الموافقة.")
                    } else {
                        val profileVideos = details.optJSONArray("videos")
                        Text("الفيديوهات المنشورة: "+(profileVideos?.length() ?: 0))
                        if (profileVideos != null) {
                            for (index in 0 until minOf(profileVideos.length(), 5)) {
                                Text("• "+profileVideos.optJSONObject(index)?.optString("caption").orEmpty(), color = Color.LightGray)
                            }
                        }
                    }
                    val targetHandle = profileUser?.optString("handle").orEmpty()
                    val targetId = profileUser?.optString("id").orEmpty()
                    if (targetHandle.isNotBlank() && targetId.isNotBlank() && targetId != currentUserId) {
                        Divider()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                discoverScope.launch {
                                    try {
                                        api.report("user", targetId, "inappropriate_profile")
                                        searchError = "تم إرسال بلاغ الحساب للمراجعة."
                                        profileDetails = null
                                    } catch (error: kotlinx.coroutines.CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        searchError = error.message ?: "تعذر إرسال البلاغ."
                                    }
                                }
                            }) { Text("الإبلاغ عن الحساب", color = Color(0xFFFFC66D)) }
                            TextButton(onClick = {
                                discoverScope.launch {
                                    try {
                                        api.block(targetHandle, true)
                                        remoteVideos = api.trending()
                                        remoteUsers = remoteUsers.filterNot { it.optString("id") == targetId }
                                        searchError = "تم حظر الحساب وإزالة متابعته."
                                        profileDetails = null
                                    } catch (error: kotlinx.coroutines.CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        searchError = error.message ?: "تعذر حظر الحساب."
                                    }
                                }
                            }) { Text("حظر الحساب", color = Color(0xFFFF7188)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { profileDetails = null }) { Text("إغلاق") }
            }
        )
    }

}

@Composable
private fun InboxPage(
    api: AmizokApiClient,
    onNeedAuth: () -> Unit,
    modifier: Modifier = Modifier
) {
    var notifications by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var hasMoreNotifications by remember { mutableStateOf(false) }
    var notificationCursor by remember { mutableStateOf<JSONObject?>(null) }
    var loadingMoreNotifications by remember { mutableStateOf(false) }
    var conversations by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var handle by remember { mutableStateOf("") }
    var activeConversation by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var inboxSearch by remember { mutableStateOf("") }
    var unreadOnly by remember { mutableStateOf(false) }
    var notificationTypeFilter by remember { mutableStateOf("all") }
    var pendingDeleteConversation by remember { mutableStateOf<JSONObject?>(null) }
    var deletingConversation by remember { mutableStateOf(false) }
    var showClearNotifications by remember { mutableStateOf(false) }
    var clearingNotifications by remember { mutableStateOf(false) }
    var startingConversation by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun <T> inboxRequest(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    suspend fun refreshInbox() {
        if (isRefreshing) return
        isRefreshing = true
        try {
            val notificationPage = api.notificationsPage()
            val notificationRows = notificationPage.optJSONArray("notifications") ?: JSONArray()
            notifications = (0 until notificationRows.length()).mapNotNull { notificationRows.optJSONObject(it) }
            hasMoreNotifications = notificationPage.optBoolean("hasMore")
            notificationCursor = notificationPage.optJSONObject("nextCursor")
            val conversationRows = api.conversations()
            conversations = (0 until conversationRows.length()).mapNotNull { conversationRows.optJSONObject(it) }
            error = null
        } finally {
            isRefreshing = false
        }
    }

    LaunchedEffect(api.isConfigured, api.isSignedIn) {
        if (api.isConfigured && api.isSignedIn) {
            try {
                refreshInbox()
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                error = failure.message ?: "تعذر تحميل الوارد."
            }
        }
    }

    Column(modifier.fillMaxSize().background(Color(0xFF08090D)).padding(18.dp)) {
        AmizokScreenHeader(
            title = "AMIZOK",
            subtitle = "مركز التواصل والإشعارات",
            eyebrow = "YOUR COMMUNITY",
            showStatus = true
        )

        val unreadCount = notifications.count { it.optInt("is_read") != 1 }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("الوارد", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                if (api.isSignedIn && unreadCount > 0) {
                    Text("$unreadCount إشعار غير مقروء", color = Color(0xFF36E8E3), fontSize = 12.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = api.isSignedIn && !isRefreshing, onClick = {
                    scope.launch {
                        try {
                            refreshInbox()
                        } catch (failure: kotlinx.coroutines.CancellationException) {
                            throw failure
                        } catch (failure: Exception) {
                            error = failure.message ?: "تعذر تحديث الوارد."
                        }
                    }
                }) {
                    Text(if (isRefreshing) "جارٍ التحديث..." else "تحديث", color = Color.LightGray)
                }
                if (api.isSignedIn && unreadCount > 0) {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                api.markNotificationsRead()
                                refreshInbox()
                            } catch (failure: kotlinx.coroutines.CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                error = failure.message ?: "تعذر تحديد الإشعارات كمقروءة."
                            }
                        }
                    }) {
                        Text("قراءة الكل", color = Color(0xFF36E8E3))
                    }
                }
                if (api.isSignedIn && notifications.isNotEmpty()) {
                    TextButton(onClick = { showClearNotifications = true }) {
                        Text("مسح الكل", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (!api.isConfigured) {
            Text("الرسائل والإشعارات ستعمل بعد نشر خادم AMIZOK.", color = Color.LightGray)
        } else if (!api.isSignedIn) {
            Spacer(Modifier.height(12.dp))
            Text("سجّل الدخول حتى تشوف إشعاراتك ومحادثاتك.", color = Color.LightGray)
            Button(onClick = onNeedAuth) { Text("تسجيل الدخول") }
        } else {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = inboxSearch,
                onValueChange = { inboxSearch = it },
                modifier = Modifier.fillMaxWidth()
                    .background(Color(0xFF101923), RoundedCornerShape(17.dp)),
                singleLine = true,
                shape = RoundedCornerShape(17.dp),
                placeholder = { Text("ابحث بالإشعارات والمحادثات...", color = Color(0xFF8194A2)) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Color(0xFF36E8E3)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFF36E8E3),
                    unfocusedBorderColor = Color(0xFF29404E),
                    cursorColor = Color(0xFF36E8E3)
                )
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("تصفية الإشعارات", color = Color.LightGray, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val filterLabel = when (notificationTypeFilter) {
                        "social" -> "تفاعل"
                        "follow" -> "متابعة"
                        "communication" -> "رسائل وهدايا"
                        else -> "كل الأنواع"
                    }
                    FilterChip(
                        selected = notificationTypeFilter != "all",
                        onClick = {
                            notificationTypeFilter = when (notificationTypeFilter) {
                                "all" -> "social"
                                "social" -> "follow"
                                "follow" -> "communication"
                                else -> "all"
                            }
                        },
                        label = { Text(filterLabel, fontSize = 10.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF16424A),
                            selectedLabelColor = Color(0xFF8EFFFF),
                            labelColor = Color(0xFFB5C5D1)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = notificationTypeFilter != "all",
                            borderColor = Color(0xFF354A59),
                            selectedBorderColor = Color(0xFF36E8E3)
                        )
                    )
                    FilterChip(
                        selected = unreadOnly,
                        onClick = { unreadOnly = !unreadOnly },
                        label = { Text(if (unreadOnly) "غير المقروء" else "الكل", fontSize = 10.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF16424A),
                            selectedLabelColor = Color(0xFF8EFFFF),
                            labelColor = Color(0xFFB5C5D1)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = unreadOnly,
                            borderColor = Color(0xFF354A59),
                            selectedBorderColor = Color(0xFF36E8E3)
                        )
                    )
                }
            }
            val query = inboxSearch.trim().removePrefix("@").lowercase()
            val visibleNotifications = notifications.filter { item ->
                (!unreadOnly || item.optInt("is_read") != 1) &&
                    (when (notificationTypeFilter) {
                        "social" -> item.optString("kind") in setOf("like", "comment", "comment_reply", "share", "repost")
                        "follow" -> item.optString("kind") in setOf("follow", "follow_request", "follow_accepted")
                        "communication" -> item.optString("kind") in setOf("message", "gift")
                        else -> true
                    }) &&
                    (query.isBlank() ||
                        item.optString("handle").lowercase().contains(query) ||
                        item.optString("display_name").lowercase().contains(query) ||
                        item.optString("kind").lowercase().contains(query))
            }
            val visibleConversations = conversations.filter { item ->
                query.isBlank() ||
                    item.optString("other_handle").lowercase().contains(query) ||
                    item.optString("other_display_name").lowercase().contains(query) ||
                    item.optString("last_message").lowercase().contains(query)
            }
            Text("بدء محادثة", color = Color.White, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = handle, onValueChange = { handle = it },
                    modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("اسم المستخدم") }
                )
                IconButton(enabled = handle.isNotBlank() && !startingConversation, onClick = {
                    if (handle.isNotBlank() && !startingConversation) scope.launch {
                        startingConversation = true
                        inboxRequest {
                            val result = api.startConversation(handle.trim().removePrefix("@"))
                            activeConversation = JSONObject()
                                .put("id",result.optString("conversationId"))
                                .put("other_handle",result.optString("otherHandle"))
                            handle = ""
                            refreshInbox()
                        }.onFailure { error = it.message ?: "تعذر بدء المحادثة." }
                        startingConversation = false
                    }
                }) {
                    if (startingConversation) CircularProgressIndicator(
                        modifier = Modifier.size(20.dp), color = Color(0xFF36E8E3), strokeWidth = 2.dp
                    ) else Icon(Icons.Default.Send,null,tint=Color(0xFF36E8E3))
                }
            }
            error?.let { Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp) }
            LazyColumn(Modifier.weight(1f).padding(top=12.dp)) {
                item { Text("الإشعارات",color=Color.White,fontWeight=FontWeight.Bold,fontSize=18.sp) }
                if (visibleNotifications.isEmpty()) {
                    item {
                        InboxEmptyState(
                            title = if (query.isBlank()) "ما عندك إشعارات حالياً" else "ما لقينا إشعارات مطابقة",
                            subtitle = "راح تظهر هنا التفاعلات والمتابعات والهدايا الجديدة."
                        )
                    }
                }
                items(visibleNotifications,key={it.optString("id")}) { item ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (item.optInt("is_read") == 1) Color(0xFF111923) else Color(0xFF142832))
                            .border(1.dp, if (item.optInt("is_read") == 1) Color(0xFF263744) else Color(0xFF28616A), RoundedCornerShape(14.dp))
                            .clickable {
                                scope.launch {
                                    inboxRequest {
                                        api.markNotificationsRead(item.optString("id"))
                                        refreshInbox()
                                    }.onFailure { error = it.message ?: "تعذر تحديث حالة الإشعار." }
                                }
                            }.padding(12.dp)
                    ) {
                        val actor = item.optString("handle").takeIf { it.isNotBlank() }?.let { "@$it" } ?: "AMIZOK"
                        val kind = when(item.optString("kind")) {
                            "like" -> "أعجب بالفيديو"
                            "comment" -> "علّق على الفيديو"
                            "follow" -> "بدأ بمتابعتك"
                            "follow_request" -> "أرسل طلب متابعة"
                            "follow_accepted" -> "تم قبول طلب متابعتك"
                            "message" -> "أرسل لك رسالة"
                            "comment_reply" -> "رد على تعليقك"
                            "repost" -> "أعاد نشر فيديو لك"
                            "share" -> "شارك فيديوك"
                            "gift" -> "أرسل لك هدية"
                            else -> "لديك إشعار جديد"
                        }
                        Text("$actor $kind",color=if(item.optInt("is_read")==1) Color.LightGray else Color.White)
                        if (item.optString("kind") == "follow_request" && item.optString("handle").isNotBlank()) {
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Button(onClick={
                                    scope.launch {
                                        inboxRequest {
                                            api.respondFollowRequest(item.optString("handle"),true)
                                            refreshInbox()
                                        }.onFailure { error=it.message ?: "تعذر قبول الطلب." }
                                    }
                                }) { Text("قبول") }
                                TextButton(onClick={
                                    scope.launch {
                                        inboxRequest {
                                            api.respondFollowRequest(item.optString("handle"),false)
                                            refreshInbox()
                                        }.onFailure { error=it.message ?: "تعذر رفض الطلب." }
                                    }
                                }) { Text("رفض") }
                            }
                        }
                    }
                    HorizontalDivider(color=Color.DarkGray)
                }
                item {
                    if (hasMoreNotifications) {
                        TextButton(
                            enabled = !loadingMoreNotifications,
                            onClick = {
                                scope.launch {
                                    val cursor = notificationCursor
                                    val beforeCreatedAt = cursor?.optString("createdAt").orEmpty()
                                    val beforeId = cursor?.optString("id").orEmpty()
                                    if (beforeCreatedAt.isNotBlank() && beforeId.isNotBlank()) {
                                        loadingMoreNotifications = true
                                        inboxRequest {
                                            val page = api.notificationsPage(beforeCreatedAt, beforeId)
                                            val incoming = page.optJSONArray("notifications") ?: JSONArray()
                                            val merged = notifications.toMutableList()
                                            for (index in 0 until incoming.length()) {
                                                incoming.optJSONObject(index)?.let { merged.add(it) }
                                            }
                                            notifications = merged.distinctBy { it.optString("id") }
                                            hasMoreNotifications = page.optBoolean("hasMore")
                                            notificationCursor = page.optJSONObject("nextCursor")
                                        }.onFailure { error = it.message ?: "تعذر تحميل إشعارات أقدم." }
                                        loadingMoreNotifications = false
                                    }
                                }
                            }
                        ) {
                            Text(if (loadingMoreNotifications) "جارٍ تحميل الإشعارات..." else "تحميل إشعارات أقدم")
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(14.dp))
                    Text("الرسائل",color=Color.White,fontWeight=FontWeight.Bold,fontSize=18.sp)
                }
                if (visibleConversations.isEmpty()) {
                    item {
                        InboxEmptyState(
                            title = if (query.isBlank()) "ما عندك محادثات بعد" else "ما لقينا محادثات مطابقة",
                            subtitle = "اكتب اسم المستخدم أعلاه حتى تبدأ محادثة جديدة."
                        )
                    }
                }
                items(visibleConversations,key={it.optString("id")}) { item ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF111923))
                            .border(1.dp, Color(0xFF263744), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            Modifier.weight(1f).clickable { activeConversation = item }.padding(vertical = 7.dp)
                        ) {
                            Text("@"+item.optString("other_handle"),color=Color(0xFF36E8E3),fontWeight=FontWeight.Bold)
                            Text(item.optString("last_message","ابدأ المحادثة"),color=Color.LightGray,maxLines=1)
                        }
                        TextButton(onClick = { pendingDeleteConversation = item }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                        }
                    }
                    HorizontalDivider(color=Color.DarkGray)
                }
            }
        }
    }
    if (showClearNotifications) {
        AlertDialog(
            onDismissRequest = { if (!clearingNotifications) showClearNotifications = false },
            title = { Text("مسح كل الإشعارات؟") },
            text = { Text("سيتم حذف الإشعارات من صندوقك نهائياً. هذا الإجراء لا يحذف الرسائل أو المحتوى.") },
            confirmButton = {
                TextButton(
                    enabled = !clearingNotifications,
                    onClick = {
                        scope.launch {
                            clearingNotifications = true
                            inboxRequest { api.clearNotifications() }
                                .onSuccess {
                                    notifications = emptyList()
                                    showClearNotifications = false
                                }
                                .onFailure { error = it.message ?: "تعذر مسح الإشعارات." }
                            clearingNotifications = false
                        }
                    }
                ) { Text(if (clearingNotifications) "جارٍ المسح..." else "مسح الكل", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    enabled = !clearingNotifications,
                    onClick = { showClearNotifications = false }
                ) { Text("إلغاء") }
            }
        )
    }
    pendingDeleteConversation?.let { conversation ->
        AlertDialog(
            onDismissRequest = { if (!deletingConversation) pendingDeleteConversation = null },
            title = { Text("حذف المحادثة؟") },
            text = { Text("ستختفي المحادثة من صندوق الوارد عندك. لن تُحذف من صندوق الطرف الآخر.") },
            confirmButton = {
                TextButton(
                    enabled = !deletingConversation,
                    onClick = {
                        scope.launch {
                            deletingConversation = true
                            inboxRequest { api.deleteConversation(conversation.optString("id")) }
                                .onSuccess {
                                    conversations = conversations.filterNot { it.optString("id") == conversation.optString("id") }
                                    pendingDeleteConversation = null
                                }
                                .onFailure { error = it.message ?: "تعذر حذف المحادثة." }
                            deletingConversation = false
                        }
                    }
                ) {
                    Text(if (deletingConversation) "جارٍ الحذف..." else "حذف", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deletingConversation,
                    onClick = { pendingDeleteConversation = null }
                ) { Text("إلغاء") }
            }
        )
    }
    activeConversation?.let { conversation ->
        ConversationDialog(
            api = api,
            conversation = conversation,
            onDismiss = { activeConversation = null },
            onUpdated = { scope.launch { inboxRequest { refreshInbox() } } }
        )
    }
}

@Composable
private fun InboxEmptyState(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth()
            .padding(vertical = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF101923))
            .border(1.dp, Color(0xFF263744), RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(42.dp)
                .background(Color(0xFF173B43), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ChatBubble, contentDescription = null, tint = Color(0xFF36E8E3))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Color(0xFF9BAAB4), fontSize = 11.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun ConversationDialog(
    api: AmizokApiClient,
    conversation: JSONObject,
    onDismiss: () -> Unit,
    onUpdated: () -> Unit
) {
    val conversationId = conversation.optString("id")
    var messages by remember(conversationId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var refreshingMessages by remember { mutableStateOf(false) }
    var reportingMessageId by remember { mutableStateOf<String?>(null) }
    var reportFeedback by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refreshMessages() {
        if (refreshingMessages) return
        refreshingMessages = true
        try {
            val rows = api.messages(conversationId)
            messages = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.reversed()
        } finally {
            refreshingMessages = false
        }
    }
    LaunchedEffect(conversationId) {
        try {
            refreshMessages()
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (failure: Exception) {
            error = failure.message ?: "تعذر تحميل الرسائل."
        }
        while (true) {
            kotlinx.coroutines.delay(12_000)
            try {
                refreshMessages()
                error = null
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                error = failure.message ?: "تعذر استلام الرسائل الجديدة. تحقق من الاتصال."
            }
        }
    }

    Dialog(onDismissRequest=onDismiss) {
        Surface(shape=RoundedCornerShape(20.dp),color=Color(0xFF14212C),modifier=Modifier.fillMaxWidth().heightIn(max=600.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFF1B3948), Color(0xFF14212C))),
                            RoundedCornerShape(15.dp)
                        )
                        .border(1.dp, Color(0xFF315363), RoundedCornerShape(15.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Surface(color = Color(0xFF173B43), shape = CircleShape) {
                        Text(conversation.optString("other_handle","A").take(1).uppercase(),
                            color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(9.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("AMIZOK MESSAGES", color = Color(0xFF65E6B8), fontSize = 8.sp, letterSpacing = 1.3.sp)
                        Text("@"+conversation.optString("other_handle","محادثة"),
                            color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp)
                    }
                    Text(messages.size.toString(), color = Color(0xFF9DB1BF), fontSize = 10.sp)
                    IconButton(
                        enabled = !refreshingMessages,
                        onClick = {
                            if (!refreshingMessages) scope.launch {
                                error = null
                                try {
                                    refreshMessages()
                                } catch (failure: kotlinx.coroutines.CancellationException) {
                                    throw failure
                                } catch (failure: Exception) {
                                    error = failure.message ?: "تعذر تحديث الرسائل. تحقق من الاتصال وحاول مجدداً."
                                }
                            }
                        }
                    ) {
                        if (refreshingMessages) CircularProgressIndicator(
                            modifier = Modifier.size(17.dp), color = Color(0xFF36E8E3), strokeWidth = 2.dp
                        ) else Icon(Icons.Default.Refresh, "تحديث الرسائل", tint = Color(0xFF36E8E3))
                    }
                }
                LazyColumn(Modifier.weight(1f,fill=false).padding(vertical=12.dp)) {
                    items(messages,key={it.optString("id")}) { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(vertical=5.dp),
                            color = Color(0xFF101B25),
                            shape = RoundedCornerShape(15.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF293E4B))
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=8.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("@"+message.optString("handle"),color=Color(0xFF36E8E3),fontSize=11.sp,
                                        fontWeight=FontWeight.SemiBold)
                                    TextButton(
                                        enabled = reportingMessageId != message.optString("id"),
                                        onClick = {
                                            scope.launch {
                                                reportingMessageId = message.optString("id")
                                                reportFeedback = null
                                                runCatching {
                                                    api.report("message", message.optString("id"), "inappropriate_message")
                                                }.onSuccess {
                                                    reportFeedback = "تم إرسال البلاغ للمراجعة."
                                                }.onFailure {
                                                    reportFeedback = it.message ?: "تعذر إرسال البلاغ."
                                                }
                                                reportingMessageId = null
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (reportingMessageId == message.optString("id")) "جارٍ الإرسال..." else "إبلاغ",
                                            color = Color(0xFF91A4B1),
                                            fontSize = 9.sp
                                        )
                                    }
                                }
                                Text(message.optString("body"),color=Color.White,fontSize=13.sp,lineHeight=19.sp)
                            }
                        }
                    }
                }
                error?.let { Text(it,color=MaterialTheme.colorScheme.error,fontSize=11.sp) }
                reportFeedback?.let { Text(it, color = Color(0xFF36E8E3), fontSize = 10.sp) }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 4000) draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("اكتب رسالة...") },
                        singleLine = true,
                        supportingText = { Text("${draft.length}/4000", fontSize = 9.sp) }
                    )
                    IconButton(
                        enabled = draft.isNotBlank() && !sending,
                        onClick = {
                            val body = draft.trim()
                            if (body.isNotEmpty() && body.length <= 4000 && !sending) {
                                scope.launch {
                                    sending = true
                                    error = null
                                    try {
                                        // Persist the idempotency key so an app restart cannot duplicate a message
                                        // when the server accepted it but the response was lost.
                                        val clientMessageId = api.messageIdempotencyKey(conversationId,body)
                                        api.sendMessage(conversationId, body, clientMessageId)
                                        api.clearMessageIdempotencyKey(conversationId,body,clientMessageId)
                                        draft = ""
                                        onUpdated()
                                        try {
                                            refreshMessages()
                                        } catch (refreshFailure: kotlinx.coroutines.CancellationException) {
                                            throw refreshFailure
                                        } catch (refreshFailure: Exception) {
                                            error = "تم إرسال الرسالة، لكن تعذر تحديث المحادثة. اضغط تحديث لإظهار الرسائل الجديدة."
                                        }
                                    } catch (failure: kotlinx.coroutines.CancellationException) {
                                        throw failure
                                    } catch (failure: Exception) {
                                        error = failure.message ?: "تعذر إرسال الرسالة."
                                    } finally {
                                        sending = false
                                    }
                                }
                            }
                        }
                    ) {
                        if (sending) CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color(0xFF36E8E3),
                            strokeWidth = 2.dp
                        ) else Icon(Icons.Default.Send, null, tint = Color(0xFF36E8E3))
                    }
                }
                TextButton(onClick=onDismiss,modifier=Modifier.align(Alignment.End)){Text("إغلاق")}
            }
        }
    }
}

@Composable
private fun RowScope.ProfileTabItem(
    tabKey: String,
    glyph: String,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Column(
        Modifier.weight(1f).clickable(onClick = onSelect).padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(glyph, color = if (selected) Color(0xFF36E8E3) else Color(0xFF82919D), fontSize = 23.sp)
        Text(
            label,
            color = if (selected) Color.White else Color(0xFF82919D),
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
        Spacer(Modifier.height(9.dp))
        Box(
            Modifier.fillMaxWidth(0.58f).height(3.dp).clip(RoundedCornerShape(3.dp))
                .background(if (selected) Color(0xFF36E8E3) else Color.Transparent)
        )
    }
}

@Composable
private fun ProfilePage(
    myVideos: List<VideoItem>, likes: Int, following: Int, saved: Int,
    privateAccount: Boolean, privacyUpdating: Boolean, bio: String, account: JSONObject?, api: AmizokApiClient, apiConfigured: Boolean,
    dataSaverEnabled: Boolean, onDataSaverChange: (Boolean) -> Unit,
    onAuthClick: () -> Unit, onAddFriends: () -> Unit, onSignOut: () -> Unit,
    onPrivateChange: (Boolean) -> Unit, onProfileSave: (String, String) -> Unit, onSaved: () -> Unit
) {
    var analytics by remember { mutableStateOf<JSONObject?>(null) }
    var showVisitors by remember { mutableStateOf(false) }
    var visitorRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var visitorError by remember { mutableStateOf<String?>(null) }
    var refreshingCreatorStats by remember { mutableStateOf(false) }
    var creatorStatsError by remember { mutableStateOf<String?>(null) }
    var adminOverview by remember { mutableStateOf<JSONObject?>(null) }
    var adminError by remember { mutableStateOf<String?>(null) }
    var topVideos by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var creatorViewsTrend by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var showHistory by remember { mutableStateOf(false) }
    var historyVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var historyError by remember { mutableStateOf<String?>(null) }
    val removingHistoryIds = remember { mutableStateListOf<String>() }
    var clearingHistory by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    val profileScope = rememberCoroutineScope()
    suspend fun <T> profileRequest(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }
    var editProfile by remember { mutableStateOf(false) }
    var draftDisplayName by remember { mutableStateOf(account?.optString("display_name").orEmpty()) }
    var draftBio by remember { mutableStateOf(bio) }
    var walletData by remember { mutableStateOf<JSONObject?>(null) }
    var showWallet by remember { mutableStateOf(false) }
    var showAllWalletTransactions by remember { mutableStateOf(false) }
    var loadingMoreWalletTransactions by remember { mutableStateOf(false) }
    var giftRecipient by remember { mutableStateOf("") }
    var selectedGift by remember { mutableStateOf("rose") }
    var walletError by remember { mutableStateOf<String?>(null) }
    var sendingGift by remember { mutableStateOf(false) }
    var creatorPlan by remember { mutableStateOf<JSONObject?>(null) }
    var showPlanEditor by remember { mutableStateOf(false) }
    var planTitle by remember { mutableStateOf("داعم المنشئ") }
    var planDescription by remember { mutableStateOf("") }
    var planPrice by remember { mutableStateOf("499") }
    var planPerks by remember { mutableStateOf("") }
    var planMessage by remember { mutableStateOf<String?>(null) }
    var savingPlan by remember { mutableStateOf(false) }
    var profileTab by remember { mutableStateOf("videos") }
    var showCreatorTools by remember { mutableStateOf(false) }
    var profileSort by remember { mutableStateOf("latest") }
    var profileItems by remember { mutableStateOf<List<VideoItem>>(myVideos) }
    var profileItemsError by remember { mutableStateOf<String?>(null) }
    var profileMenu by remember { mutableStateOf(false) }
    var showActivityCenter by remember { mutableStateOf(false) }
    var showOfflineVideos by remember { mutableStateOf(false) }
    var showQrCode by remember { mutableStateOf(false) }
    var showProfileSettings by remember { mutableStateOf(false) }
    var showHelpCenter by remember { mutableStateOf(false) }
    var showLegalInfo by remember { mutableStateOf(false) }
    var showStorageManager by remember { mutableStateOf(false) }
    var storageCacheBytes by remember { mutableStateOf(0L) }
    var clearingCache by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf<String?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var currentPasswordDraft by remember { mutableStateOf("") }
    var newPasswordDraft by remember { mutableStateOf("") }
    var confirmPasswordDraft by remember { mutableStateOf("") }
    var passwordChangeError by remember { mutableStateOf<String?>(null) }
    var changingPassword by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deleteAccountPassword by remember { mutableStateOf("") }
    var deleteAccountError by remember { mutableStateOf<String?>(null) }
    var deletingAccount by remember { mutableStateOf(false) }
    var showBlockedAccounts by remember { mutableStateOf(false) }
    var blockedRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var blockedAccountsLoading by remember { mutableStateOf(false) }
    var blockedAccountsError by remember { mutableStateOf<String?>(null) }
    var offlinePlayerVideo by remember { mutableStateOf<VideoItem?>(null) }
    var activityRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var requestRows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var offlineRows by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var offlineBusyId by remember { mutableStateOf<String?>(null) }
    var offlineError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val settingsPreferences = remember { context.getSharedPreferences("amizok_ui_settings", Context.MODE_PRIVATE) }
    var autoplayEnabled by remember { mutableStateOf(settingsPreferences.getBoolean("autoplay_enabled", true)) }
    val currentHandle = account?.optString("handle").orEmpty()
    var avatarPath by remember(account?.optString("id")) { mutableStateOf(account?.optString("avatar_url").orEmpty().takeUnless { it == "null" } ?: "") }
    var uploadingAvatar by remember { mutableStateOf(false) }
    val qrBitmap = remember(currentHandle) { makeProfileQr("AMIZOK:@$currentHandle") }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            profileScope.launch {
                if (uploadingAvatar) return@launch
                uploadingAvatar = true
                try {
                    val result = api.uploadAvatar(uri)
                    avatarPath = result.optString("avatar_url") + "?v=" + System.currentTimeMillis()
                } catch (failure: kotlinx.coroutines.CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    adminError = failure.message ?: "تعذر تحديث صورة الحساب."
                } finally {
                    uploadingAvatar = false
                }
            }
        }
    }
    val avatarBitmap by produceState<Bitmap?>(null, avatarPath) {
        value = if (avatarPath.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(api.mediaUrl(avatarPath)).openConnection() as HttpURLConnection
                try {
                    api.bearerToken()?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally { connection.disconnect() }
            }.getOrNull()
        }
    }
    LaunchedEffect(account?.optString("id"), profileTab, profileSort, apiConfigured) {
        profileItemsError = null
        if (apiConfigured && api.isSignedIn && account != null) {
            try {
                profileItems = api.profileContent(profileTab, profileSort)
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                profileItemsError = failure.message ?: "تعذر تحميل فيديوهات الملف الشخصي."
            }
        } else {
            profileItems = if (profileTab == "videos") myVideos else emptyList()
        }
    }
    LaunchedEffect(account?.optString("id")) {
        val prefs = context.getSharedPreferences("amizok_offline_videos", Context.MODE_PRIVATE)
        val stored = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrElse { JSONArray() }
        val validEntries = JSONArray()
        offlineRows = (0 until stored.length()).mapNotNull { index ->
            val row = stored.optJSONObject(index) ?: return@mapNotNull null
            val fileName = row.optString("file")
            if (fileName.isBlank() || !fileName.startsWith("offline_") || fileName.contains('/') || fileName.contains('\\')) {
                return@mapNotNull null
            }
            val file = File(context.filesDir, fileName)
            if (!file.isFile || file.length() <= 0L || file.canonicalFile.parentFile != context.filesDir.canonicalFile) {
                return@mapNotNull null
            }
            validEntries.put(row)
            VideoItem(
                id = row.optString("id"), creator = row.optString("creator"), handle = row.optString("handle"),
                caption = row.optString("caption"), music = "الصوت الأصلي", likes = row.optString("likes", "0"),
                comments = row.optString("comments", "0"), shares = row.optString("shares", "0"),
                backgroundStart = 0xFF102B45, backgroundEnd = 0xFF092C35, videoUri = Uri.fromFile(file).toString()
            )
        }
        if (validEntries.length() != stored.length()) {
            prefs.edit().putString("items", validEntries.toString()).apply()
        }
        context.filesDir.listFiles()?.filter { it.isFile && it.name.startsWith("offline_") && it.name.endsWith(".part") }
            ?.forEach { it.delete() }
    }
    LaunchedEffect(account?.optString("id"),api.isConfigured) {
        if (api.isConfigured && api.isSignedIn) {
            try {
                adminOverview = api.adminOverview()
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                adminError = failure.message ?: "تعذر تحميل لوحة الإدارة."
            }
            try {
                val report = api.creatorAnalytics()
                analytics = report.optJSONObject("totals")
                val rows = report.optJSONArray("topVideos") ?: JSONArray()
                topVideos = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                val trend = report.optJSONArray("viewsTrend") ?: JSONArray()
                creatorViewsTrend = (0 until trend.length()).mapNotNull { trend.optJSONObject(it) }
                val handle = account?.optString("handle").orEmpty()
                val plans = api.subscriptionPlans(handle)
                creatorPlan = plans.optJSONObject(0)
                creatorPlan?.let { plan ->
                    planTitle = plan.optString("title","داعم المنشئ")
                    planDescription = plan.optString("description")
                    planPrice = plan.optInt("monthly_price_minor",499).toString()
                    val perks = plan.optJSONArray("perks") ?: JSONArray()
                    planPerks = (0 until perks.length()).map { perks.optString(it) }.joinToString(", ")
                }
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                adminError = failure.message ?: "تعذر تحميل إحصائيات المنشئ."
            }
        }
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF080B10)).verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start=18.dp,end=12.dp,top=12.dp,bottom=10.dp),
            verticalAlignment=Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("AMIZOK",color=Color(0xFF36E8E3),fontSize=11.sp,fontWeight=FontWeight.Black,letterSpacing=2.sp)
                Text("الملف الشخصي",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.ExtraBold)
            }
            IconButton(onClick={profileMenu=true},modifier=Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF14212C)).border(1.dp,Color(0xFF294553),CircleShape)) {
                Text("⋮",color=Color.White,fontSize=23.sp)
            }
            DropdownMenu(expanded=profileMenu,onDismissRequest={profileMenu=false}) {
                DropdownMenuItem(text={Text("الإعدادات والخصوصية")},onClick={profileMenu=false;showProfileSettings=true})
                DropdownMenuItem(text={Text("رمز QR الخاص بي")},onClick={profileMenu=false;showQrCode=true})
                DropdownMenuItem(text={Text("مركز النشاط")},onClick={profileMenu=false;showActivityCenter=true})
                DropdownMenuItem(text={Text("سجل المشاهدة")},onClick={profileMenu=false;showHistory=true;profileScope.launch { profileRequest { historyVideos=api.historyVideos() }.onFailure { historyError=it.message } }})
                DropdownMenuItem(text={Text("الفيديوهات دون إنترنت")},onClick={profileMenu=false;showOfflineVideos=true})
                if(account!=null) DropdownMenuItem(text={Text("تسجيل الخروج")},onClick={profileMenu=false;onSignOut()})
            }
        }
        // TikTok-inspired AMIZOK profile header: avatar and stats share one row.
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier.size(104.dp)
                        .clickable(enabled = account != null && api.isSignedIn && !uploadingAvatar) {
                            avatarPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        .background(
                            Brush.sweepGradient(
                                listOf(Color(0xFF36E8E3), Color(0xFF527BFF), Color(0xFFFF7188), Color(0xFF36E8E3))
                            ), CircleShape
                        )
                        .padding(3.dp)
                        .background(Color(0xFF080B10), CircleShape)
                        .padding(3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            avatarBitmap!!.asImageBitmap(),
                            contentDescription = "صورة الحساب",
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(
                            account?.optString("display_name")?.take(1)?.uppercase() ?: "A",
                            color = Color.White, fontSize = 35.sp, fontWeight = FontWeight.Black
                        )
                    }
                    if (uploadingAvatar) {
                        Box(
                            Modifier.fillMaxSize().background(Color(0xAA080B10), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(Modifier.size(26.dp), color = Color(0xFF36E8E3), strokeWidth = 3.dp)
                        }
                    }
                }
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileCount(analytics?.optLong("following")?.toString() ?: following.toString(), "يتابع", Modifier.weight(1f))
                    ProfileCount(analytics?.optLong("followers")?.toString() ?: "0", "متابع", Modifier.weight(1f))
                    ProfileCount(analytics?.optLong("likes")?.toString() ?: likes.toString(), "إعجاب", Modifier.weight(1f))
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        account?.optString("display_name", "حسابي على AMIZOK") ?: "حسابي على AMIZOK",
                        color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1
                    )
                    if (account?.optBoolean("is_verified") == true) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(17.dp).background(Color(0xFF25BDF4), CircleShape), contentAlignment = Alignment.Center) {
                            Text("✓", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                Text("@${currentHandle.ifBlank { "my_account" }}", color = Color(0xFF36E8E3), fontSize = 12.sp)
                Text(
                    bio.ifBlank { "أهلاً بيكم بحسابي على AMIZOK ✨" },
                    color = Color(0xFFD0DCE4), fontSize = 12.sp, lineHeight = 18.sp,
                    maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Start
                )
                if (account != null && api.isSignedIn) {
                    Text(
                        if (uploadingAvatar) "جارٍ رفع صورة الحساب..." else "اضغط على الصورة لتحديثها",
                        color = Color(0xFF65E6B8), fontSize = 10.sp
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Button(
                    onClick = { editProfile = true },
                    modifier = Modifier.weight(1f).height(42.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17616A)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("تعديل الملف الشخصي", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "AMIZOK • @${currentHandle}")
                        }
                        runCatching { context.startActivity(Intent.createChooser(share, "مشاركة الملف الشخصي")) }
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF456273)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Text("مشاركة الحساب", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top=18.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                ProfileTabItem("videos","▦","الفيديوهات",profileTab=="videos") { profileTab="videos" }
                ProfileTabItem("saved","♧","المحفوظات",profileTab=="saved") { profileTab="saved" }
                ProfileTabItem("liked","♡","الإعجابات",profileTab=="liked") { profileTab="liked" }
                ProfileTabItem("private","▣","خاص",profileTab=="private") { profileTab="private" }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF263744)))
        }
        if (profileTab == "videos") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { profileSort = "latest" }) { Text(if (profileSort == "latest") "الأحدث ✓" else "الأحدث") }
                TextButton(onClick = { profileSort = "trending" }) { Text(if (profileSort == "trending") "رائج ✓" else "رائج") }
            }
        }
        profileItemsError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
        if (profileItems.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                color = Color(0xFF111923),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AmizokBrandMark(Modifier.size(38.dp))
                    Text(
                        when(profileTab) { "private" -> "ما عندك فيديوهات خاصة حالياً."; "reposts" -> "ما أعدت نشر فيديوهات بعد."; "saved" -> "ما عندك فيديوهات محفوظة."; "liked" -> "ما عندك فيديوهات أعجبتك."; else -> "ما نشرت فيديوهات بعد." },
                        color = Color(0xFFB5C5D1), fontSize = 12.sp
                    )
                }
            }
        } else {
            profileItems.take(30).chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEach { item ->
                        Column(
                            Modifier.weight(1f).padding(vertical = 4.dp)
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.72f)) {
                                VideoThumbnail(video = item, api = api, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).border(1.dp, Color(0xFF263744), RoundedCornerShape(12.dp)))
                                Box(Modifier.align(Alignment.BottomStart).padding(5.dp).background(Color(0x99000000), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 3.dp)) {
                                    Text("▶", color = Color.White, fontSize = 9.sp)
                                }
                            }
                            
                            TextButton(
                                enabled = offlineBusyId != item.id,
                                onClick = {
                                    profileScope.launch {
                                        offlineBusyId = item.id
                                        offlineError = null
                                        try {
                                            val source = item.videoUri ?: throw IllegalStateException("رابط الفيديو غير متوفر.")
                                            val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                            val prefs = context.getSharedPreferences("amizok_offline_videos", Context.MODE_PRIVATE)
                                            val stored = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrElse { JSONArray() }
                                            val previousFile = (0 until stored.length()).mapNotNull { stored.optJSONObject(it) }
                                                .firstOrNull { it.optString("id") == item.id }?.optString("file")
                                            val file = withContext(Dispatchers.IO) {
                                                val connection = URL(source).openConnection() as HttpURLConnection
                                                val tempFile = File.createTempFile("offline_${safeId}_", ".part", context.filesDir)
                                                try {
                                                    api.bearerToken()?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                                                    connection.connectTimeout = 15000
                                                    connection.readTimeout = 120000
                                                    if (connection.responseCode !in 200..299) throw IllegalStateException("تعذر تنزيل الفيديو.")
                                                    val maxBytes = 250L * 1024L * 1024L
                                                    val expectedBytes = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                                                    if (expectedBytes > maxBytes) throw IllegalStateException("حجم الفيديو يتجاوز الحد المسموح للتنزيل دون إنترنت (250 ميغابايت).")
                                                    var downloaded = 0L
                                                    connection.inputStream.use { input ->
                                                        tempFile.outputStream().use { output ->
                                                            val buffer = ByteArray(64 * 1024)
                                                            while (true) {
                                                                val count = input.read(buffer)
                                                                if (count < 0) break
                                                                downloaded += count
                                                                if (downloaded > maxBytes) throw IllegalStateException("حجم الفيديو يتجاوز الحد المسموح للتنزيل دون إنترنت (250 ميغابايت).")
                                                                output.write(buffer, 0, count)
                                                            }
                                                        }
                                                    }
                                                    if (downloaded == 0L || (expectedBytes >= 0L && downloaded != expectedBytes)) {
                                                        throw IllegalStateException("اكتمل تنزيل الفيديو بصورة غير صحيحة؛ حاول مرة ثانية.")
                                                    }
                                                    val completedFile = File(context.filesDir, "offline_${safeId}_${System.currentTimeMillis()}.mp4")
                                                    if (!tempFile.renameTo(completedFile)) throw IllegalStateException("تعذر حفظ ملف الفيديو بعد التنزيل.")
                                                    completedFile
                                                } catch (error: Throwable) {
                                                    tempFile.delete()
                                                    throw error
                                                } finally {
                                                    connection.disconnect()
                                                }
                                            }
                                            val entry = JSONObject().put("id",item.id).put("file",file.name).put("caption",item.caption)
                                                .put("creator",item.creator).put("handle",item.handle).put("likes",item.likes)
                                                .put("comments",item.comments).put("shares",item.shares)
                                            val next = JSONArray()
                                            for (i in 0 until stored.length()) if (stored.optJSONObject(i)?.optString("id") != item.id) next.put(stored.getJSONObject(i))
                                            next.put(entry)
                                            if (!prefs.edit().putString("items",next.toString()).commit()) {
                                                file.delete()
                                                throw IllegalStateException("تعذر حفظ قائمة الفيديوهات دون إنترنت.")
                                            }
                                            if (!previousFile.isNullOrBlank() && previousFile != file.name) File(context.filesDir, previousFile).delete()
                                            offlineRows = offlineRows.filterNot { it.id == item.id } + item.copy(videoUri = Uri.fromFile(file).toString())
                                            offlineError = "تم حفظ الفيديو دون إنترنت."
                                        } catch (failure: kotlinx.coroutines.CancellationException) {
                                            throw failure
                                        } catch (failure: Exception) {
                                            offlineError = failure.message ?: "تعذر حفظ الفيديو."
                                        } finally {
                                            offlineBusyId = null
                                        }
                                    }
                                }
                            ) { Text(if (offlineBusyId == item.id) "جارٍ التنزيل" else "حفظ دون إنترنت", fontSize = 10.sp) }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        offlineError?.let { Text(it, color = Color(0xFFFFB86B), fontSize = 11.sp) }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp)
                .clickable { showCreatorTools = true },
            color = Color(0xFF101923),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF294553))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(38.dp).background(Color(0xFF173B43), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text("▥", color = Color(0xFF36E8E3), fontSize = 20.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("استوديو المنشئ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("الإحصائيات والأداء والأرباح وأدوات الإدارة", color = Color(0xFF9CB2C1), fontSize = 10.sp)
                }
                Text(if (showCreatorTools) "إخفاء －" else "عرض ＋", color = Color(0xFF36E8E3), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (showCreatorTools) {
            Dialog(
                onDismissRequest = { showCreatorTools = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF080B10), shape = RoundedCornerShape(0.dp)) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "‹",
                                color = Color.White,
                                fontSize = 30.sp,
                                modifier = Modifier.clickable { showCreatorTools = false }.padding(horizontal = 8.dp)
                            )
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("AMIZOK", color = Color(0xFF36E8E3), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Text("استوديو المنشئ", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(36.dp))
                        }
        if (apiConfigured && api.isSignedIn) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("أداء حسابك", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "حدّث إحصائيات المشاهدات والتفاعل وقت ما تحتاج.",
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                }
                TextButton(
                    enabled = !refreshingCreatorStats,
                    onClick = {
                        profileScope.launch {
                            refreshingCreatorStats = true
                            creatorStatsError = null
                            try {
                                val report = api.creatorAnalytics()
                                analytics = report.optJSONObject("totals")
                                val rows = report.optJSONArray("topVideos") ?: JSONArray()
                                topVideos = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                            } catch (failure: kotlinx.coroutines.CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                creatorStatsError = failure.message ?: "تعذر تحديث إحصائيات المنشئ."
                            } finally {
                                refreshingCreatorStats = false
                            }
                        }
                    }
                ) {
                    Text(if (refreshingCreatorStats) "جارٍ التحديث..." else "تحديث الإحصائيات", color = Color(0xFF36E8E3))
                }
                TextButton(
                    enabled = !refreshingCreatorStats,
                    onClick = {
                        profileScope.launch {
                            visitorError = null
                            try {
                                val rows = api.creatorVisitors()
                                visitorRows = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                showVisitors = true
                            } catch (failure: kotlinx.coroutines.CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                visitorError = failure.message ?: "تعذر تحميل زوار الملف الشخصي."
                                showVisitors = true
                            }
                        }
                    }
                ) {
                    Text("زوار الملف", color = Color(0xFF36E8E3))
                }
            }
            creatorStatsError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
            }
            analytics?.let { stats ->
                Column(
                    Modifier.fillMaxWidth().padding(top = 8.dp)
                        .background(Color(0xFF14212C), RoundedCornerShape(18.dp))
                        .border(1.dp, Color(0xFF294553), RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("views").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("كل المشاهدات", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("views_7d").toString(), color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                            Text("آخر 7 أيام", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("likes").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("إعجابات", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("followers").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("متابعون", color = Color.LightGray, fontSize = 10.sp)
                        }
                    }
                    HorizontalDivider(color = Color.DarkGray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("comments").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("تعليقات", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("shares").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("مشاركات", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("reposts").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("إعادة نشر", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stats.optLong("profile_views").toString(), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("زيارات الملف", color = Color.LightGray, fontSize = 10.sp)
                        }
                    }
                    HorizontalDivider(color = Color.DarkGray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("أرباح الهدايا", color = Color.LightGray, fontSize = 11.sp)
                        Text(stats.optLong("gift_earnings_coins").toString() + " عملة", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
        if (creatorViewsTrend.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("نشاط المشاهدات — آخر 7 أيام", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF14212C), RoundedCornerShape(18.dp))
                    .border(1.dp, Color(0xFF294553), RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val maxDailyViews = creatorViewsTrend.maxOfOrNull { it.optLong("views") }?.coerceAtLeast(1L) ?: 1L
                creatorViewsTrend.forEach { day ->
                    val count = day.optLong("views")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(day.optString("day"), color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.width(88.dp))
                        Box(Modifier.weight(1f).height(8.dp).background(Color(0xFF29404E), RoundedCornerShape(8.dp))) {
                            Box(Modifier.fillMaxWidth((count.toFloat() / maxDailyViews.toFloat()).coerceIn(0f, 1f))
                                .height(8.dp).background(Color(0xFF36E8E3), RoundedCornerShape(8.dp)))
                        }
                        Text(count.toString(), color = Color.White, fontSize = 11.sp, modifier = Modifier.width(34.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
        if (topVideos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("أفضل فيديوهاتك", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            topVideos.take(5).forEachIndexed { index, item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .background(Color(0xFF14212C), RoundedCornerShape(10.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${index + 1}.", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(item.optString("caption").ifBlank { "فيديو بدون وصف" }, color = Color.White, modifier = Modifier.weight(1f), maxLines = 2)
                    Column(horizontalAlignment = Alignment.End) {
                        Text(item.optLong("views").toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("مشاهدة", color = Color.LightGray, fontSize = 10.sp)
                        Text("إعجابات " + item.optLong("likes") + " • تعليقات " + item.optLong("comments") + " • مشاركات " + item.optLong("shares") + " • إعادة نشر " + item.optLong("reposts"), color = Color.LightGray, fontSize = 9.sp, maxLines = 2)
                    }
                }
            }
        }
        AdvertiserDashboard(api = api, enabled = apiConfigured && account != null, isAdmin = adminOverview?.optBoolean("admin") == true)
        adminOverview?.let { overview ->
            val totals = overview.optJSONObject("totals") ?: JSONObject()
            val reports = overview.optJSONArray("reports") ?: JSONArray()
            val recentUsers = overview.optJSONArray("recentUsers") ?: JSONArray()
            val recentVideos = overview.optJSONArray("recentVideos") ?: JSONArray()
            Spacer(Modifier.height(14.dp))
            Text("لوحة إدارة AMIZOK", color = Color(0xFF36E8E3), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    profileScope.launch {
                        adminError = null
                        profileRequest { adminOverview = api.adminOverview() }
                            .onFailure { adminError = it.message ?: "تعذر تحديث لوحة الإدارة." }
                    }
                }) { Text("تحديث اللوحة", color = Color(0xFF36E8E3), fontSize = 11.sp) }
            }
            adminError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
            Text("المستخدمون: ${totals.optLong("users")}  •  الفيديوهات: ${totals.optLong("videos")}", color = Color.White, fontSize = 12.sp)
            Text("المنشور: ${totals.optLong("publishedVideos")}  •  البلاغات المفتوحة: ${totals.optLong("openReports")}", color = Color.White, fontSize = 12.sp)
            Text("أرباح المنشئين المسجلة: ${totals.optLong("creatorEarningsCoins")} عملة", color = Color.LightGray, fontSize = 11.sp)
            Text("إدارة المستخدمين", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            if (recentUsers.length() == 0) Text("لا يوجد مستخدمون بعد.", color = Color.LightGray, fontSize = 11.sp)
            else (0 until minOf(recentUsers.length(), 10)).forEach { index ->
                val user = recentUsers.optJSONObject(index) ?: JSONObject()
                val suspended = user.optInt("is_suspended") == 1
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(Color(0xFF14212C), RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(user.optString("display_name").ifBlank { user.optString("handle") }, color = Color.White, fontSize = 11.sp)
                        Text("@" + user.optString("handle") + " • " + (if (suspended) "موقوف" else "نشط"), color = if (suspended) Color(0xFFFFC66D) else Color.LightGray, fontSize = 10.sp)
                    }
                    TextButton(onClick = {
                        profileScope.launch {
                            profileRequest {
                                api.suspendUser(user.optString("id"), !suspended)
                                adminOverview = api.adminOverview()
                            }.onFailure { adminError = it.message ?: "تعذر تحديث حالة المستخدم." }
                        }
                    }) { Text(if (suspended) "إلغاء الإيقاف" else "إيقاف", fontSize = 10.sp, color = if (suspended) Color(0xFFFFC66D) else MaterialTheme.colorScheme.error) }
                }
            }
            Text("آخر البلاغات", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            if (reports.length() == 0) Text("لا توجد بلاغات حالياً.", color = Color.LightGray, fontSize = 11.sp)
            else (0 until minOf(reports.length(), 8)).forEach { index ->
                val item = reports.optJSONObject(index) ?: JSONObject()
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Color(0xFF14212C), RoundedCornerShape(14.dp)).border(1.dp, Color(0xFF294553), RoundedCornerShape(14.dp)).padding(10.dp)) {
                    Text(
                        "${item.optString("target_type")} • ${item.optString("reason")} • @${item.optString("reporter_handle")} • ${item.optString("status")}",
                        color = Color.LightGray, fontSize = 10.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateReport(item.optString("id"), "reviewing")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("قيد المراجعة", fontSize = 10.sp) }
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateReport(item.optString("id"), "resolved")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("حل البلاغ", fontSize = 10.sp) }
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateReport(item.optString("id"), "dismissed")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("رفض", fontSize = 10.sp) }
                    }
                }
            }
            Text("أحدث الفيديوهات وإدارتها", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            if (recentVideos.length() == 0) Text("لا توجد فيديوهات.", color = Color.LightGray, fontSize = 11.sp)
            else (0 until minOf(recentVideos.length(), 10)).forEach { index ->
                val video = recentVideos.optJSONObject(index) ?: JSONObject()
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Color(0xFF14212C), RoundedCornerShape(14.dp)).border(1.dp, Color(0xFF294553), RoundedCornerShape(14.dp)).padding(10.dp)) {
                    Text(video.optString("caption").ifBlank { "فيديو بدون وصف" }, color = Color.White, fontSize = 11.sp, maxLines = 2)
                    Text("@${video.optString("handle")} • ${video.optString("status")}", color = Color.LightGray, fontSize = 10.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateVideo(video.optString("id"), "published")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("نشر", fontSize = 10.sp) }
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateVideo(video.optString("id"), "hidden")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("إخفاء", fontSize = 10.sp) }
                        TextButton(onClick = {
                            profileScope.launch {
                                profileRequest {
                                    api.moderateVideo(video.optString("id"), "removed")
                                    adminOverview = api.adminOverview()
                                }
                            }
                        }) { Text("إزالة", color = MaterialTheme.colorScheme.error, fontSize = 10.sp) }
                    }
                }
            }
            Text("الإعلانات والمدفوعات والسحب غير مفعّلة حتى ربط مزود الدفع والإعلانات.", color = Color(0xFFFFC66D), fontSize = 10.sp)
        }
        if (account != null && apiConfigured) {
            OutlinedButton(
                onClick = {
                    profileScope.launch {
                        walletError = null
                        profileRequest { walletData = api.wallet(); showWallet = true }
                            .onFailure { walletError = it.message ?: "تعذر تحميل المحفظة." }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("المحفظة والهدايا")
            }
            walletError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
            OutlinedButton(onClick = {
                creatorPlan?.let { plan ->
                    planTitle = plan.optString("title", "داعم المنشئ")
                    planDescription = plan.optString("description")
                    planPrice = plan.optInt("monthly_price_minor", 499).toString()
                    val perks = plan.optJSONArray("perks") ?: JSONArray()
                    planPerks = (0 until perks.length()).map { perks.optString(it) }.joinToString(", ")
                } ?: run {
                    planTitle = "داعم المنشئ"
                    planDescription = ""
                    planPrice = "499"
                    planPerks = ""
                }
                planMessage = null
                showPlanEditor = true
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (creatorPlan == null) "إعداد اشتراك المنشئ" else "إدارة اشتراك المنشئ")
            }
            creatorPlan?.let {
                Text("الخطة: ${it.optString("title")} • ${it.optInt("monthly_price_minor") / 100.0} USD شهرياً", color = Color.LightGray, fontSize = 11.sp)
            }
        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("حساب خاص", color = Color.White, modifier = Modifier.weight(1f))
            Switch(checked = privateAccount, onCheckedChange = onPrivateChange, enabled = !privacyUpdating)
        }
        if (editProfile) {
            AlertDialog(
                onDismissRequest = { editProfile = false },
                title = { Text("تعديل الملف الشخصي") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = draftDisplayName, onValueChange = { draftDisplayName = it.take(40) }, modifier = Modifier.fillMaxWidth(), label = { Text("اسم العرض") }, singleLine = true)
                        OutlinedTextField(value = draftBio, onValueChange = { draftBio = it.take(160) }, modifier = Modifier.fillMaxWidth(), label = { Text("نبذة الحساب") }, minLines = 3, maxLines = 4)
                        Text("الاسم: ${draftDisplayName.length}/40 • النبذة: ${draftBio.length}/160", style = MaterialTheme.typography.labelSmall)
                    }
                },
                confirmButton = { TextButton(enabled = draftDisplayName.isNotBlank(), onClick = { onProfileSave(draftDisplayName.trim(), draftBio.trim()); editProfile = false }) { Text("حفظ التغييرات") } },
                dismissButton = { TextButton(onClick = { editProfile = false }) { Text("إلغاء") } }
            )
        }
        if (showPlanEditor) {
            AlertDialog(
                onDismissRequest = { if (!savingPlan) showPlanEditor = false },
                title = { Text("اشتراك المنشئ") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = planTitle, onValueChange = { planTitle = it.take(32) }, label = { Text("اسم الخطة") }, singleLine = true)
                        OutlinedTextField(value = planDescription, onValueChange = { planDescription = it.take(240) }, label = { Text("وصف الخطة") }, minLines = 2)
                        OutlinedTextField(value = planPrice, onValueChange = { planPrice = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("السعر الشهري بالسنت الأمريكي") }, singleLine = true)
                        OutlinedTextField(value = planPerks, onValueChange = { planPerks = it.take(220) }, label = { Text("المزايا، افصل بينها بفاصلة") }, minLines = 2)
                        Text("السعر: ${(planPrice.toIntOrNull() ?: 0) / 100.0} دولار شهرياً • المزايا: ${planPerks.split(",").count { it.isNotBlank() }.coerceAtMost(4)}/4", color = Color(0xFF36E8E3), fontSize = 11.sp)
                        Text("مثال: 499 = 4.99 دولار. إعداد الخطة لا يفعّل الدفع أو العضوية؛ يحتاج ربط مزود دفع موثوق.", color = Color.LightGray, fontSize = 11.sp)
                        planMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                    }
                },
                confirmButton = {
                    TextButton(enabled = !savingPlan && planTitle.trim().length >= 2 && (planPrice.toIntOrNull() ?: 0) in 100..50000, onClick = {
                        profileScope.launch {
                            savingPlan = true
                            planMessage = null
                            try {
                                val saved = api.saveSubscriptionPlan(
                                    planTitle.trim(),planDescription.trim(),planPrice.toInt(),
                                    planPerks.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(4)
                                )
                                creatorPlan = saved.optJSONObject("plan")
                                showPlanEditor = false
                            } catch (failure: kotlinx.coroutines.CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                planMessage = failure.message ?: "تعذر حفظ الخطة."
                            } finally {
                                savingPlan = false
                            }
                        }
                    }) { Text(if (savingPlan) "جارٍ الحفظ..." else "حفظ الخطة") }
                },
                dismissButton = {
                    Row {
                        if (creatorPlan != null) TextButton(enabled = !savingPlan, onClick = {
                            profileScope.launch {
                                savingPlan = true
                                try {
                                    api.disableSubscriptionPlan()
                                    creatorPlan = null
                                    showPlanEditor = false
                                } catch (failure: kotlinx.coroutines.CancellationException) {
                                    throw failure
                                } catch (failure: Exception) {
                                    planMessage = failure.message ?: "تعذر إيقاف الخطة."
                                } finally {
                                    savingPlan = false
                                }
                            }
                        }) { Text("إيقاف الخطة") }
                        TextButton(onClick = { showPlanEditor = false }) { Text("إلغاء") }
                    }
                }
            )
        }
        if (profileMenu) {
            AlertDialog(
                onDismissRequest = { profileMenu = false },
                title = { Text("القائمة") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            profileMenu = false
                            if (account == null || !api.isSignedIn) onAuthClick()
                            else profileScope.launch {
                                profileRequest { walletData = api.wallet(); showWallet = true }
                                    .onFailure { walletError = it.message ?: "تعذر تحميل المحفظة." }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("المحفظة", modifier = Modifier.fillMaxWidth()) }
                        TextButton(onClick = {
                            profileMenu = false
                            if (account == null || !api.isSignedIn) onAuthClick()
                            else profileScope.launch {
                                profileRequest {
                                    val notifications = api.notifications()
                                    activityRows = (0 until notifications.length()).mapNotNull { notifications.optJSONObject(it) }
                                    api.markNotificationsRead()
                                    activityRows.forEach { it.put("is_read", 1) }
                                    val requests = api.followRequests()
                                    requestRows = (0 until requests.length()).mapNotNull { requests.optJSONObject(it) }
                                    showActivityCenter = true
                                }.onFailure { adminError = it.message ?: "تعذر تحميل مركز الأنشطة." }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("مركز الأنشطة", modifier = Modifier.fillMaxWidth()) }
                        TextButton(onClick = { profileMenu = false; showOfflineVideos = true }, modifier = Modifier.fillMaxWidth()) { Text("فيديوهات دون إنترنت", modifier = Modifier.fillMaxWidth()) }
                        TextButton(onClick = { profileMenu = false; if (currentHandle.isBlank()) onAuthClick() else showQrCode = true }, modifier = Modifier.fillMaxWidth()) { Text("رمز QR لديك", modifier = Modifier.fillMaxWidth()) }
                        TextButton(onClick = { profileMenu = false; showProfileSettings = true }, modifier = Modifier.fillMaxWidth()) { Text("الإعدادات والخصوصية", modifier = Modifier.fillMaxWidth()) }
                    }
                },
                confirmButton = { TextButton(onClick = { profileMenu = false }) { Text("إغلاق") } }
            )
        }
        if (showBlockedAccounts) {
            AlertDialog(
                onDismissRequest = { showBlockedAccounts = false },
                title = { Text("الحسابات المحظورة") },
                text = {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (blockedAccountsLoading) {
                            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Color(0xFF36E8E3))
                            }
                        }
                        blockedAccountsError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                        if (!blockedAccountsLoading && blockedAccountsError == null && blockedRows.isEmpty()) {
                            Text("ما عندك أي حساب محظور حالياً.", color = Color.LightGray, fontSize = 13.sp)
                        }
                        blockedRows.forEach { blocked ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(blocked.optString("display_name").ifBlank { blocked.optString("handle") }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text("@${blocked.optString("handle")}", color = Color.LightGray, fontSize = 11.sp)
                                }
                                TextButton(
                                    enabled = !blockedAccountsLoading,
                                    onClick = {
                                        profileScope.launch {
                                            blockedAccountsError = null
                                            profileRequest { api.block(blocked.optString("handle"), false) }
                                                .onSuccess {
                                                    blockedRows = blockedRows.filterNot { row -> row.optString("id") == blocked.optString("id") }
                                                }
                                                .onFailure { blockedAccountsError = it.message ?: "تعذر إلغاء الحظر." }
                                        }
                                    }
                                ) { Text("إلغاء الحظر", color = Color(0xFF36E8E3), fontSize = 11.sp) }
                            }
                            HorizontalDivider(color = Color(0x223F3F3F))
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showBlockedAccounts = false }) { Text("إغلاق") }
                }
            )
        }
        if (showActivityCenter) {
            AlertDialog(
                onDismissRequest = { showActivityCenter = false },
                title = { Text("مركز الأنشطة") },
                text = {
                    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("طلبات إضافة الأصدقاء", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                        if (requestRows.isEmpty()) Text("ما عندك طلبات جديدة.", color = Color.LightGray, fontSize = 12.sp)
                        requestRows.forEach { row ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("@${row.optString("handle")}", color = Color.White, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    profileScope.launch {
                                        profileRequest {
                                            api.respondFollowRequest(row.optString("handle"), true)
                                            val refreshedRequests = api.followRequests()
                                            requestRows = (0 until refreshedRequests.length()).mapNotNull { refreshedRequests.optJSONObject(it) }
                                        }.onFailure { adminError = it.message ?: "تعذر قبول الطلب." }
                                    }
                                }) { Text("قبول") }
                                TextButton(onClick = {
                                    profileScope.launch {
                                        profileRequest {
                                            api.respondFollowRequest(row.optString("handle"), false)
                                            val refreshedRequests = api.followRequests()
                                            requestRows = (0 until refreshedRequests.length()).mapNotNull { refreshedRequests.optJSONObject(it) }
                                        }.onFailure { adminError = it.message ?: "تعذر رفض الطلب." }
                                    }
                                }) { Text("رفض") }
                            }
                        }
                        Divider(color = Color.DarkGray)
                        Text("الإشعارات", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold)
                        if (activityRows.isEmpty()) Text("ما عندك إشعارات حالياً.", color = Color.LightGray, fontSize = 12.sp)
                        activityRows.forEach { row ->
                            Text(
                                "${when (row.optString("kind")) {
                                    "follow" -> "بدأ بمتابعتك"
                                    "follow_request" -> "أرسل طلب إضافة صديق"
                                    "follow_accepted" -> "وافق على طلب المتابعة"
                                    "like" -> "أعجب بفيديو لك"
                                    "comment" -> "علّق على فيديو لك"
                                    "repost" -> "أعاد نشر فيديو لك"
                                    "gift" -> "أرسل لك هدية"
                                    else -> "إشعار جديد"
                                }} • ${row.optString("created_at")}",
                                color = if (row.optInt("is_read") == 1) Color.Gray else Color.White,
                                fontSize = 12.sp
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showActivityCenter = false }) { Text("إغلاق") } }
            )
        }
        if (showOfflineVideos) {
            AlertDialog(
                onDismissRequest = { showOfflineVideos = false },
                title = { Text("فيديوهات دون إنترنت") },
                text = {
                    if (offlineRows.isEmpty()) Text("ما حفظت فيديوهات دون إنترنت بعد. افتح أحد تبويبات الملف الشخصي واضغط تنزيل على الفيديو المطلوب.")
                    else Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        offlineRows.forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(row.caption.ifBlank { "فيديو بدون وصف" }, color = Color.White, modifier = Modifier.weight(1f), maxLines = 2, fontSize = 12.sp)
                                TextButton(onClick = { offlinePlayerVideo = row }) { Text("تشغيل") }
                                TextButton(onClick = {
                                    val prefs = context.getSharedPreferences("amizok_offline_videos", Context.MODE_PRIVATE)
                                    val stored = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrElse { JSONArray() }
                                    val next = JSONArray()
                                    var removedFileName = ""
                                    for (i in 0 until stored.length()) {
                                        val entry = stored.optJSONObject(i) ?: continue
                                        if (entry.optString("id") == row.id) removedFileName = entry.optString("file")
                                        else next.put(entry)
                                    }
                                    if (prefs.edit().putString("items", next.toString()).commit()) {
                                        if (removedFileName.startsWith("offline_") && !removedFileName.contains('/') && !removedFileName.contains('\\')) {
                                            File(context.filesDir, removedFileName).delete()
                                        }
                                        offlineRows = offlineRows.filterNot { it.id == row.id }
                                    } else {
                                        offlineError = "تعذر حذف الفيديو من قائمة دون إنترنت."
                                    }
                                }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showOfflineVideos = false }) { Text("إغلاق") } }
            )
        }
        offlinePlayerVideo?.let { item ->
            val offlinePlayer = remember(item.id) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(item.videoUri ?: ""))
                    prepare()
                    playWhenReady = true
                }
            }
            DisposableEffect(offlinePlayer) { onDispose { offlinePlayer.release() } }
            AlertDialog(
                onDismissRequest = { offlinePlayerVideo = null },
                title = { Text("تشغيل دون إنترنت") },
                text = {
                    AndroidView(factory = { ctx -> PlayerView(ctx).apply { player = offlinePlayer; useController = true } }, modifier = Modifier.fillMaxWidth().height(300.dp))
                },
                confirmButton = { TextButton(onClick = { offlinePlayerVideo = null }) { Text("إغلاق") } }
            )
        }
        if (showQrCode) {
            AlertDialog(
                onDismissRequest = { showQrCode = false },
                title = { Text("رمز QR لحسابك") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        if (qrBitmap != null) Image(qrBitmap.asImageBitmap(), contentDescription = "رمز QR", modifier = Modifier.size(220.dp))
                        Text("@${currentHandle}", color = Color.White, modifier = Modifier.padding(top = 10.dp))
                        Text("امسح الرمز للوصول إلى معرّف حساب AMIZOK.", color = Color.LightGray, fontSize = 11.sp)
                    }
                },
                confirmButton = { TextButton(onClick = { showQrCode = false }) { Text("إغلاق") } }
            )
        }
        if (showProfileSettings) {
            Dialog(
                onDismissRequest = { showProfileSettings = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF080B10), shape = RoundedCornerShape(0.dp)) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp)) {
                        Row(
                            Modifier.fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(listOf(Color(0xFF142A38), Color(0xFF101923))),
                                    RoundedCornerShape(20.dp)
                                )
                                .border(1.dp, Color(0xFF294553), RoundedCornerShape(20.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("‹", color = Color.White, fontSize = 30.sp,
                                modifier = Modifier.clickable { showProfileSettings = false }.padding(horizontal = 8.dp))
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("AMIZOK", color = Color(0xFF65E6B8), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                                Text("الإعدادات والخصوصية", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                            AmizokBrandMark(Modifier.size(34.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("الحساب", color = Color(0xFF65E6B8), fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                            Surface(color = Color(0xFF111923), shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                                    Row(Modifier.fillMaxWidth().clickable {
                                        showProfileSettings = false
                                        draftDisplayName = account?.optString("display_name").orEmpty()
                                        draftBio = bio
                                        editProfile = true
                                    }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("♙", color = Color.White, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Text("إدارة الحساب", color = Color.White, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                    }
                                    HorizontalDivider(color = Color(0x223F3F3F))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("♙", color = Color.White, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Text("خصوصية الحساب", color = Color.White, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                        Switch(checked = privateAccount, onCheckedChange = onPrivateChange)
                                    }
                                    HorizontalDivider(color = Color(0x223F3F3F))
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            if (!api.isSignedIn) {
                                                showProfileSettings = false
                                                onAuthClick()
                                            } else {
                                                blockedAccountsLoading = true
                                                blockedAccountsError = null
                                                showBlockedAccounts = true
                                                profileScope.launch {
                                                    profileRequest { api.blockedUsers() }
                                                        .onSuccess { rows ->
                                                            blockedRows = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                                        }
                                                        .onFailure { blockedAccountsError = it.message ?: "تعذر تحميل قائمة المحظورين." }
                                                    blockedAccountsLoading = false
                                                }
                                            }
                                        }.padding(vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("⊘", color = Color.White, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("الحسابات المحظورة", color = Color.White, fontSize = 14.sp)
                                            Text("عرض الحسابات المحظورة وإلغاء الحظر", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                    }
                                    HorizontalDivider(color = Color(0x223F3F3F))
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            if (!api.isSignedIn) {
                                                showProfileSettings = false
                                                onAuthClick()
                                            } else {
                                                passwordChangeError = null
                                                showPasswordDialog = true
                                            }
                                        }.padding(vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("♢", color = Color.White, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("الأمان وتسجيل الدخول", color = Color.White, fontSize = 14.sp)
                                            Text("تغيير كلمة مرور حسابك", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                    }
                                    HorizontalDivider(color = Color(0x223F3F3F))
                                    Row(Modifier.fillMaxWidth().clickable {
                                        showProfileSettings = false
                                        showPlanEditor = true
                                    }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("♧", color = Color.White, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Text("أدوات صانع المحتوى", color = Color.White, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                    }
                                }
                            }
Text("المحتوى والنشاط", color = Color(0xFF65E6B8), fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                            Surface(
                                color = Color(0xFF111923),
                                shape = RoundedCornerShape(18.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("الإشعارات", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("الإشعارات وطلبات المتابعة", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        TextButton(onClick = {
                                            showProfileSettings = false
                                            if (!api.isSignedIn) onAuthClick() else profileScope.launch {
                                                profileRequest {
                                                    val notifications = api.notifications()
                                                    activityRows = (0 until notifications.length()).mapNotNull { notifications.optJSONObject(it) }
                                                    api.markNotificationsRead()
                                                    activityRows.forEach { it.put("is_read", 1) }
                                                    val requests = api.followRequests()
                                                    requestRows = (0 until requests.length()).mapNotNull { requests.optJSONObject(it) }
                                                    showActivityCenter = true
                                                }.onFailure { adminError = it.message ?: "تعذر تحميل مركز الأنشطة." }
                                            }
                                        }) { Text("فتح", color = Color(0xFF36E8E3)) }
                                    }
                                    HorizontalDivider(color = Color(0x334B7185))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("سجل المشاهدة", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("الفيديوهات التي شاهدتها", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        TextButton(onClick = {
                                            showProfileSettings = false
                                            if (!api.isSignedIn) onAuthClick() else {
                                                showHistory = true
                                                profileScope.launch {
                                                    profileRequest { historyVideos = api.historyVideos() }
                                                        .onFailure { historyError = it.message ?: "تعذر تحميل Watch history." }
                                                }
                                            }
                                        }) { Text("فتح", color = Color(0xFF36E8E3)) }
                                    }
                                    HorizontalDivider(color = Color(0x334B7185))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("تفضيلات المحتوى", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("تخصيص الفيديوهات التي تظهر لك", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        Switch(checked = autoplayEnabled, onCheckedChange = {
                                            autoplayEnabled = it
                                            settingsPreferences.edit().putBoolean("autoplay_enabled", it).apply()
                                        })
                                    }
                                    HorizontalDivider(color = Color(0x334B7185))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("لغة التطبيق", color = Color.White, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                        Text("العربية", color = Color(0xFF9AABB5), fontSize = 11.sp)
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp, modifier = Modifier.padding(start = 8.dp))
                                    }
                                    HorizontalDivider(color = Color(0x334B7185))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("الفيديوهات دون إنترنت", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("إدارة الفيديوهات المحفوظة على هذا الجهاز", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        TextButton(onClick = { showProfileSettings = false; showOfflineVideos = true }) {
                                            Text("فتح", color = Color(0xFF36E8E3))
                                        }
                                    }
                                }
                            }
                            Text("التخزين واستهلاك البيانات", color = Color(0xFF65E6B8), fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                            Surface(color = Color(0xFF111923), shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            storageError = null
                                            showStorageManager = true
                                            profileScope.launch {
                                                storageCacheBytes = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                                                    }.getOrDefault(0L)
                                                }
                                            }
                                        }.padding(vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("▤", color = Color.White, fontSize = 19.sp, modifier = Modifier.width(34.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("إدارة مساحة التخزين", color = Color.White, fontSize = 14.sp)
                                            Text("عرض ومسح الملفات المؤقتة فقط", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                    }
                                    HorizontalDivider(color = Color(0x223F3F3F))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("توفير البيانات", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("تقليل جودة الفيديو إلى 480p عند توفرها", color = Color(0xFF9AABB5), fontSize = 10.sp)
                                        }
                                        Switch(checked = dataSaverEnabled, onCheckedChange = onDataSaverChange)
                                    }
                                }
                            }
                            Text("الدعم ومعلومات التطبيق", color = Color(0xFF65E6B8), fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                            Surface(color = Color(0xFF111923), shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                                    listOf("الإبلاغ عن مشكلة", "مركز المساعدة", "الشروط والسياسات").forEachIndexed { index, label ->
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                when (index) {
                                                    0 -> {
                                                        val reportIntent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_SUBJECT, "بلاغ عن مشكلة في AMIZOK")
                                                            putExtra(
                                                                Intent.EXTRA_TEXT,
                                                                "أواجه مشكلة في تطبيق AMIZOK.\n\nإصدار التطبيق: ${com.ameer.amizok.BuildConfig.VERSION_NAME}\nإصدار Android: ${android.os.Build.VERSION.RELEASE}\n\nوصف المشكلة:\n"
                                                            )
                                                        }
                                                        runCatching {
                                                            context.startActivity(Intent.createChooser(reportIntent, "إرسال بلاغ عن مشكلة"))
                                                        }.onFailure {
                                                            android.widget.Toast.makeText(context, "تعذر فتح خيارات المشاركة.", android.widget.Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                    1 -> {
                                                        showProfileSettings = false
                                                        showHelpCenter = true
                                                    }
                                                    2 -> {
                                                        showProfileSettings = false
                                                        showLegalInfo = true
                                                    }
                                                }
                                            }.padding(vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(listOf("△", "ⓘ", "▤")[index], color = Color.White, fontSize = 19.sp, modifier = Modifier.width(34.dp))
                                            Text(label, color = Color.White, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                            Text("›", color = Color(0xFF888A92), fontSize = 22.sp)
                                        }
                                        if (index < 2) HorizontalDivider(color = Color(0x223F3F3F))
                                    }
                                }
                            }
                            Text("v${com.ameer.amizok.BuildConfig.VERSION_NAME}", color = Color(0xFF85858D), fontSize = 11.sp,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { showProfileSettings = false; onAuthClick() },
                                modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                                Text("تبديل الحساب")
                            }
                            Button(onClick = { showProfileSettings = false; onSignOut() },
                                modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A2028), contentColor = Color(0xFFFF6B78))) {
                                Text("↪  تسجيل الخروج")
                            }
                        }
                        TextButton(
                            onClick = {
                                deleteAccountPassword = ""
                                deleteAccountError = null
                                showDeleteAccountDialog = true
                            },
                            enabled = !deletingAccount,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                        ) {
                            Text("حذف الحساب نهائياً", color = Color(0xFFFF6B78), fontSize = 12.sp)
                        }
                        Text("AMIZOK • خصوصيتك وهويتك", color = Color(0xFFE2E2E2), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
                    }
                }
            }
        }
        }
        if (showStorageManager) {
            AlertDialog(
                onDismissRequest = { if (!clearingCache) showStorageManager = false },
                title = { Text("إدارة مساحة التخزين") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("حجم الملفات المؤقتة: " + (storageCacheBytes / (1024L * 1024L)) + " ميغابايت")
                        Text("مسح الملفات المؤقتة لا يحذف حسابك أو منشوراتك أو الفيديوهات المحفوظة دون إنترنت.", color = Color.LightGray, fontSize = 12.sp)
                        storageError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !clearingCache && storageCacheBytes > 0L,
                        onClick = {
                            if (!clearingCache) profileScope.launch {
                                clearingCache = true
                                storageError = null
                                try {
                                    withContext(Dispatchers.IO) {
                                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                    }
                                    storageCacheBytes = 0L
                                    storageError = "تم مسح الملفات المؤقتة."
                                } catch (failure: Exception) {
                                    storageError = failure.message ?: "تعذر مسح الملفات المؤقتة."
                                } finally {
                                    clearingCache = false
                                }
                            }
                        }
                    ) { Text(if (clearingCache) "جارٍ المسح..." else "مسح الملفات المؤقتة", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(enabled = !clearingCache, onClick = { showStorageManager = false }) { Text("إغلاق") }
                }
            )
        }
        if (showHelpCenter) {
            AlertDialog(
                onDismissRequest = { showHelpCenter = false },
                title = { Text("مركز المساعدة") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("إذا واجهت مشكلة في تسجيل الدخول، تأكد من اتصال الإنترنت ثم أعد المحاولة.")
                        Text("إذا تعذر رفع صورة أو فيديو، تحقق من صلاحية الوصول للصور والفيديوهات ومن حجم الملف.")
                        Text("إذا واجهت مشكلة في تشغيل فيديو، جرّب الاتصال بشبكة مستقرة ثم أعد فتح التطبيق.")
                        Text("لإرسال تفاصيل مشكلة جديدة، استخدم خيار «الإبلاغ عن مشكلة» من الإعدادات.")
                    }
                },
                confirmButton = { TextButton(onClick = { showHelpCenter = false }) { Text("إغلاق") } }
            )
        }
        if (showLegalInfo) {
            AlertDialog(
                onDismissRequest = { showLegalInfo = false },
                title = { Text("الشروط والسياسات") },
                text = {
                    Text("هذا ملخص إرشادي مبدئي وليس بديلاً عن وثيقة الشروط وسياسة الخصوصية الكاملة. استخدم AMIZOK باحترام وشارك محتوى تملك حق نشره. يُمنع انتحال الهوية أو المضايقة أو نشر المحتوى غير القانوني. قد تتم مراجعة البلاغات واتخاذ إجراءات على الحسابات المخالفة. احمِ كلمة مرورك ومعلوماتك الشخصية.")
                },
                confirmButton = { TextButton(onClick = { showLegalInfo = false }) { Text("إغلاق") } }
            )
        }
        if (showDeleteAccountDialog) {
            AlertDialog(
                onDismissRequest = {
                    if (!deletingAccount) {
                        showDeleteAccountDialog = false
                        deleteAccountPassword = ""
                        deleteAccountError = null
                    }
                },
                title = { Text("حذف حساب AMIZOK") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "هذا الإجراء نهائي ويحذف حسابك وبياناته المرتبطة به. لا يمكن التراجع عنه. أكد هويتك بكلمة المرور أو بحساب Google المرتبط.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = deleteAccountPassword,
                            onValueChange = { deleteAccountPassword = it.take(128) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("كلمة المرور الحالية") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            enabled = !deletingAccount
                        )
                        TextButton(
                            enabled = !deletingAccount,
                            onClick = {
                                if (deletingAccount) return@TextButton
                                deletingAccount = true
                                deleteAccountError = null
                                profileScope.launch {
                                    try {
                                        if (!api.isConfigured || BuildConfig.AMIZOK_GOOGLE_WEB_CLIENT_ID.isBlank()) {
                                            throw IllegalStateException("تسجيل Google غير مهيأ حالياً.")
                                        }
                                        val activity = context.findActivity()
                                            ?: throw IllegalStateException("تعذر فتح نافذة حساب Google.")
                                        val nonce = withTimeout(15_000) { api.googleNonce() }
                                        val option = GetSignInWithGoogleOption.Builder(
                                            BuildConfig.AMIZOK_GOOGLE_WEB_CLIENT_ID
                                        ).setNonce(nonce).build()
                                        val request = GetCredentialRequest.Builder()
                                            .addCredentialOption(option)
                                            .build()
                                        val credentialResult = withTimeout(45_000) {
                                            CredentialManager.create(activity).getCredential(activity,request)
                                        }
                                        val credential = credentialResult.credential
                                        if (credential !is CustomCredential ||
                                            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                        ) throw IllegalStateException("لم يتم استلام بيانات حساب Google.")
                                        val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                                        profileRequest { api.deleteAccountWithGoogle(idToken,nonce) }
                                            .onSuccess {
                                                deleteAccountPassword = ""
                                                showDeleteAccountDialog = false
                                                onSignOut()
                                            }
                                            .onFailure {
                                                deleteAccountError = it.message ?: "تعذر التحقق من حساب Google المرتبط."
                                            }
                                    } catch (failure: Exception) {
                                        deleteAccountError = failure.message ?: "تعذر تأكيد الهوية باستخدام Google."
                                    } finally {
                                        deletingAccount = false
                                    }
                                }
                            }
                        ) { Text("تأكيد الحذف باستخدام Google", color = Color(0xFF9CB2FF)) }
                        deleteAccountError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !deletingAccount && deleteAccountPassword.isNotBlank(),
                        onClick = {
                            if (deletingAccount) return@TextButton
                            deletingAccount = true
                            deleteAccountError = null
                            profileScope.launch {
                                profileRequest { api.deleteAccount(deleteAccountPassword) }
                                    .onSuccess {
                                        deleteAccountPassword = ""
                                        showDeleteAccountDialog = false
                                        onSignOut()
                                    }
                                    .onFailure {
                                        deleteAccountError = it.message ?: "تعذر حذف الحساب. تحقق من كلمة المرور وحاول مجدداً."
                                    }
                                deletingAccount = false
                            }
                        }
                    ) { Text(if (deletingAccount) "جارٍ حذف الحساب..." else "تأكيد الحذف", color = Color(0xFFFF6B78)) }
                },
                dismissButton = {
                    TextButton(
                        enabled = !deletingAccount,
                        onClick = {
                            showDeleteAccountDialog = false
                            deleteAccountPassword = ""
                            deleteAccountError = null
                        }
                    ) { Text("إلغاء") }
                }
            )
        }
        if (showPasswordDialog) {
            AlertDialog(
                onDismissRequest = {
                    if (!changingPassword) {
                        showPasswordDialog = false
                        passwordChangeError = null
                    }
                },
                title = { Text("تغيير كلمة المرور") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "اكتب كلمة المرور الحالية، ثم اختر كلمة جديدة لا تقل عن 8 أحرف.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = currentPasswordDraft,
                            onValueChange = { currentPasswordDraft = it.take(128) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("كلمة المرور الحالية") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            enabled = !changingPassword
                        )
                        OutlinedTextField(
                            value = newPasswordDraft,
                            onValueChange = { newPasswordDraft = it.take(128) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("كلمة المرور الجديدة") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            enabled = !changingPassword
                        )
                        OutlinedTextField(
                            value = confirmPasswordDraft,
                            onValueChange = { confirmPasswordDraft = it.take(128) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("تأكيد كلمة المرور الجديدة") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            enabled = !changingPassword
                        )
                        passwordChangeError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !changingPassword &&
                            currentPasswordDraft.isNotBlank() &&
                            newPasswordDraft.length in 8..128 &&
                            newPasswordDraft == confirmPasswordDraft,
                        onClick = {
                            if (changingPassword) return@TextButton
                            changingPassword = true
                            passwordChangeError = null
                            profileScope.launch {
                                profileRequest {
                                    api.changePassword(currentPasswordDraft, newPasswordDraft)
                                }.onSuccess {
                                    currentPasswordDraft = ""
                                    newPasswordDraft = ""
                                    confirmPasswordDraft = ""
                                    showPasswordDialog = false
                                    passwordChangeError = null
                                }.onFailure {
                                    passwordChangeError = it.message ?: "تعذر تغيير كلمة المرور."
                                }
                                changingPassword = false
                            }
                        }
                    ) { Text(if (changingPassword) "جارٍ الحفظ..." else "حفظ كلمة المرور") }
                },
                dismissButton = {
                    TextButton(
                        enabled = !changingPassword,
                        onClick = {
                            showPasswordDialog = false
                            currentPasswordDraft = ""
                            newPasswordDraft = ""
                            confirmPasswordDraft = ""
                            passwordChangeError = null
                        }
                    ) { Text("إلغاء") }
                }
            )
        }
        if (showWallet) {
            val wallet = walletData?.optJSONObject("wallet")
            val giftOptions = listOf("rose" to "وردة • 10 عملات", "heart" to "قلب • 50 عملة", "star" to "نجمة • 100 عملة", "crown" to "تاج • 500 عملة")
            val giftCosts = mapOf("rose" to 10L, "heart" to 50L, "star" to 100L, "crown" to 500L)
            val selectedGiftCost = giftCosts[selectedGift] ?: 10L
            val availableGiftCoins = wallet?.optLong("coins_balance") ?: 0L
            val enoughGiftCoins = availableGiftCoins >= selectedGiftCost
            AlertDialog(
                onDismissRequest = { if (!sendingGift) showWallet = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Surface(
                            color = Color(0xFF173B43),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF36E8E3).copy(alpha = 0.55f))
                        ) {
                            Text("✦", color = Color(0xFF36E8E3), fontSize = 20.sp,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                        }
                        Column {
                            Text("AMIZOK WALLET", color = Color(0xFF65E6B8), fontSize = 9.sp, letterSpacing = 1.5.sp)
                            Text("محفظتي", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                modifier = Modifier.weight(1f),
                                color = Color(0xFF12343A),
                                shape = RoundedCornerShape(16.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C7375))
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("رصيد الهدايا", color = Color(0xFFB5D8D7), fontSize = 10.sp)
                                    Text((wallet?.optLong("coins_balance") ?: 0L).toString(),
                                        color = Color(0xFF36E8E3), fontWeight = FontWeight.Black, fontSize = 21.sp)
                                    Text("عملة", color = Color(0xFFB5D8D7), fontSize = 9.sp)
                                }
                            }
                            Surface(
                                modifier = Modifier.weight(1f),
                                color = Color(0xFF1C2937),
                                shape = RoundedCornerShape(16.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF40596C))
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("أرباح المنشئ المسجلة", color = Color(0xFFB5C5D1), fontSize = 10.sp)
                                    Text((wallet?.optLong("creator_earnings_coins") ?: 0L).toString(),
                                        color = Color.White, fontWeight = FontWeight.Black, fontSize = 21.sp)
                                    Text("عملة", color = Color(0xFFB5C5D1), fontSize = 9.sp)
                                }
                            }
                        }
                        Surface(
                            color = Color(0xFF242B2D),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF5D563C))
                        ) {
                            Text("هذه أرصدة داخلية تجريبية. الشحن والسحب النقدي غير مفعّلين قبل ربط مزود دفع موثوق.",
                                color = Color(0xFFFFD28A), fontSize = 10.sp,
                                modifier = Modifier.padding(10.dp))
                        }
                        Divider(color = Color(0xFF294553))
                        Text("إرسال هدية", color = Color.White, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = giftRecipient,
                            onValueChange = { giftRecipient = it.trim().trimStart('@').take(30) },
                            label = { Text("اسم حساب المستلم") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        giftOptions.forEach { (code,label) ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                RadioButton(selected = selectedGift == code, onClick = { selectedGift = code })
                                Text(label, color = Color.White, modifier = Modifier.clickable { selectedGift = code })
                            }
                        }
                        if (!enoughGiftCoins) {
                            Text("رصيدك غير كافٍ لهذه الهدية. تحتاج $selectedGiftCost عملة، ورصيدك $availableGiftCoins.",
                                color = Color(0xFFFFC66D), fontSize = 11.sp)
                        }
                        if (giftRecipient.equals(currentHandle, ignoreCase = true) && giftRecipient.isNotBlank()) {
                            Text("ما تكدر ترسل هدية لنفس حسابك.", color = Color(0xFFFF8995), fontSize = 11.sp)
                        }
                        walletError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("سجل الهدايا", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showAllWalletTransactions = !showAllWalletTransactions }) {
                                Text(if (showAllWalletTransactions) "عرض أقل" else "كل العمليات")
                            }
                        }
                        val transactions = walletData?.optJSONArray("transactions") ?: JSONArray()
                        val visibleTransactionCount = if (showAllWalletTransactions) transactions.length() else minOf(transactions.length(), 8)
                        if (transactions.length() == 0) Text("لا توجد هدايا بعد.", color = Color.LightGray, fontSize = 12.sp)
                        else {
                            Text("يعرض $visibleTransactionCount من ${transactions.length()} عملية محفوظة.", color = Color(0xFFAAAAAA), fontSize = 10.sp)
                            Column(Modifier.heightIn(max = if (showAllWalletTransactions) 260.dp else 120.dp).verticalScroll(rememberScrollState())) {
                                (0 until visibleTransactionCount).forEach { index ->
                                    val tx = transactions.optJSONObject(index) ?: JSONObject()
                                    val sent = tx.optString("direction") == "sent"
                                    Surface(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        color = Color(0xFF121D27),
                                        shape = RoundedCornerShape(13.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263B49))
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                                        ) {
                                            Surface(
                                                color = if (sent) Color(0xFF382331) else Color(0xFF173B35),
                                                shape = CircleShape
                                            ) {
                                                Text(if (sent) "↗" else "↙",
                                                    color = if (sent) Color(0xFFFF8298) else Color(0xFF65E6B8),
                                                    fontSize = 15.sp, modifier = Modifier.padding(8.dp))
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    (if (sent) "أرسلت إلى @" + tx.optString("recipient_handle") else "استلمت من @" + tx.optString("sender_handle")),
                                                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                                )
                                                Text(tx.optString("gift_code").uppercase() + " • " + tx.optString("created_at"),
                                                    color = Color(0xFF91A4B1), fontSize = 9.sp)
                                            }
                                            Text(tx.optLong("coins").toString(),
                                                color = if (sent) Color(0xFFFF8298) else Color(0xFF65E6B8),
                                                fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                        if (showAllWalletTransactions && walletData?.optBoolean("hasMore") == true) {
                            TextButton(
                                enabled = !loadingMoreWalletTransactions,
                                onClick = {
                                    profileScope.launch {
                                        val cursor = walletData?.optJSONObject("nextCursor")
                                        val beforeCreatedAt = cursor?.optString("createdAt").orEmpty()
                                        val beforeId = cursor?.optString("id").orEmpty()
                                        if (beforeCreatedAt.isNotBlank() && beforeId.isNotBlank() && !loadingMoreWalletTransactions) {
                                            loadingMoreWalletTransactions = true
                                            walletError = null
                                            try {
                                                val page = api.wallet(beforeCreatedAt, beforeId)
                                                val merged = JSONArray()
                                                val uniqueTransactions = LinkedHashMap<String, JSONObject>()
                                                val existing = walletData?.optJSONArray("transactions") ?: JSONArray()
                                                val incoming = page.optJSONArray("transactions") ?: JSONArray()
                                                fun addUniqueTransactions(rows: JSONArray) {
                                                    for (i in 0 until rows.length()) {
                                                        val tx = rows.optJSONObject(i) ?: continue
                                                        val id = tx.optString("id")
                                                        val key = id.ifBlank {
                                                            listOf(
                                                                tx.optString("created_at"),
                                                                tx.optString("direction"),
                                                                tx.optString("gift_code"),
                                                                tx.optString("sender_handle"),
                                                                tx.optString("recipient_handle")
                                                            ).joinToString("|")
                                                        }
                                                        uniqueTransactions.put(key, tx)
                                                    }
                                                }
                                                addUniqueTransactions(existing)
                                                addUniqueTransactions(incoming)
                                                uniqueTransactions.values.forEach { merged.put(it) }
                                                page.put("transactions", merged)
                                                walletData = page
                                            } catch (failure: kotlinx.coroutines.CancellationException) {
                                                throw failure
                                            } catch (error: Exception) {
                                                walletError = error.message ?: "تعذر تحميل المزيد من العمليات."
                                            } finally {
                                                loadingMoreWalletTransactions = false
                                            }
                                        }
                                    }
                                }
                            ) {
                                Text(if (loadingMoreWalletTransactions) "جارٍ تحميل المزيد..." else "تحميل عمليات أقدم")
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !sendingGift && giftRecipient.isNotBlank() && enoughGiftCoins && !giftRecipient.equals(currentHandle, ignoreCase = true),
                        onClick = {
                            profileScope.launch {
                                sendingGift = true
                                walletError = null
                                try {
                                    // Keep the same request ID if the server accepted the gift
                                    // but the response was lost or the app process was restarted.
                                    val giftRequestId = api.giftIdempotencyKey(giftRecipient,selectedGift)
                                    api.sendGift(giftRecipient,selectedGift,giftRequestId)
                                    // Keep the same idempotency key until the wallet refresh also succeeds.
                                    // If refresh fails, retrying the dialog must return the original gift,
                                    // not debit the sender a second time with a newly generated key.
                                    walletData = api.wallet()
                                    api.clearGiftIdempotencyKey(giftRecipient,selectedGift,giftRequestId)
                                    walletError = null
                                    giftRecipient = ""
                                } catch (failure: kotlinx.coroutines.CancellationException) {
                                    throw failure
                                } catch (failure: Exception) {
                                    walletError = failure.message ?: "تعذر إرسال الهدية."
                                } finally {
                                    sendingGift = false
                                }
                            }
                        }
                    ) { Text(if (sendingGift) "جارٍ الإرسال..." else if (!enoughGiftCoins) "الرصيد غير كافٍ" else if (giftRecipient.equals(currentHandle, ignoreCase = true)) "اختر حساباً آخر" else "إرسال الهدية") }
                },
                dismissButton = { TextButton(onClick = { showWallet = false }) { Text("إغلاق") } }
            )
        }
        if (showHistory) {
            AlertDialog(
                onDismissRequest = { showHistory = false },
                title = { Text("سجل المشاهدة") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        historyError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        if (historyVideos.isEmpty()) {
                        Text("ما عندك فيديوهات بسجل المشاهدة حالياً.")
                    } else {
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(historyVideos, key = { it.id }) { item ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.caption.ifBlank { "فيديو بدون وصف" }, color = Color.White, fontWeight = FontWeight.Medium)
                                        Text("${item.creator}  ${item.handle}", color = Color.LightGray, fontSize = 11.sp)
                                    }
                                    TextButton(
                                        enabled = item.id !in removingHistoryIds,
                                        onClick = {
                                            if (item.id in removingHistoryIds) return@TextButton
                                            removingHistoryIds.add(item.id)
                                            historyError = null
                                            profileScope.launch {
                                                try {
                                                    api.removeHistoryVideo(item.id)
                                                    historyVideos = historyVideos.filterNot { it.id == item.id }
                                                } catch (failure: kotlinx.coroutines.CancellationException) {
                                                    throw failure
                                                } catch (error: Exception) {
                                                    historyError = error.message ?: "تعذر حذف الفيديو من سجل المشاهدة."
                                                } finally {
                                                    removingHistoryIds.remove(item.id)
                                                }
                                            }
                                        }
                                    ) { Text(if (item.id in removingHistoryIds) "جارٍ..." else "إزالة", color = Color(0xFFFF7188), fontSize = 11.sp) }
                                }
                                Divider(color = Color(0xFF30323D))
                            }
                        }
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showClearHistoryConfirm = true }) { Text("مسح السجل", color = Color(0xFFFF7188)) }
                        TextButton(onClick = { showHistory = false }) { Text("إغلاق") }
                    }
                }
            )
        }
        if (showClearHistoryConfirm) {
            AlertDialog(
                onDismissRequest = { showClearHistoryConfirm = false },
                title = { Text("مسح سجل المشاهدة؟") },
                text = { Text("سيتم حذف سجل المشاهدة من حسابك فقط.") },
                confirmButton = {
                    TextButton(enabled = !clearingHistory, onClick = {
                        if (clearingHistory) return@TextButton
                        clearingHistory = true
                        historyError = null
                        profileScope.launch {
                            try {
                                api.clearHistory()
                                historyVideos = emptyList()
                                showClearHistoryConfirm = false
                            } catch (error: Exception) {
                                historyError = error.message ?: "تعذر مسح سجل المشاهدة."
                            } finally {
                                clearingHistory = false
                            }
                        }
                    }) { Text(if (clearingHistory) "جارٍ المسح..." else "مسح") }
                },
                dismissButton = { TextButton(onClick = { showClearHistoryConfirm = false }) { Text("إلغاء") } }
            )
        }
        if (showVisitors) {
            AlertDialog(
                onDismissRequest = { showVisitors = false },
                title = { Text("زوار ملفك الشخصي") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        visitorError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (visitorRows.isEmpty() && visitorError == null) {
                            Text("ماكو زوار مسجلين حالياً.", color = Color.LightGray)
                        } else {
                            visitorRows.forEach { visitor ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                                    Text(visitor.optString("display_name"), color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("@"+visitor.optString("handle"), color = Color(0xFF36E8E3), fontSize = 12.sp)
                                    Text("آخر زيارة: "+visitor.optString("last_visit"), color = Color.LightGray, fontSize = 10.sp)
                                }
                                Divider(color = Color.DarkGray)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showVisitors = false }) { Text("إغلاق") } }
            )
        }
        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = Color(0xFF263642))
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AmizokBrandMark(Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("AMIZOK", color = Color(0xFFB9CAD5), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        }
        Text(
            "© 2026 AMIZOK • جميع الحقوق محفوظة",
            color = Color(0xFF70818D),
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}


@Composable
private fun ProfileCount(number: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xFF14212C),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .heightIn(min = 66.dp)
            .border(1.dp, Color(0xFF2A414F), RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(number, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            Text(label, color = Color(0xFF9CB2C1), fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AuthDialog(
    api: AmizokApiClient,
    context: Context,
    onDismiss: () -> Unit,
    onSuccess: (JSONObject) -> Unit
) {
    var registerMode by remember { mutableStateOf(false) }
    var identity by remember { mutableStateOf("") }
    var handle by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var googleStage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF090A10)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF09263A), Color(0xFF14212C), Color(0xFF090A10))
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { if (!busy) onDismiss() }, enabled = !busy) {
                            Text("إغلاق", color = Color.LightGray)
                        }
                        Text(
                            "AMIZOK",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.width(52.dp))
                    }

                    Spacer(Modifier.height(30.dp))
                    AmizokBrandMark(
                        Modifier.size(82.dp)
                            .border(2.dp, Color(0xFF36E8E3), RoundedCornerShape(18.dp))
                    )
                    Spacer(Modifier.height(22.dp))
                    Text(
                        if (registerMode) "انضم إلى عالم AMIZOK" else "مرحباً بعودتك",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (registerMode) "أنشئ حسابك وشارك فيديوهاتك مع الجميع" else "سجّل دخولك وتابع الفيديوهات التي تحبها",
                        color = Color(0xFFB8BAC6),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(26.dp))
                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                            color = Color(0xFF36E8E3),
                            trackColor = Color(0xFF29404E)
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF14212C), RoundedCornerShape(17.dp))
                            .border(1.dp, Color(0xFF294553), RoundedCornerShape(17.dp))
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("تسجيل الدخول", "إنشاء حساب").forEachIndexed { index, label ->
                            val selected = registerMode == (index == 1)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(
                                        if (selected) Color(0xFF36E8E3) else Color.Transparent,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable(enabled = !busy) {
                                        registerMode = index == 1
                                        error = null
                                    }
                                    .padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (selected) Color(0xFF052326) else Color(0xFFB5C5D1),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))
                    if (registerMode) {
                        AuthInput(handle, { handle = it.take(24) }, "اسم المستخدم")
                        Spacer(Modifier.height(12.dp))
                        AuthInput(displayName, { displayName = it }, "الاسم الظاهر")
                        Spacer(Modifier.height(12.dp))
                        AuthInput(email, { email = it }, "البريد الإلكتروني (اختياري)")
                    } else {
                        AuthInput(identity, { identity = it }, "اسم المستخدم أو البريد الإلكتروني")
                    }
                    Spacer(Modifier.height(12.dp))
                    AuthInput(password, { password = it }, "كلمة المرور", password = true)

                    error?.let {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF321D28),
                            shape = RoundedCornerShape(13.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF754052))
                        ) {
                            Text(it, color = Color(0xFFFFA1B2), fontSize = 12.sp,
                                modifier = Modifier.padding(11.dp), lineHeight = 18.sp)
                        }
                    }

                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    val result = if (registerMode) {
                                        api.register(handle, displayName.ifBlank { handle }, email, password)
                                    } else {
                                        api.login(identity, password)
                                    }
                                    onSuccess(result.optJSONObject("user") ?: JSONObject())
                                } catch (failure: Exception) {
                                    error = failure.message ?: "تعذر إكمال العملية."
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy && password.isNotBlank() &&
                            (if (registerMode) handle.trim().length in 2..24 else identity.isNotBlank()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF36E8E3))
                    ) {
                        Text(
                            if (busy) "يرجى الانتظار..." else if (registerMode) "إنشاء حساب جديد" else "تسجيل الدخول",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(20.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF343644))
                        Text("  أو  ", color = Color(0xFF9295A3), fontSize = 12.sp)
                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF343644))
                    }
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    if (!api.isConfigured || BuildConfig.AMIZOK_GOOGLE_WEB_CLIENT_ID.isBlank()) {
                                        throw IllegalStateException("تسجيل Google غير مهيأ على الخادم بعد.")
                                    }
                                    val activity = context.findActivity()
                                        ?: throw IllegalStateException("تعذر فتح نافذة اختيار حساب Google. أغلق صفحة التسجيل وافتحها مرة ثانية.")
                                    googleStage = "الاتصال بخادم AMIZOK"
                                    val nonce = withTimeout(15_000) { api.googleNonce() }
                                    googleStage = "تم الاتصال بالخادم؛ جاري فتح نافذة حسابات Google"
                                    // This is an explicit Google sign-in button, so use the
                                    // dedicated button-flow option rather than the bottom-sheet option.
                                    val googleOption = GetSignInWithGoogleOption.Builder(
                                        BuildConfig.AMIZOK_GOOGLE_WEB_CLIENT_ID
                                    )
                                        .setNonce(nonce)
                                        .build()
                                    val request = GetCredentialRequest.Builder()
                                        .addCredentialOption(googleOption)
                                        .build()
                                    // Keep the foreground Activity context current while Credential Manager
                                    // launches Google Play services UI (official Android guidance).
                                    val credentialManager = CredentialManager.create(activity)
                                    val credentialResult = withTimeout(45_000) {
                                        credentialManager.getCredential(activity, request)
                                    }
                                    googleStage = "تم اختيار الحساب؛ جاري التحقق منه"
                                    val credential = credentialResult.credential
                                    if (credential !is CustomCredential ||
                                        credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                    ) {
                                        throw IllegalStateException("لم يتم استلام بيانات حساب Google.")
                                    }
                                    val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                                    val response = api.loginWithGoogle(googleCredential.idToken, nonce)
                                    onSuccess(response.optJSONObject("user") ?: JSONObject())
                                } catch (failure: Exception) {
                                    val cause = failure.cause
                                    val detail = buildString {
                                        append(failure::class.java.simpleName)
                                        failure.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
                                        if (cause != null && cause !== failure) {
                                            append("\nالسبب الداخلي: ").append(cause::class.java.simpleName)
                                            cause.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
                                        }
                                    }
                                    error = "توقفت العملية عند: ${googleStage.ifBlank { "تهيئة Google" }}\n$detail"
                                } finally {
                                    busy = false
                                    googleStage = ""
                                }
                            }
                        },
                        enabled = !busy && api.isConfigured &&
                            BuildConfig.AMIZOK_GOOGLE_WEB_CLIENT_ID.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF777B8C))
                    ) {
                        Text("المتابعة باستخدام Google", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (busy && googleStage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(googleStage, color = Color(0xFFFFC66D), fontSize = 12.sp, lineHeight = 18.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "اختر حساب Google الموجود على جهازك، أو أضف حساباً جديداً.",
                        color = Color(0xFF9295A3),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(
                        "بمتابعتك، أنت تستخدم مجتمع AMIZOK بأمان واحترام.",
                        color = Color(0xFF747887),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = Color(0xFF36E8E3),
            unfocusedBorderColor = Color(0xFF414451),
            focusedLabelColor = Color(0xFFFF7188),
            unfocusedLabelColor = Color(0xFFB8BAC6),
            cursorColor = Color(0xFF36E8E3)
        ),
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun CommentsDialog(
    video: VideoItem,
    api: AmizokApiClient,
    onNeedAuth: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var myHandle by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<JSONObject?>(null) }
    var newestFirst by remember { mutableStateOf(false) }
    val comments = remember(video.id) { mutableStateListOf<JSONObject>() }
    val scope = rememberCoroutineScope()
    val remoteVideo = api.isConfigured && video.id.toLongOrNull() == null && !video.id.startsWith("local-")

    suspend fun refreshComments() {
        val rows = api.comments(video.id)
        comments.clear()
        for (index in 0 until rows.length()) {
            rows.optJSONObject(index)?.let { comments.add(JSONObject(it.toString())) }
        }
    }

    LaunchedEffect(video.id, remoteVideo) {
        if (remoteVideo) {
            try {
                if (api.isSignedIn) {
                    myHandle = api.currentUser().optJSONObject("user")?.optString("handle").orEmpty()
                }
                refreshComments()
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                error = failure.message ?: "تعذر تحميل التعليقات."
            }
        } else {
            comments.add(JSONObject().put("handle","متابع").put("body","فيديو جميل 🔥"))
            comments.add(JSONObject().put("handle","صديق").put("body","استمر بالتوفيق ❤️"))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = Color(0xFF0C141D),
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.84f).padding(top = 18.dp)
                .border(1.dp, Color(0x553F5968), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
        ) {
            Column(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xFF142431), Color(0xFF0C141D))))
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(38.dp).height(4.dp).background(Color(0xFF59636B), RoundedCornerShape(8.dp)))
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
                    Spacer(Modifier.width(42.dp))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("التعليقات (${comments.size})", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                        Text("تعليقات الفيديو", color = Color(0xFF92939C), fontSize = 10.sp)
                    }
                    Text("×", color = Color.White, fontSize = 27.sp,
                        modifier = Modifier.width(42.dp).clickable { onDismiss() })
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(false to "Top", true to "Newest").forEach { (newest, label) ->
                        Surface(
                            onClick = { newestFirst = newest },
                            color = if (newestFirst == newest) Color(0xFF173B43) else Color(0xFF14212C),
                            shape = RoundedCornerShape(18.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp, if (newestFirst == newest) Color(0xFF36E8E3) else Color(0xFF2A414F)
                            )
                        ) {
                            Text(label, color = Color.White, fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("${comments.size}", color = Color(0xFF9BAAB4), fontSize = 10.sp)
                }
                LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    val orderedComments = if (newestFirst) comments.sortedByDescending { it.optString("created_at") } else comments.toList()
                    items(orderedComments, key = { it.optString("id", it.optString("handle") + it.optString("body")) }) { comment ->
                        val parentId = comment.optString("parent_id")
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(start = if (parentId.isNotBlank() && parentId != "null") 30.dp else 0.dp,
                                    top = 10.dp, bottom = 10.dp)
                                .padding(horizontal = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Box(Modifier.size(36.dp).background(Color(0xFF173B43), CircleShape)
                                    .border(1.dp, Color(0xFF36E8E3).copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
                                    Text(comment.optString("handle").take(1).uppercase().ifBlank { "A" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("@${comment.optString("handle")}", color = Color(0xFF36E8E3), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        if (comment.optString("handle") == video.handle.removePrefix("@")) {
                                            Surface(color = Color(0xFF173B43), shape = RoundedCornerShape(6.dp)) {
                                                Text("المنشئ", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                            }
                                        }
                                    }
                                    Text(comment.optString("body"), color = Color.White, modifier = Modifier.padding(top = 3.dp), fontSize = 13.sp)
                                }
                                Text("♡", color = Color(0xFFFF426F), fontSize = 19.sp)
                            }
                            if (remoteVideo && comment.optString("id").isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { replyTo = comment }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                        Text("رد", color = Color.LightGray, fontSize = 11.sp)
                                    }
                                    val commentOwner = comment.optString("handle")
                                    val videoOwner = video.handle.removePrefix("@")
                                    if (myHandle.isNotBlank() && (commentOwner == myHandle || videoOwner == myHandle)) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    api.deleteComment(video.id, comment.optString("id"))
                                                    refreshComments()
                                                    if (replyTo?.optString("id") == comment.optString("id")) replyTo = null
                                                }.onFailure { error = it.message ?: "تعذر حذف التعليق." }
                                            }
                                        }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                            Text("حذف", color = MaterialTheme.colorScheme.error, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                replyTo?.let { target ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("الرد على @${target.optString("handle")}", color = Color(0xFFFF8298), modifier = Modifier.weight(1f), fontSize = 12.sp)
                        TextButton(onClick = { replyTo = null }) { Text("إلغاء") }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    listOf("😂", "😍", "🔥", "👏", "🙏", "❤️", "😮", "🍕").forEach { emoji ->
                        Text(
                            emoji,
                            fontSize = 23.sp,
                            modifier = Modifier.clickable { draft = (draft + emoji).take(1000) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it.take(1000) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(if (replyTo == null) "أضف تعليقاً..." else "اكتب رداً...") },
                        singleLine = true
                    )
                    IconButton(onClick = {
                        if (draft.isNotBlank()) {
                            val message = draft.trim()
                            if (remoteVideo && !api.isSignedIn) {
                                onNeedAuth()
                            } else if (remoteVideo) {
                                scope.launch {
                                    runCatching {
                                        api.addComment(video.id, message, replyTo?.optString("id"))
                                        refreshComments()
                                        draft = ""
                                        replyTo = null
                                    }.onFailure { error = it.message ?: "تعذر إرسال التعليق." }
                                }
                            } else {
                                comments.add(JSONObject().put("handle","أنت").put("body",message).put("parent_id",replyTo?.optString("id") ?: ""))
                                draft = ""
                                replyTo = null
                            }
                        }
                    }) {
                        Icon(Icons.Default.Send, null, tint = Color(0xFFFF426F))
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("إغلاق") }
            }
        }
    }
}

private fun shareVideo(context: android.content.Context, video: VideoItem) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "${video.caption}\n${video.handle}\nAMIZOK")
    }
    context.startActivity(Intent.createChooser(sendIntent, "مشاركة الفيديو"))
}

