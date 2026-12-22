package com.example.data.media

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "YouTubeUtils"

data class YouTubeMetadata(
    val videoId: String,
    val canonicalUrl: String,
    val title: String,
    val authorName: String,
    val thumbnailUrl: String
)

object YouTubeUtils {
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val videoIdPatterns = listOf(
        Regex("""(?:youtube\.com/watch\?.*?[&?]v=|youtube\.com/watch\?v=)([a-zA-Z0-9_-]{11})"""),
        Regex("""youtu\.be/([a-zA-Z0-9_-]{11})"""),
        Regex("""youtube\.com/shorts/([a-zA-Z0-9_-]{11})"""),
        Regex("""youtube\.com/live/([a-zA-Z0-9_-]{11})"""),
        Regex("""youtube\.com/embed/([a-zA-Z0-9_-]{11})""")
    )

    fun extractVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        for (pattern in videoIdPatterns) {
            val match = pattern.find(trimmed)
            if (match != null) {
                return match.groupValues[1]
            }
        }
        return null
    }

    fun isValidYouTubeUrl(input: String): Boolean = extractVideoId(input) != null

    fun canonicalUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

    fun timestampUrl(videoId: String, startSeconds: Int): String =
        "https://www.youtube.com/watch?v=$videoId&t=${startSeconds.coerceAtLeast(0)}s"

    fun thumbnailUrl(videoId: String): String =
        "https://img.youtube.com/vi/$videoId/hqdefault.jpg"

    suspend fun fetchMetadata(rawUrl: String): Result<YouTubeMetadata> = withContext(Dispatchers.IO) {
        val videoId = extractVideoId(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid YouTube URL"))
        val canonical = canonicalUrl(videoId)
        val encoded = URLEncoder.encode(canonical, "UTF-8")
        val endpoint = "https://www.youtube.com/oembed?url=$encoded&format=json"

        try {
            val request = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Could not load video metadata (HTTP ${response.code})")
                    )
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val title = json.optString("title").ifBlank { "YouTube Video ($videoId)" }
                val author = json.optString("author_name").ifBlank { "YouTube Creator" }
                val thumb = json.optString("thumbnail_url").ifBlank { thumbnailUrl(videoId) }

                Result.success(
                    YouTubeMetadata(
                        videoId = videoId,
                        canonicalUrl = canonical,
                        title = title,
                        authorName = author,
                        thumbnailUrl = thumb
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "oEmbed lookup failed for $canonical", e)
            Result.failure(e)
        }
    }
}
