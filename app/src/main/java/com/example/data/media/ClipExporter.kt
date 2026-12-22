package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.data.local.ClipAspectRatio
import com.example.data.local.ExportQuality
import com.example.data.local.ScreenFitMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "ClipExporter"

data class ClipExportResult(
    val outputUri: String,
    val displayPath: String,
    val appliedQualityLabel: String,
    val widthPx: Int,
    val heightPx: Int,
    val note: String? = null
)

object ClipExporter {

    @OptIn(UnstableApi::class)
    suspend fun exportTrimmedClip(
        context: Context,
        sourceUri: Uri,
        clipTitle: String,
        startSeconds: Int,
        endSeconds: Int,
        aspectRatio: ClipAspectRatio,
        fitMode: ScreenFitMode,
        quality: ExportQuality,
        onProgress: (Float) -> Unit
    ): ClipExportResult {
        val safeName = clipTitle
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "clipforge_clip" }

        val attemptOrder = buildList {
            add(quality)
            if (quality == ExportQuality.QUALITY_4K) {
                add(ExportQuality.QUALITY_2K)
                add(ExportQuality.QUALITY_1080P)
            } else if (quality == ExportQuality.QUALITY_2K) {
                add(ExportQuality.QUALITY_1080P)
            }
        }

        var lastError: Exception? = null
        for ((index, attemptQuality) in attemptOrder.withIndex()) {
            val (widthPx, heightPx) = aspectRatio.resolutionFor(attemptQuality)
            val fileName = "${safeName}_${attemptQuality.shortLabel}_${System.currentTimeMillis()}.mp4"
            val cacheOut = File(context.cacheDir, "exports/$fileName").apply {
                parentFile?.mkdirs()
                if (exists()) delete()
            }

            try {
                runTransformerAttempt(
                    context = context,
                    sourceUri = sourceUri,
                    outputFile = cacheOut,
                    startSeconds = startSeconds,
                    endSeconds = endSeconds,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    fitMode = fitMode,
                    bitrateBps = attemptQuality.bitrateBps,
                    onProgress = onProgress
                )

                onProgress(0.99f)
                val (outputUri, displayPath) = persistToMovies(context, cacheOut, fileName)
                delay(120)
                onProgress(1f)

                val fallbackNote = if (index > 0) {
                    "Exported at ${attemptQuality.label} (${widthPx}×${heightPx}) — highest resolution supported by this device encoder."
                } else null

                return ClipExportResult(
                    outputUri = outputUri,
                    displayPath = displayPath,
                    appliedQualityLabel = "${attemptQuality.label} (${widthPx}×${heightPx})",
                    widthPx = widthPx,
                    heightPx = heightPx,
                    note = fallbackNote
                )
            } catch (e: Exception) {
                lastError = e
                cacheOut.delete()
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(
                    TAG,
                    "Export attempt at ${attemptQuality.label} (${widthPx}×${heightPx}) failed; checking fallback",
                    e
                )
            }
        }

        throw lastError ?: IllegalStateException("Could not export this video clip on your device.")
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformerAttempt(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        startSeconds: Int,
        endSeconds: Int,
        widthPx: Int,
        heightPx: Int,
        fitMode: ScreenFitMode,
        bitrateBps: Int,
        onProgress: (Float) -> Unit
    ): File {
        val startMs = startSeconds.coerceAtLeast(0) * 1000L
        val endMs = endSeconds.coerceAtLeast(startSeconds + 1) * 1000L

        val clippingConfig = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .setClippingConfiguration(clippingConfig)
            .build()

        val layoutMode = when (fitMode) {
            ScreenFitMode.FILL_CROP -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            ScreenFitMode.SCREEN_FIT -> Presentation.LAYOUT_SCALE_TO_FIT
        }
        val videoEffects: List<Effect> = listOf(
            Presentation.createForWidthAndHeight(widthPx, heightPx, layoutMode)
        )

        val editedItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(bitrateBps)
                    .build()
            )
            .setEnableFallback(true)
            .build()

        val mainHandler = Handler(Looper.getMainLooper())
        var activeTransformer: Transformer? = null

        return suspendCancellableCoroutine { continuation ->
            mainHandler.post {
                try {
                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) {
                                continuation.resume(outputFile)
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            Log.e(TAG, "Export error at ${widthPx}x${heightPx}", exportException)
                            if (continuation.isActive) {
                                continuation.resumeWithException(exportException)
                            }
                        }
                    }

                    val transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setEncoderFactory(encoderFactory)
                        .addListener(listener)
                        .build()
                    activeTransformer = transformer
                    transformer.start(editedItem, outputFile.absolutePath)

                    val progressHolder = ProgressHolder()
                    val pollRunnable = object : Runnable {
                        override fun run() {
                            if (!continuation.isActive) return
                            try {
                                val state = transformer.getProgress(progressHolder)
                                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                    onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.98f))
                                }
                            } catch (_: Exception) {
                            }
                            mainHandler.postDelayed(this, 200L)
                        }
                    }
                    mainHandler.post(pollRunnable)
                } catch (e: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }
            }

            continuation.invokeOnCancellation {
                mainHandler.post {
                    try {
                        activeTransformer?.cancel()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private suspend fun persistToMovies(
        context: Context,
        tempFile: File,
        fileName: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ClipForge")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry for exported clip.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Could not open output stream for exported clip.")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                tempFile.delete()
                uri.toString() to "Movies/ClipForge/$fileName"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val moviesDir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                "ClipForge"
            ).apply { mkdirs() }
            val dest = File(moviesDir, fileName)
            tempFile.copyTo(dest, overwrite = true)
            tempFile.delete()
            Uri.fromFile(dest).toString() to dest.absolutePath
        }
    }
}
