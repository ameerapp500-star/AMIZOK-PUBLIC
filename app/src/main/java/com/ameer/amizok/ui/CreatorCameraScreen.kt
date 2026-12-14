package com.ameer.amizok.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.video.FileOutputOptions
import androidx.camera.view.video.AudioConfig
import androidx.camera.video.VideoRecordEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.File

@Composable
internal fun CreatorCameraScreen(
    onClose: () -> Unit,
    onVideoReady: (Uri) -> Unit,
    onGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var recording by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var gridEnabled by remember { mutableStateOf(false) }
    var filterEnabled by remember { mutableStateOf(false) }
    var selectedZoom by remember { mutableFloatStateOf(1f) }
    var selectedDurationSeconds by remember { mutableIntStateOf(60) }
    var recordingElapsedSeconds by remember { mutableIntStateOf(0) }
    var recordingHandle by remember { mutableStateOf<androidx.camera.video.Recording?>(null) }
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.VIDEO_CAPTURE)
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasPermission = grants[Manifest.permission.CAMERA] == true
        hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO] == true
        if (!hasPermission) error = "اسمح للتطبيق باستخدام الكاميرا حتى تقدر تصوّر."
        else if (!hasAudioPermission) error = "التصوير سيعمل بدون صوت لأن إذن المايكروفون غير مفعّل."
    }

    LaunchedEffect(recording, selectedDurationSeconds) {
        if (recording) {
            delay(selectedDurationSeconds * 1000L)
            if (recording && !stopping) {
                stopping = true
                recordingHandle?.stop()
            }
        }
    }

    LaunchedEffect(recording) {
        if (recording) {
            recordingElapsedSeconds = 0
            while (true) {
                delay(1000)
                recordingElapsedSeconds += 1
            }
        } else {
            recordingElapsedSeconds = 0
        }
    }

    DisposableEffect(controller, lifecycleOwner, hasPermission) {
        if (hasPermission) controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            recordingHandle?.stop()
            controller.unbind()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        this.controller = controller
                    }
                },
                update = { it.controller = controller },
                modifier = Modifier.fillMaxSize()
            )
            if (filterEnabled) {
                Box(Modifier.fillMaxSize().background(Color(0x22FF9B61)))
            }
            if (gridEnabled) {
                Canvas(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 36.dp)) {
                    val stroke = 1.dp.toPx()
                    for (column in 1..2) {
                        val x = size.width * column / 3f
                        drawLine(Color.White.copy(alpha = 0.42f), androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), stroke)
                    }
                    for (row in 1..2) {
                        val y = size.height * row / 3f
                        drawLine(Color.White.copy(alpha = 0.42f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), stroke)
                    }
                }
            }
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("نحتاج إذن الكاميرا", color = Color.White, fontSize = 20.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }) { Text("السماح بالكاميرا") }
            }
        }

        Row(
            Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp)
                .clip(CircleShape).background(Color(0xAA101923))
                .border(1.dp, Color(0x7736E8E3), CircleShape),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, enabled = !recording) {
                Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 12.dp)
                .clip(CircleShape).background(Color(0xAA101923))
                .border(1.dp, Color(0x7736E8E3), CircleShape),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                useFrontCamera = !useFrontCamera
                controller.cameraSelector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            }, enabled = hasPermission && !recording) {
                Icon(Icons.Default.FlipCameraAndroid, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        Image(
            painter = painterResource(com.ameer.amizok.R.drawable.amizok_logo),
            contentDescription = "شعار AMIZOK",
            contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)
                .size(42.dp).clip(RoundedCornerShape(12.dp))
                .border(1.dp, Color(0xFF25F4EE).copy(alpha = 0.7f), RoundedCornerShape(12.dp))
        )

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 10.dp, top = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                Modifier.background(
                    Brush.verticalGradient(listOf(Color(0xDD14212C), Color(0xAA080B10))),
                    RoundedCornerShape(22.dp)
                ).border(1.dp, Color(0x6636E8E3), RoundedCornerShape(22.dp))
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf(0.3f, 0.5f, 1f, 2f, 3f).forEach { zoom ->
                    val zoomLabel = if (zoom == 1f) "1x" else "${zoom}x"
                    Text(
                        zoomLabel,
                        color = if (selectedZoom == zoom) Color.White else Color(0xFFDDDDDD),
                        fontSize = 11.sp,
                        fontWeight = if (selectedZoom == zoom) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clip(CircleShape)
                            .background(if (selectedZoom == zoom) Color(0x5536E8E3) else Color.Transparent)
                            .clickable(enabled = hasPermission && !recording) {
                                selectedZoom = zoom
                                runCatching { controller.setZoomRatio(zoom) }
                            }.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
            CameraTool(Icons.Default.FlashOn, "فلاش", flashEnabled, enabled = hasPermission && !recording) {
                flashEnabled = !flashEnabled
                controller.enableTorch(flashEnabled)
            }
            CameraTool(Icons.Default.GridOn, "شبكة", gridEnabled, enabled = hasPermission && !recording) { gridEnabled = !gridEnabled }
            CameraTool(Icons.Default.FilterVintage, "فلتر", filterEnabled, enabled = hasPermission && !recording) { filterEnabled = !filterEnabled }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC080B10), Color(0xF20A1118)))
                )
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(15 to "15s", 60 to "60s", 180 to "3m").forEach { (seconds, label) ->
                    Surface(
                        onClick = { selectedDurationSeconds = seconds },
                        enabled = !recording,
                        color = if (selectedDurationSeconds == seconds) Color(0xFF36E8E3) else Color(0xAA101923),
                        shape = RoundedCornerShape(18.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selectedDurationSeconds == seconds) Color(0xFF9AFFFF) else Color(0x664B6574)
                        )
                    ) {
                        Text(
                            label,
                            color = if (selectedDurationSeconds == seconds) Color(0xFF052326) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (selectedDurationSeconds == seconds) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 17.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onGallery, enabled = !recording) {
                    Icon(Icons.Default.PhotoLibrary, "المعرض", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Box(
                    Modifier.size(82.dp)
                        .border(2.dp, if (recording) Color(0xFFFF5477) else Color(0xFF8EFFFF), CircleShape)
                        .padding(7.dp)
                        .background(
                            Brush.radialGradient(
                                if (recording) listOf(Color(0xFFFF8296), Color(0xFFE92750))
                                else listOf(Color(0xFF65FFF7), Color(0xFF0AB9C5))
                            ),
                            CircleShape
                        )
                        .clickable(enabled = hasPermission) {
                            if (recording) {
                                if (!stopping) {
                                    stopping = true
                                    recordingHandle?.stop()
                                }
                            } else {
                                val output = File(context.filesDir, "amizok-video-${System.currentTimeMillis()}.mp4")
                                val options = FileOutputOptions.Builder(output).build()
                                recording = true
                                error = null
                                recordingHandle = controller.startRecording(
                                    options,
                                    if (hasAudioPermission) AudioConfig.create(true) else AudioConfig.AUDIO_DISABLED,
                                    ContextCompat.getMainExecutor(context)
                                ) { event ->
                                    if (event is VideoRecordEvent.Finalize) {
                                        recording = false
                                        stopping = false
                                        recordingHandle = null
                                        if (!event.hasError() && output.exists() && output.length() > 0L) {
                                            onVideoReady(Uri.fromFile(output))
                                        } else {
                                            error = "تعذر حفظ الفيديو. جرّب مرة ثانية."
                                        }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (recording) Icon(Icons.Default.Stop, null, tint = Color.White, modifier = Modifier.size(34.dp))
                }
                IconButton(onClick = onClose, enabled = !recording) {
                    Text("✕", color = Color.White, fontSize = 22.sp)
                }
            }
            Spacer(Modifier.height(9.dp))
            if (recording || stopping) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp))
                        .background(Color(0xAA101923))
                        .border(1.dp, Color(0x66FF5477), RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Box(Modifier.size(7.dp).background(Color(0xFFFF5477), CircleShape))
                    val elapsedLabel = "%02d:%02d".format(recordingElapsedSeconds / 60, recordingElapsedSeconds % 60)
                    Text(
                        if (stopping) "جارٍ حفظ الفيديو..." else "$elapsedLabel  •  اضغط لإيقاف التسجيل",
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Text("اضغط للتسجيل", color = Color.White, fontSize = 12.sp)
            }
            error?.let { Text(it, color = Color(0xFFFF8995), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)) }
            Text("© 2026 AMIZOK • جميع الحقوق محفوظة", color = Color.White.copy(alpha = 0.62f), fontSize = 9.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun CameraTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick)
    ) {
        Surface(
            color = if (active) Color(0xCCFFFFFF) else Color(0x88000000),
            shape = CircleShape
        ) {
            Icon(
                icon,
                null,
                tint = (if (active) Color.Black else Color.White).copy(alpha = contentAlpha),
                modifier = Modifier.padding(10.dp).size(22.dp)
            )
        }
        Text(label, color = Color.White.copy(alpha = contentAlpha), fontSize = 10.sp)
    }
}
