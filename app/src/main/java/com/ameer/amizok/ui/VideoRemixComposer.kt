package com.ameer.amizok.ui

import android.content.Context
import android.net.Uri
import android.util.Size
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.StaticOverlaySettings
import androidx.media3.transformer.Transformer
import java.io.File

/**
 * Creates a local, user-authored remix. Stitch appends the user's clip after the source.
 * Duet composes the source and user's clip side by side; the user's audio is retained.
 */
@OptIn(UnstableApi::class)
internal fun exportVideoRemix(
    context: Context,
    sourceFile: File,
    creatorClip: Uri,
    mode: String,
    outputFile: File,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
) {
    require(mode == "duet" || mode == "stitch") { "نوع إعادة المزج غير معروف." }

    val sourceItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(sourceFile))).build()
    val creatorItem = EditedMediaItem.Builder(MediaItem.fromUri(creatorClip)).build()

    val composition = if (mode == "stitch") {
        val sequence = EditedMediaItemSequence.withAudioAndVideoFrom(listOf(sourceItem, creatorItem))
        Composition.Builder(listOf(sequence)).build()
    } else {
        val sourceSequence = EditedMediaItemSequence.withVideoFrom(listOf(sourceItem))
        val creatorSequence = EditedMediaItemSequence.withAudioAndVideoFrom(listOf(creatorItem))
        val layout = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size {
                val width = inputSizes.maxOfOrNull { it.width } ?: 720
                val height = (inputSizes.maxOfOrNull { it.height } ?: 1280) / 2
                return Size(width.coerceAtLeast(2), height.coerceAtLeast(2))
            }

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val horizontalAnchor = if (inputId == 0) -0.5f else 0.5f
                return StaticOverlaySettings.Builder()
                    .setScale(0.5f, 0.5f)
                    .setOverlayFrameAnchor(0f, 0f)
                    .setBackgroundFrameAnchor(horizontalAnchor, 0f)
                    .build()
            }
        }
        Composition.Builder(listOf(sourceSequence, creatorSequence))
            .setVideoCompositorSettings(layout)
            .build()
    }

    val transformer = Transformer.Builder(context)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (outputFile.exists() && outputFile.length() > 0L) onCompleted()
                else onError("ملف إعادة المزج لم يُنشأ بشكل صحيح.")
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                onError(exportException.message ?: "تعذر دمج مقاطع الفيديو.")
            }
        })
        .build()

    transformer.start(composition, outputFile.absolutePath)
}
