package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "VideoMetadataHelper"

data class LocalVideoInfo(
    val uri: String,
    val displayName: String,
    val durationSeconds: Int,
    val width: Int,
    val height: Int,
    val thumbnailPath: String?
)

data class SampledKeyframe(
    val timestampSeconds: Int,
    val bitmap: Bitmap
)

object VideoMetadataHelper {

    /**
     * Multi-strategy duration lookup so long Photo Picker / DocumentsProvider / HEVC videos
     * never silently fall back to 0s or 15s:
     * 1) MediaMetadataRetriever(context, uri)
     * 2) MediaMetadataRetriever(fileDescriptor)
     * 3) MediaStore.MediaColumns.DURATION query
     * 4) MediaExtractor KEY_DURATION track probe
     */
    fun readDurationMs(context: Context, uri: Uri): Long {
        // Strategy 1: Retriever via URI
        run {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                if (ms > 0L) return ms
            } catch (e: Exception) {
                Log.w(TAG, "MMR URI duration lookup failed for $uri", e)
            } finally {
                safeRelease(retriever)
            }
        }

        // Strategy 2: Retriever via ParcelFileDescriptor (reliable for Scoped Storage / Photo Picker URIs)
        run {
            val retriever = MediaMetadataRetriever()
            try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    retriever.setDataSource(pfd.fileDescriptor)
                    val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    if (ms > 0L) return ms
                }
            } catch (e: Exception) {
                Log.w(TAG, "MMR FD duration lookup failed for $uri", e)
            } finally {
                safeRelease(retriever)
            }
        }

        // Strategy 3: ContentResolver MediaStore DURATION column
        run {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.DURATION),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val ms = cursor.getLong(0)
                        if (ms > 0L) return ms
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore DURATION query failed for $uri", e)
            }
        }

        // Strategy 4: MediaExtractor track duration probe
        run {
            val extractor = MediaExtractor()
            try {
                val set = try {
                    extractor.setDataSource(context, uri, null)
                    true
                } catch (_: Exception) {
                    false
                }
                if (!set) {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        extractor.setDataSource(pfd.fileDescriptor)
                    }
                }
                var maxDurationUs = 0L
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        val durUs = format.getLong(MediaFormat.KEY_DURATION)
                        if (durUs > maxDurationUs) maxDurationUs = durUs
                    }
                }
                if (maxDurationUs > 0L) return maxDurationUs / 1000L
            } catch (e: Exception) {
                Log.w(TAG, "MediaExtractor duration probe failed for $uri", e)
            } finally {
                try {
                    extractor.release()
                } catch (_: Exception) {
                }
            }
        }

        return 0L
    }

    suspend fun inspectVideo(context: Context, uri: Uri): LocalVideoInfo = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(context, uri)
        val durationMs = readDurationMs(context, uri)
        val durationSeconds = (durationMs / 1000L).toInt().coerceAtLeast(0)
        var width = 0
        var height = 0
        var thumbnailPath: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            val loaded = setRetrieverDataSource(context, retriever, uri)
            if (loaded) {
                width = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                )?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                )?.toIntOrNull() ?: 0

                val safeDurMs = durationMs.coerceAtLeast(1000L)
                val frameTimeUs = (safeDurMs * 1000L) / 5L
                val frame = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    thumbnailPath = saveThumbnail(context, frame, "thumb_${System.currentTimeMillis()}.jpg")
                    frame.recycle()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to inspect video metadata for $uri", e)
        } finally {
            safeRelease(retriever)
        }

        LocalVideoInfo(
            uri = uri.toString(),
            displayName = displayName,
            durationSeconds = durationSeconds,
            width = width,
            height = height,
            thumbnailPath = thumbnailPath
        )
    }

    suspend fun sampleKeyframes(
        context: Context,
        uri: Uri,
        durationSeconds: Int,
        maxFrames: Int = 8
    ): List<SampledKeyframe> = withContext(Dispatchers.IO) {
        val frames = mutableListOf<SampledKeyframe>()
        val retriever = MediaMetadataRetriever()
        try {
            if (!setRetrieverDataSource(context, retriever, uri)) {
                return@withContext frames
            }
            val safeDuration = durationSeconds.coerceAtLeast(1)
            val count = maxFrames.coerceIn(1, 5)
            for (i in 0 until count) {
                val fraction = (i + 0.5) / count.toDouble()
                val second = (safeDuration * fraction).roundToInt().coerceIn(0, safeDuration - 1)
                val timeUs = second * 1_000_000L
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val scaled = scaleBitmap(raw, maxSide = 320)
                    if (scaled !== raw) {
                        raw.recycle()
                    }
                    frames.add(SampledKeyframe(timestampSeconds = second, bitmap = scaled))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Keyframe sampling stopped early for $uri", e)
        } finally {
            safeRelease(retriever)
        }
        frames
    }

    suspend fun extractFrameThumbnail(
        context: Context,
        uri: Uri,
        timestampSeconds: Int,
        filePrefix: String
    ): String? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (!setRetrieverDataSource(context, retriever, uri)) return@withContext null
            val frame = retriever.getFrameAtTime(
                timestampSeconds.coerceAtLeast(0) * 1_000_000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
            frame?.let {
                val saved = saveThumbnail(context, it, "${filePrefix}_${timestampSeconds}.jpg")
                it.recycle()
                saved
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not extract frame at ${timestampSeconds}s", e)
            null
        } finally {
            safeRelease(retriever)
        }
    }

    /**
     * Reuses a single MediaMetadataRetriever to extract thumbnails for many sequential parts
     * without reopening the video file for every clip.
     */
    suspend fun extractBatchThumbnails(
        context: Context,
        uri: Uri,
        timestampsSeconds: List<Int>,
        filePrefix: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): List<String?> = withContext(Dispatchers.IO) {
        val results = MutableList<String?>(timestampsSeconds.size) { null }
        val retriever = MediaMetadataRetriever()
        try {
            if (!setRetrieverDataSource(context, retriever, uri)) {
                return@withContext results
            }
            val total = timestampsSeconds.size
            timestampsSeconds.forEachIndexed { idx, sec ->
                try {
                    val frame = retriever.getFrameAtTime(
                        sec.coerceAtLeast(0) * 1_000_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                    if (frame != null) {
                        results[idx] = saveThumbnail(context, frame, "${filePrefix}_${idx}_${sec}.jpg")
                        frame.recycle()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Skipping thumbnail for part $idx at ${sec}s", e)
                }
                if (idx == total - 1 || idx % 3 == 0) {
                    onProgress(idx + 1, total)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Batch thumbnail extraction stopped early for $uri", e)
        } finally {
            safeRelease(retriever)
        }
        results
    }

    private fun setRetrieverDataSource(
        context: Context,
        retriever: MediaMetadataRetriever,
        uri: Uri
    ): Boolean {
        try {
            retriever.setDataSource(context, uri)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "MMR URI setDataSource failed, trying FD for $uri", e)
        }
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return false
            pfd.use {
                retriever.setDataSource(it.fileDescriptor)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "MMR FD setDataSource failed for $uri", e)
            false
        }
    }

    private fun safeRelease(retriever: MediaMetadataRetriever) {
        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }

    private fun saveThumbnail(context: Context, bitmap: Bitmap, fileName: String): String? {
        return try {
            val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
            val file = File(dir, fileName)
            val scaled = scaleBitmap(bitmap, maxSide = 640)
            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (scaled !== bitmap) {
                scaled.recycle()
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save thumbnail", e)
            null
        }
    }

    private fun scaleBitmap(source: Bitmap, maxSide: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxSide || longest == 0) return source
        val scale = maxSide.toFloat() / longest.toFloat()
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0)?.substringBeforeLast('.')
                    } else null
                } ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Uploaded Video"
        } catch (_: Exception) {
            "Uploaded Video"
        }
    }
}
