package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Locale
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

data class TextExportResult(
    val outputUri: String,
    val displayPath: String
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

        // Read actual source duration so clipping bounds never exceed the real file duration.
        val actualDurationMs = readActualDurationMs(context, sourceUri)
        val safeStartMs = if (actualDurationMs != null && actualDurationMs > 1000L) {
            (startSeconds.coerceAtLeast(0) * 1000L).coerceAtMost(actualDurationMs - 1000L)
        } else {
            startSeconds.coerceAtLeast(0) * 1000L
        }
        val requestedEndMs = endSeconds.coerceAtLeast(startSeconds + 1) * 1000L
        val safeEndMs = if (actualDurationMs != null && actualDurationMs > safeStartMs + 500L) {
            requestedEndMs.coerceIn(safeStartMs + 500L, actualDurationMs)
        } else {
            requestedEndMs.coerceAtLeast(safeStartMs + 1000L)
        }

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
                    startMs = safeStartMs,
                    endMs = safeEndMs,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    fitMode = fitMode,
                    aspectRatio = aspectRatio,
                    bitrateBps = attemptQuality.bitrateBps,
                    applyPresentationEffect = true,
                    onProgress = onProgress
                )

                onProgress(0.99f)
                val (outputUri, displayPath) = persistVideoToMovies(context, cacheOut, fileName)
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
            } catch (e: CancellationException) {
                cacheOut.delete()
                throw e
            } catch (e: SecurityException) {
                cacheOut.delete()
                throw IllegalStateException(
                    "Video permission expired. Tap 'Attach Video File' to re-select it and export.",
                    e
                )
            } catch (e: Exception) {
                lastError = e
                cacheOut.delete()
                Log.w(
                    TAG,
                    "Export attempt at ${attemptQuality.label} (${widthPx}×${heightPx}) failed; trying next fallback",
                    e
                )
            }
        }

        // Final compatibility fallback: trim directly at original source resolution without re-scaling effects.
        val fallbackName = "${safeName}_original_${System.currentTimeMillis()}.mp4"
        val fallbackOut = File(context.cacheDir, "exports/$fallbackName").apply {
            parentFile?.mkdirs()
            if (exists()) delete()
        }
        return try {
            runTransformerAttempt(
                context = context,
                sourceUri = sourceUri,
                outputFile = fallbackOut,
                startMs = safeStartMs,
                endMs = safeEndMs,
                widthPx = 0,
                heightPx = 0,
                fitMode = fitMode,
                aspectRatio = aspectRatio,
                bitrateBps = 0,
                applyPresentationEffect = false,
                onProgress = onProgress
            )
            onProgress(0.99f)
            val (outputUri, displayPath) = persistVideoToMovies(context, fallbackOut, fallbackName)
            delay(120)
            onProgress(1f)
            ClipExportResult(
                outputUri = outputUri,
                displayPath = displayPath,
                appliedQualityLabel = "Original Quality",
                widthPx = 0,
                heightPx = 0,
                note = "Exported in original source resolution for maximum compatibility on this device."
            )
        } catch (e: CancellationException) {
            fallbackOut.delete()
            throw e
        } catch (e: Exception) {
            fallbackOut.delete()
            Log.e(TAG, "Final compatibility export failed", e)
            throw lastError ?: e
        }
    }

    suspend fun exportYouTubeClipPlan(
        context: Context,
        clipTitle: String,
        youtubeUrl: String,
        startSeconds: Int,
        endSeconds: Int,
        captionHook: String,
        captionText: String,
        highlightReason: String,
        sourceLabel: String = "YouTube"
    ): TextExportResult = withContext(Dispatchers.IO) {
        val safeName = clipTitle
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "clipforge_plan" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.txt"
        val content = buildString {
            appendLine("ClipForge Clip Plan ($sourceLabel)")
            appendLine("================================")
            appendLine("Title: $clipTitle")
            appendLine("Source ($sourceLabel): $youtubeUrl")
            appendLine("Clip Window: ${formatSrtTime(startSeconds)} -> ${formatSrtTime(endSeconds)}")
            appendLine("Duration: ${(endSeconds - startSeconds).coerceAtLeast(1)} seconds")
            appendLine()
            appendLine("Opening Hook:")
            appendLine(captionHook)
            appendLine()
            appendLine("Custom Caption:")
            appendLine(captionText)
            appendLine()
            appendLine("Segment Notes:")
            appendLine(highlightReason)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ClipForge")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not save clip plan to Downloads.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not open Downloads output stream.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                TextExportResult(
                    outputUri = uri.toString(),
                    displayPath = "Downloads/ClipForge/$fileName"
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "ClipForge"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            dest.writeText(content, Charsets.UTF_8)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("text/plain"), null)
            TextExportResult(
                outputUri = Uri.fromFile(dest).toString(),
                displayPath = dest.absolutePath
            )
        }
    }

    private fun readActualDurationMs(context: Context, uri: Uri): Long? {
        val ms = VideoMetadataHelper.readDurationMs(context, uri)
        return ms.takeIf { it > 0L }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformerAttempt(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        widthPx: Int,
        heightPx: Int,
        fitMode: ScreenFitMode,
        aspectRatio: ClipAspectRatio,
        bitrateBps: Int,
        applyPresentationEffect: Boolean,
        onProgress: (Float) -> Unit
    ): File {
        val clippingConfig = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .setClippingConfiguration(clippingConfig)
            .build()

        val editedItemBuilder = EditedMediaItem.Builder(mediaItem)
        if (applyPresentationEffect && widthPx > 0 && heightPx > 0) {
            val videoEffects: List<Effect> = if (
                fitMode == ScreenFitMode.DYNAMIC_SPLIT && aspectRatio != ClipAspectRatio.LANDSCAPE_16_9
            ) {
                listOf(
                    DynamicSplitScreenEffect(
                        targetWidth = widthPx,
                        targetHeight = heightPx,
                        targetAspectRatio = aspectRatio.ratio
                    )
                )
            } else {
                val layoutMode = when (fitMode) {
                    ScreenFitMode.SCREEN_FIT -> Presentation.LAYOUT_SCALE_TO_FIT
                    else -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                }
                listOf(Presentation.createForWidthAndHeight(widthPx, heightPx, layoutMode))
            }
            editedItemBuilder.setEffects(Effects(emptyList(), videoEffects))
        }
        val editedItem = editedItemBuilder.build()

        val encoderFactoryBuilder = DefaultEncoderFactory.Builder(context)
            .setEnableFallback(true)
        if (bitrateBps > 0) {
            encoderFactoryBuilder.setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(bitrateBps)
                    .build()
            )
        }
        val encoderFactory = encoderFactoryBuilder.build()

        val mainHandler = Handler(Looper.getMainLooper())
        var activeTransformer: Transformer? = null
        var pollRunnable: Runnable? = null

        return suspendCancellableCoroutine { continuation ->
            mainHandler.post {
                try {
                    val stopPolling = {
                        pollRunnable?.let { mainHandler.removeCallbacks(it) }
                        pollRunnable = null
                    }

                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            stopPolling()
                            if (continuation.isActive) {
                                continuation.resume(outputFile)
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            stopPolling()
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
                    val runnable = object : Runnable {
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
                    pollRunnable = runnable
                    mainHandler.post(runnable)
                } catch (e: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }
            }

            continuation.invokeOnCancellation {
                mainHandler.post {
                    pollRunnable?.let { mainHandler.removeCallbacks(it) }
                    pollRunnable = null
                    try {
                        activeTransformer?.cancel()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private suspend fun persistVideoToMovies(
        context: Context,
        tempFile: File,
        fileName: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            throw IllegalStateException("Exported video file was empty. Try another quality or video.")
        }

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
            MediaScannerConnection.scanFile(
                context,
                arrayOf(dest.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            Uri.fromFile(dest).toString() to dest.absolutePath
        }
    }

    private fun formatSrtTime(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val h = safe / 3600
        val m = (safe % 3600) / 60
        val s = safe % 60
        return String.format(Locale.US, "%02d:%02d:%02d,000", h, m, s)
    }
}
