package com.localcore.sdk

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

object LocalCoreContract {
    const val PROTOCOL_VERSION = 1
    const val SERVICE_ACTION = "com.localcore.action.AI_SERVICE"
    const val ACTION_SETUP_CAPABILITY = "com.localcore.action.SETUP_CAPABILITY"
    const val EXTRA_CAPABILITY = "com.localcore.extra.CAPABILITY"
    const val SERVICE_PACKAGE = "com.localcore.app"
    const val SERVICE_CLASS = "com.localcore.app.engine.LocalCoreEngineService"
}

enum class Capability(val wireName: String) {
    TEXT("text"),
    VISION("vision"),
    EMBEDDINGS("embeddings"),
    SPEECH("speech");

    companion object {
        fun fromWire(value: String): Capability? = entries.firstOrNull { it.wireName.equals(value, ignoreCase = true) }
    }
}

enum class FeatureStatus(val code: Int) {
    AVAILABLE(0),
    DOWNLOADABLE(1),
    DOWNLOADING(2),
    UNAVAILABLE(3),
    UNAUTHORIZED(4),
    PENDING_APPROVAL(5);

    companion object {
        fun fromCode(code: Int): FeatureStatus = entries.firstOrNull { it.code == code } ?: UNAVAILABLE
    }
}

enum class SummaryStyle(val wireName: String) {
    ONE_BULLET("one_bullet"),
    THREE_BULLETS("three_bullets"),
    PARAGRAPH("paragraph"),
    ACTION_ITEMS("action_items"),
}

enum class RewriteTone(val wireName: String) {
    CONCISE("concise"),
    PROFESSIONAL("professional"),
    FRIENDLY("friendly"),
    ELABORATE("elaborate"),
    REPHRASE("rephrase"),
}

data class ChatMessage(
    val role: String, // "system", "user", "assistant"
    val content: String,
) {
    fun toJson(): JSONObject = JSONObject().put("role", role).put("content", content)
}

data class GenerationOptions(
    val maxTokens: Int = 512,
    val temperature: Float = 0.4f,
    val topP: Float = 0.9f,
    val repeatPenalty: Float = 1.08f,
    val jsonGrammar: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("maxTokens", maxTokens)
        .put("temperature", temperature.toDouble())
        .put("topP", topP.toDouble())
        .put("repeatPenalty", repeatPenalty.toDouble())
        .put("jsonGrammar", jsonGrammar)
}

data class GenerationMetrics(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val prefillMs: Long = 0L,
    val decodeMs: Long = 0L,
    val totalMs: Long = 0L,
    val backend: String = "CPU",
) {
    val prefillTokPerSec: Double
        get() = if (prefillMs > 0) promptTokens * 1000.0 / prefillMs else 0.0

    val decodeTokPerSec: Double
        get() = if (decodeMs > 0) generatedTokens * 1000.0 / decodeMs else 0.0

    companion object {
        fun fromJson(json: String): GenerationMetrics = runCatching {
            val o = JSONObject(json)
            GenerationMetrics(
                promptTokens = o.optInt("promptTokens", 0),
                generatedTokens = o.optInt("generatedTokens", 0),
                prefillMs = o.optLong("prefillMs", 0L),
                decodeMs = o.optLong("decodeMs", 0L),
                totalMs = o.optLong("totalMs", 0L),
                backend = o.optString("backend", "CPU"),
            )
        }.getOrDefault(GenerationMetrics())
    }
}

sealed interface StreamEvent {
    data class Token(val requestId: String, val piece: String) : StreamEvent
    data class Completed(val requestId: String, val fullText: String, val metrics: GenerationMetrics) : StreamEvent
    data class Error(val requestId: String, val code: Int, val message: String) : StreamEvent
}

data class TranscriptionSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("startMs", startMs)
        .put("endMs", endMs)
        .put("text", text)

    companion object {
        fun listFromJson(json: String): List<TranscriptionSegment> = runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        TranscriptionSegment(
                            startMs = o.optLong("startMs", 0L),
                            endMs = o.optLong("endMs", 0L),
                            text = o.optString("text", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

sealed interface TranscriptionEvent {
    data class Partial(val requestId: String, val text: String) : TranscriptionEvent
    data class Segment(val requestId: String, val segment: TranscriptionSegment) : TranscriptionEvent
    data class Completed(
        val requestId: String,
        val fullText: String,
        val segments: List<TranscriptionSegment>,
        val durationMs: Long,
        val audioDurationMs: Long,
    ) : TranscriptionEvent
    data class Error(val requestId: String, val code: Int, val message: String) : TranscriptionEvent
}

data class EmbeddingResult(
    val ok: Boolean,
    val dimensions: Int,
    val vectors: List<FloatArray>,
    val durationMs: Long,
    val error: String? = null,
)

object VectorMath {
    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v.toDouble() * v.toDouble()
        val norm = sqrt(sumSq)
        if (norm <= 1e-12) return vec.copyOf()
        return FloatArray(vec.size) { i -> (vec[i] / norm).toFloat() }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-12) 0f else (dot / denom).toFloat()
    }
}
