package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.CaptionStyle
import com.example.data.media.SampledKeyframe
import com.example.forceRefreshAppCheckToken
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private const val TAG = "HighlightAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val KEYFRAME_JPEG_QUALITY = 55

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

private data class CompressedKeyframe(
    val timestampSeconds: Int,
    val jpegBytes: ByteArray
)

data class GeneratedHighlightDraft(
    val title: String,
    val startSeconds: Int,
    val endSeconds: Int,
    val highlightScore: Int,
    val highlightReason: String,
    val captionHook: String,
    val captionText: String
)

data class RegeneratedCaptionDraft(
    val captionHook: String,
    val captionText: String
)

class HighlightAiService {

    @Volatile
    var lastPayloadKb: Int = 0
        private set

    @Volatile
    var lastFailureStage: String = ""
        private set

    @Volatile
    var lastDiagnosticTrace: String = ""
        private set

    private val clipsSchema = Schema.obj(
        properties = mapOf(
            "clips" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Catchy short clip title (4-8 words)"),
                        "startSeconds" to Schema.integer(description = "Highlight start time in seconds"),
                        "endSeconds" to Schema.integer(description = "Highlight end time in seconds"),
                        "highlightScore" to Schema.integer(description = "Viral potential score from 60 to 99"),
                        "highlightReason" to Schema.string(description = "Brief 1-sentence reason why this moment stands out"),
                        "captionHook" to Schema.string(description = "Scroll-stopping 3-7 word opening hook line"),
                        "captionText" to Schema.string(description = "Custom social-ready caption tailored to what happens in this clip, including 2-3 relevant hashtags")
                    )
                ),
                description = "List of detected highlight clips"
            )
        )
    )

    private val captionSchema = Schema.obj(
        properties = mapOf(
            "captionHook" to Schema.string(description = "Punchy 3-7 word opening hook line"),
            "captionText" to Schema.string(description = "Fresh engaging caption matching the clip and requested style with 2-3 hashtags")
        )
    )

    private fun buildHighlightsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = clipsSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun buildCaptionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = captionSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryHighlightModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildHighlightsConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackHighlightModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildHighlightsConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryCaptionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildCaptionConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackCaptionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildCaptionConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        skipPrimary: Boolean = false,
        onFallback: ((timedOutWithNoResponse: Boolean) -> Unit)? = null,
        block: suspend (GenerativeModel, isFallback: Boolean, primaryTimedOutSilent: Boolean) -> T
    ): T {
        val trace = mutableListOf<String>()
        var triedAppCheckRefresh = false
        var primaryTimedOutSilent = false

        if (!skipPrimary) {
            lastFailureStage = "primary"
            val t0 = System.currentTimeMillis()
            try {
                val res = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, false, false) }
                trace.add("primary OK (${System.currentTimeMillis() - t0}ms)")
                lastDiagnosticTrace = trace.joinToString("\n")
                return res
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                val elapsed = System.currentTimeMillis() - t0
                primaryTimedOutSilent = lastFailureStage == "primary"
                trace.add("primary TIMEOUT ${elapsed}ms (gotData=${!primaryTimedOutSilent})")
                lastDiagnosticTrace = trace.joinToString("\n")
                Log.w(TAG, "Primary model timed out after ${elapsed}ms (silent=$primaryTimedOutSilent); failing over", e)
                onFallback?.invoke(primaryTimedOutSilent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val elapsed = System.currentTimeMillis() - t0
                val msg = e.message.orEmpty().lowercase()
                trace.add("primary ERR ${elapsed}ms: ${e.javaClass.simpleName} (${e.message?.take(120)})")
                lastDiagnosticTrace = trace.joinToString("\n")
                if ("app check" in msg && !triedAppCheckRefresh) {
                    triedAppCheckRefresh = true
                    Log.w(TAG, "App Check token rejected; force-refreshing token and retrying once", e)
                    val refreshed = forceRefreshAppCheckToken()
                    trace.add("appCheckRefresh=$refreshed")
                    lastDiagnosticTrace = trace.joinToString("\n")
                    if (refreshed) {
                        val tRetry = System.currentTimeMillis()
                        val res = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, false, false) }
                        trace.add("primaryRetry OK (${System.currentTimeMillis() - tRetry}ms)")
                        lastDiagnosticTrace = trace.joinToString("\n")
                        return res
                    }
                }
                if (!isTransientAiFailure(e)) {
                    throw e
                }
                Log.w(TAG, "Primary model hit transient error; failing over", e)
                onFallback?.invoke(false)
            }
        } else {
            trace.add("primary SKIPPED (fast mode)")
        }

        lastFailureStage = "fallback"
        val t1 = System.currentTimeMillis()
        return try {
            val res = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, true, primaryTimedOutSilent) }
            trace.add("fallback OK (${System.currentTimeMillis() - t1}ms)")
            lastDiagnosticTrace = trace.joinToString("\n")
            res
        } catch (e: TimeoutCancellationException) {
            val elapsed = System.currentTimeMillis() - t1
            val gotData = lastFailureStage == "fallback_streaming"
            trace.add("fallback TIMEOUT ${elapsed}ms (gotData=$gotData)")
            lastDiagnosticTrace = trace.joinToString("\n")
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - t1
            trace.add("fallback ERR ${elapsed}ms: ${e.javaClass.simpleName} (${e.message?.take(120)})")
            lastDiagnosticTrace = trace.joinToString("\n")
            throw e
        }
    }

    suspend fun detectHighlights(
        sourceType: String,
        videoTitle: String,
        authorName: String?,
        durationSeconds: Int,
        requestedClipCount: Int,
        targetClipLengthSeconds: Int,
        captionStyle: CaptionStyle,
        contextNotes: String,
        keyframes: List<SampledKeyframe>,
        preferFastModel: Boolean = false,
        onStatus: (String) -> Unit = {}
    ): List<GeneratedHighlightDraft> {
        val safeDuration = durationSeconds.coerceAtLeast(15)
        val safeTargetLength = targetClipLengthSeconds.coerceAtMost(safeDuration)
        val clipCount = requestedClipCount.coerceIn(1, 10)

        val compressedFrames = keyframes.map { frame ->
            val out = ByteArrayOutputStream()
            frame.bitmap.compress(Bitmap.CompressFormat.JPEG, KEYFRAME_JPEG_QUALITY, out)
            CompressedKeyframe(
                timestampSeconds = frame.timestampSeconds,
                jpegBytes = out.toByteArray()
            )
        }
        val totalBytes = compressedFrames.sumOf { it.jpegBytes.size }
        lastPayloadKb = ((totalBytes + 1023) / 1024)

        fun buildPrompt(frames: List<CompressedKeyframe>) = content {
            frames.forEach { frame ->
                text("Keyframe at ${frame.timestampSeconds}s:")
                inlineData(frame.jpegBytes, "image/jpeg")
            }
            val frameLegend = if (frames.isNotEmpty()) {
                val markers = frames.joinToString(", ") { "${it.timestampSeconds}s" }
                "Attached ${frames.size} keyframes at: $markers. Inspect the scenes and action to pick standout highlight windows and custom captions."
            } else {
                "No keyframes attached. Base your highlight plan on the title, creator, duration, and notes below."
            }

            val promptText = buildString {
                appendLine("You are a short-form video editor and viral clip strategist.")
                appendLine("Identify EXACTLY $clipCount distinct highlight clips for this video.")
                appendLine()
                appendLine("Title: $videoTitle")
                if (!authorName.isNullOrBlank()) appendLine("Creator: $authorName")
                appendLine("Duration: ${safeDuration}s | Source: $sourceType")
                appendLine("Target clip length: ~${safeTargetLength}s (avoid overlap where possible)")
                appendLine("Caption style: ${captionStyle.displayName} — ${captionStyle.description}")
                if (contextNotes.isNotBlank()) {
                    appendLine("Notes: ${contextNotes.trim()}")
                }
                appendLine()
                appendLine(frameLegend)
                appendLine()
                appendLine("Rules:")
                appendLine("1. Return EXACTLY $clipCount objects in 'clips'.")
                appendLine("2. Every clip: 0 <= startSeconds < endSeconds <= $safeDuration, length close to ${safeTargetLength}s.")
                appendLine("3. Keep highlightReason concise (max 1 short sentence). Keep captionText punchy (1-2 short sentences + 2 hashtags).")
                appendLine("4. Score highlightScore 72-98.")
            }
            text(promptText)
        }

        val fullPrompt = buildPrompt(compressedFrames)
        if (preferFastModel) {
            onStatus("Fast mode: calling gemini-3.5-flash-lite directly…")
        } else if (compressedFrames.isNotEmpty()) {
            onStatus("Sending ${compressedFrames.size} compact frames (~${lastPayloadKb} KB) to AI…")
        } else {
            onStatus("Sending video details to AI (fast text mode)…")
        }

        val jsonString = runWithFallback(
            primary = primaryHighlightModel,
            fallback = fallbackHighlightModel,
            skipPrimary = preferFastModel,
            onFallback = { silent ->
                if (silent && compressedFrames.size > 2) {
                    onStatus("Primary AI slow — retrying with fast model & 2 frames…")
                } else {
                    onStatus("Primary AI slow — switching to fast Gemini model…")
                }
            }
        ) { model, isFallback, primaryTimedOutSilent ->
            val promptToSend = if (isFallback && primaryTimedOutSilent && compressedFrames.size > 2) {
                val reduced = listOf(compressedFrames.first(), compressedFrames.last())
                lastPayloadKb = ((reduced.sumOf { it.jpegBytes.size } + 1023) / 1024)
                buildPrompt(reduced)
            } else {
                fullPrompt
            }
            var announcedStream = false
            val buffer = StringBuilder()
            model.generateContentStream(promptToSend).collect { chunk ->
                val text = chunk.text.orEmpty()
                if (text.isNotEmpty() && !announcedStream) {
                    announcedStream = true
                    lastFailureStage = if (isFallback) "fallback_streaming" else "primary_streaming"
                    onStatus("Receiving highlight plan from AI…")
                }
                buffer.append(text)
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty highlight plan. Please try again.")
        }

        return parseHighlightsJson(
            jsonString = jsonString,
            maxDuration = safeDuration,
            targetLength = safeTargetLength,
            requestedClipCount = clipCount
        )
    }

    suspend fun regenerateCaption(
        clipTitle: String,
        highlightReason: String,
        startSeconds: Int,
        endSeconds: Int,
        existingCaption: String,
        style: CaptionStyle
    ): RegeneratedCaptionDraft {
        val prompt = """
            You are a short-form social video copywriter.
            Rewrite a fresh, high-retention hook and caption for this video clip.

            Clip Title: $clipTitle
            Clip Timestamp: ${startSeconds}s to ${endSeconds}s
            What happens in this clip: $highlightReason
            Previous Caption: $existingCaption
            Requested Style: ${style.displayName} — ${style.description}

            Keep the hook punchy (3-7 words). Write the caption text ready to paste on Shorts/Reels/TikTok with 2-3 crisp hashtags.
        """.trimIndent()

        val jsonString = runWithFallback(
            primary = primaryCaptionModel,
            fallback = fallbackCaptionModel
        ) { model, isFallback, _ ->
            var announced = false
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val text = chunk.text.orEmpty()
                if (text.isNotEmpty() && !announced) {
                    announced = true
                    lastFailureStage = if (isFallback) "fallback_streaming" else "primary_streaming"
                }
                buffer.append(text)
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty caption.")
        }

        val json = JSONObject(jsonString)
        return RegeneratedCaptionDraft(
            captionHook = json.optString("captionHook").ifBlank { clipTitle },
            captionText = json.optString("captionText").ifBlank { existingCaption }
        )
    }

    /**
     * Generates distinct titles, hooks, and captions for pre-sliced uncovered 1-minute segments
     * spanning the rest of a video. Always returns exact segments in order with graceful fallback
     * copy if AI returns partial output or times out.
     */
    suspend fun labelRemainingSegments(
        videoTitle: String,
        sourceType: String,
        captionStyle: CaptionStyle,
        segments: List<Pair<Int, Int>>,
        partOffset: Int
    ): List<GeneratedHighlightDraft> {
        if (segments.isEmpty()) return emptyList()
        val results = mutableListOf<GeneratedHighlightDraft>()

        segments.chunked(12).forEachIndexed { batchIdx, chunk ->
            val baseIndex = partOffset + batchIdx * 12
            val listing = chunk.mapIndexed { idx, (s, e) ->
                "Part ${baseIndex + idx + 1}: startSeconds=$s, endSeconds=$e (${e - s}s)"
            }.joinToString("\n")

            val aiBatch = try {
                val prompt = """
                    You are a short-form video editor.
                    The creator already extracted top highlight clips from "$videoTitle" ($sourceType).
                    Now write unique, engaging titles, opening hooks, and social captions for these remaining sequential segments covering the rest of the video.

                    Style: ${captionStyle.displayName} — ${captionStyle.description}
                    Segments:
                    $listing

                    Return EXACTLY ${chunk.size} objects inside 'clips' in the exact same order and keeping each segment's exact startSeconds and endSeconds.
                """.trimIndent()

                val jsonString = runWithFallback(
                    primary = primaryHighlightModel,
                    fallback = fallbackHighlightModel
                ) { model, isFallback, _ ->
                    var announced = false
                    val buffer = StringBuilder()
                    model.generateContentStream(prompt).collect { c ->
                        val text = c.text.orEmpty()
                        if (text.isNotEmpty() && !announced) {
                            announced = true
                            lastFailureStage = if (isFallback) "fallback_streaming" else "primary_streaming"
                        }
                        buffer.append(text)
                    }
                    buffer.toString()
                }
                val root = JSONObject(jsonString)
                root.optJSONArray("clips")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "AI labeling batch failed for remaining segments; using fallback labels", e)
                null
            }

            chunk.forEachIndexed { idx, (start, end) ->
                val partNum = baseIndex + idx + 1
                val obj = aiBatch?.optJSONObject(idx)
                results.add(
                    GeneratedHighlightDraft(
                        title = obj?.optString("title")?.takeIf { it.isNotBlank() }
                            ?: "Part $partNum — $videoTitle".take(42),
                        startSeconds = start,
                        endSeconds = end,
                        highlightScore = obj?.optInt("highlightScore", 76)?.coerceIn(68, 92) ?: 76,
                        highlightReason = obj?.optString("highlightReason")?.takeIf { it.isNotBlank() }
                            ?: "Sequential 1-minute segment covering part of the full video.",
                        captionHook = obj?.optString("captionHook")?.takeIf { it.isNotBlank() }
                            ?: "Part $partNum of the full video",
                        captionText = obj?.optString("captionText")?.takeIf { it.isNotBlank() }
                            ?: "Part $partNum from $videoTitle — watch the full breakdown! #FullVideo #Part$partNum #ClipForge"
                    )
                )
            }
        }

        return results
    }

    private fun parseHighlightsJson(
        jsonString: String,
        maxDuration: Int,
        targetLength: Int,
        requestedClipCount: Int
    ): List<GeneratedHighlightDraft> {
        val root = JSONObject(jsonString)
        val array = root.getJSONArray("clips")
        val rawDrafts = mutableListOf<GeneratedHighlightDraft>()

        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val rawStart = obj.optInt("startSeconds", 0).coerceIn(0, (maxDuration - 1).coerceAtLeast(0))
            val rawEnd = obj.optInt("endSeconds", rawStart + targetLength).coerceIn(rawStart + 1, maxDuration)
            val score = obj.optInt("highlightScore", 82).coerceIn(1, 99)
            rawDrafts.add(
                GeneratedHighlightDraft(
                    title = obj.optString("title").ifBlank { "Highlight Clip ${i + 1}" },
                    startSeconds = rawStart,
                    endSeconds = rawEnd,
                    highlightScore = score,
                    highlightReason = obj.optString("highlightReason").ifBlank { "Strong visual and pacing moment." },
                    captionHook = obj.optString("captionHook").ifBlank { "Watch what happens next" },
                    captionText = obj.optString("captionText").ifBlank { "Highlight cut with ClipForge #Shorts #Highlights" }
                )
            )
        }

        if (rawDrafts.isEmpty()) {
            throw IllegalStateException("No highlight clips could be parsed from AI output.")
        }

        // Enforce exact requested count, strict target duration, and distinct non-overlapping/staggered segments.
        val count = requestedClipCount.coerceIn(1, 10)
        val desiredLen = targetLength.coerceIn(5.coerceAtMost(maxDuration), maxDuration)
        val maxStart = (maxDuration - desiredLen).coerceAtLeast(0)
        val canBeStrictlyNonOverlapping = maxDuration >= count * desiredLen
        val minSpacing = if (canBeStrictlyNonOverlapping) {
            desiredLen
        } else if (count > 1) {
            (maxStart / (count - 1)).coerceAtLeast(1)
        } else {
            0
        }

        val usedStarts = mutableListOf<Int>()
        val results = mutableListOf<GeneratedHighlightDraft>()

        // Evenly spaced candidate anchors spanning [0, maxStart]
        val anchors = List(count) { idx ->
            if (count == 1 || maxStart == 0) 0
            else ((idx.toLong() * maxStart) / (count - 1)).toInt()
        }

        for (i in 0 until count) {
            val baseDraft = rawDrafts.getOrNull(i) ?: rawDrafts[i % rawDrafts.size].copy(
                title = "Highlight Clip ${i + 1}",
                highlightScore = (78 + (i * 3) % 18).coerceIn(72, 96)
            )

            // Normalize duration strictly to desiredLen unless the whole video is shorter.
            var start = baseDraft.startSeconds.coerceIn(0, maxStart)
            var end = (start + desiredLen).coerceAtMost(maxDuration)
            if (end - start < desiredLen && maxDuration >= desiredLen) {
                start = (end - desiredLen).coerceAtLeast(0)
            }

            // Detect duplicate or overly close/overlapping clip windows and relocate to an open slot.
            val collides = usedStarts.any { existing ->
                if (canBeStrictlyNonOverlapping) {
                    start < existing + desiredLen && end > existing
                } else {
                    kotlin.math.abs(start - existing) < minSpacing.coerceAtMost(desiredLen)
                }
            }

            if (collides) {
                val anchorStart = pickBestAnchor(anchors, usedStarts, desiredLen, maxStart, canBeStrictlyNonOverlapping)
                start = anchorStart
                end = (start + desiredLen).coerceAtMost(maxDuration)
            }

            usedStarts.add(start)
            results.add(
                baseDraft.copy(
                    startSeconds = start,
                    endSeconds = end
                )
            )
        }

        return results.sortedBy { it.startSeconds }
    }

    private fun pickBestAnchor(
        anchors: List<Int>,
        usedStarts: List<Int>,
        desiredLen: Int,
        maxStart: Int,
        strictNonOverlap: Boolean
    ): Int {
        if (maxStart == 0) return 0
        // Pick the anchor with the greatest distance from all already-assigned clip start times.
        val valid = anchors.filter { candidate ->
            if (strictNonOverlap) {
                usedStarts.none { existing ->
                    candidate < existing + desiredLen && candidate + desiredLen > existing
                }
            } else {
                true
            }
        }
        val pool = if (valid.isNotEmpty()) valid else anchors
        return pool.maxByOrNull { candidate ->
            usedStarts.minOfOrNull { existing -> kotlin.math.abs(candidate - existing) } ?: Int.MAX_VALUE
        } ?: 0
    }
}
