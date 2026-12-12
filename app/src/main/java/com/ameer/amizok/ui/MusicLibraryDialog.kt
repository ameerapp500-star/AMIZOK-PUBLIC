package com.ameer.amizok.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.ameer.amizok.data.AmizokApiClient
import com.ameer.amizok.data.AmizokSound
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MusicLibraryDialog(
    api: AmizokApiClient,
    onDismiss: () -> Unit,
    onSoundSelected: (Uri, String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { ExoPlayer.Builder(context).build() }
    var query by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var sounds by remember { mutableStateOf(emptyList<AmizokSound>()) }
    var loading by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var choosingId by remember { mutableStateOf<String?>(null) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var rightsConfirmed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    suspend fun refresh() {
        loading = true
        runCatching { api.searchSounds(query.trim()) }
            .onSuccess { sounds = it; message = null }
            .onFailure { message = it.message ?: "تعذر تحميل مكتبة الأصوات." }
        loading = false
    }

    LaunchedEffect(query) {
        delay(300)
        refresh()
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                uploading = true
                runCatching { api.uploadSound(uri, title.trim()) }
                    .onSuccess {
                        message = "تمت إضافة الصوت إلى مكتبة AMIZOK."
                        title = ""
                        rightsConfirmed = false
                        refresh()
                    }
                    .onFailure { message = it.message ?: "تعذرت إضافة الصوت." }
                uploading = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مكتبة موسيقى AMIZOK") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("ابحث عن أغنية أو صوت") },
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("موسيقى مرخصة وأصوات AMIZOK", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                Text(
                    "المكتبة الحالية تضم مقاطع موسيقية CC BY 3.0 وأصواتاً أصلية من المنشئين. يضيف التطبيق النسب إلى وصف الفيديو؛ احتفظ به عند المشاركة خارج AMIZOK. الأغاني التجارية المعروفة تحتاج ترخيصاً منفصلاً.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (sounds.isEmpty() && !loading) {
                    Text(
                        "لا توجد أصوات مطابقة حالياً. يمكنك إضافة صوت أصلي تملك حقوق استخدامه.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(sounds, key = { it.id }) { sound ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                if (playingId == sound.id) {
                                    player.pause()
                                    playingId = null
                                } else {
                                    player.setMediaItem(MediaItem.fromUri(api.soundMediaUrl(sound.id)))
                                    player.prepare()
                                    player.play()
                                    playingId = sound.id
                                }
                            }) {
                                Icon(
                                    if (playingId == sound.id) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = "معاينة"
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(sound.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(sound.creator, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                listOfNotNull(sound.genre, sound.mood).filter { it.isNotBlank() }.joinToString(" • ").takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Text(
                                    sound.licenseName ?: "تأكيد حقوق من المنشئ (غير مدقق)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                                sound.attributionText?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                }
                                if (sound.sourcePageUrl != null || sound.licenseUrl != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        sound.sourcePageUrl?.let { url ->
                                            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) {
                                                Text("المصدر")
                                            }
                                        }
                                        sound.licenseUrl?.let { url ->
                                            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) {
                                                Text("الترخيص")
                                            }
                                        }
                                    }
                                }
                            }
                            TextButton(
                                enabled = choosingId == null,
                                onClick = {
                                    scope.launch {
                                        choosingId = sound.id
                                        runCatching { api.downloadSound(sound.id) }
                                            .onSuccess { file ->
                                                player.pause()
                                                onSoundSelected(Uri.fromFile(file), sound.id, sound.title)
                                            }
                                            .onFailure { message = it.message ?: "تعذر تجهيز الصوت." }
                                        choosingId = null
                                    }
                                }
                            ) {
                                if (choosingId == sound.id) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Text("استخدم")
                            }
                        }
                        HorizontalDivider()
                    }
                }
                HorizontalDivider()
                Text("إضافة صوت إلى مكتبة AMIZOK", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("اسم الصوت") },
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = rightsConfirmed, onCheckedChange = { rightsConfirmed = it })
                    Text(
                        "أؤكد أنني أملك الصوت أو أملك ترخيصاً يسمح بمشاركته.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = {
                        uploadPicker.launch(arrayOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/ogg", "audio/wav", "audio/x-wav"))
                    },
                    enabled = !uploading && title.isNotBlank() && rightsConfirmed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (uploading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("إضافة الصوت من الهاتف")
                }
                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}
