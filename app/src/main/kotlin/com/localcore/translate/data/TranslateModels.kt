package com.localcore.translate.data

import android.content.Context
import android.icu.text.Transliterator
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class TranslateLanguage(
    val code: String,
    val name: String,
    val nativeName: String,
    val localeTag: String,
    val supportsRegister: Boolean = false,
) {
    val isAuto: Boolean get() = code == "auto"

    fun toLocale(): Locale = Locale.forLanguageTag(localeTag)
}

enum class TranslationRegister(val wireName: String, val label: String) {
    AUTO("auto", "Natural"),
    FORMAL("formal", "Formal"),
    CASUAL("casual", "Casual"),
}

data class TranslationEntry(
    val id: String,
    val sourceText: String,
    val translatedText: String,
    val transliteration: String = "",
    val sourceCode: String,
    val targetCode: String,
    val register: String = "auto",
    val createdAtMs: Long,
    val isSaved: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("sourceText", sourceText)
        .put("translatedText", translatedText)
        .put("transliteration", transliteration)
        .put("sourceCode", sourceCode)
        .put("targetCode", targetCode)
        .put("register", register)
        .put("createdAtMs", createdAtMs)
        .put("isSaved", isSaved)

    companion object {
        fun fromJson(o: JSONObject): TranslationEntry = TranslationEntry(
            id = o.optString("id"),
            sourceText = o.optString("sourceText"),
            translatedText = o.optString("translatedText"),
            transliteration = o.optString("transliteration"),
            sourceCode = o.optString("sourceCode", "auto"),
            targetCode = o.optString("targetCode", "es"),
            register = o.optString("register", "auto"),
            createdAtMs = o.optLong("createdAtMs", 0L),
            isSaved = o.optBoolean("isSaved", false),
        )
    }
}

data class ConversationTurn(
    val id: String,
    val speakerSide: Int, // 0 = Language A (top), 1 = Language B (bottom)
    val sourceCode: String,
    val targetCode: String,
    val originalText: String,
    val translatedText: String,
    val transliteration: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

object SupportedLanguages {
    val auto = TranslateLanguage("auto", "Detect language", "Auto", "und", supportsRegister = false)

    val all: List<TranslateLanguage> = listOf(
        TranslateLanguage("en", "English", "English", "en-US", supportsRegister = false),
        TranslateLanguage("es", "Spanish", "Español", "es-ES", supportsRegister = true),
        TranslateLanguage("ru", "Russian", "Русский", "ru-RU", supportsRegister = true),
        TranslateLanguage("de", "German", "Deutsch", "de-DE", supportsRegister = true),
        TranslateLanguage("fr", "French", "Français", "fr-FR", supportsRegister = true),
        TranslateLanguage("it", "Italian", "Italiano", "it-IT", supportsRegister = true),
        TranslateLanguage("pt", "Portuguese", "Português", "pt-BR", supportsRegister = true),
        TranslateLanguage("pl", "Polish", "Polski", "pl-PL", supportsRegister = true),
        TranslateLanguage("uk", "Ukrainian", "Українська", "uk-UA", supportsRegister = true),
        TranslateLanguage("nl", "Dutch", "Nederlands", "nl-NL", supportsRegister = true),
        TranslateLanguage("sv", "Swedish", "Svenska", "sv-SE"),
        TranslateLanguage("no", "Norwegian", "Norsk", "nb-NO"),
        TranslateLanguage("da", "Danish", "Dansk", "da-DK"),
        TranslateLanguage("fi", "Finnish", "Suomi", "fi-FI"),
        TranslateLanguage("cs", "Czech", "Čeština", "cs-CZ", supportsRegister = true),
        TranslateLanguage("el", "Greek", "Ελληνικά", "el-GR", supportsRegister = true),
        TranslateLanguage("tr", "Turkish", "Türkçe", "tr-TR", supportsRegister = true),
        TranslateLanguage("ar", "Arabic", "العربية", "ar-SA"),
        TranslateLanguage("he", "Hebrew", "עברית", "he-IL"),
        TranslateLanguage("hi", "Hindi", "हिन्दी", "hi-IN", supportsRegister = true),
        TranslateLanguage("ja", "Japanese", "日本語", "ja-JP", supportsRegister = true),
        TranslateLanguage("ko", "Korean", "한국어", "ko-KR", supportsRegister = true),
        TranslateLanguage("zh", "Chinese", "中文", "zh-CN"),
        TranslateLanguage("vi", "Vietnamese", "Tiếng Việt", "vi-VN"),
        TranslateLanguage("th", "Thai", "ไทย", "th-TH"),
    )

    fun byCode(code: String): TranslateLanguage =
        if (code == "auto") auto else all.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: all.first()

    fun search(query: String, includeAuto: Boolean): List<TranslateLanguage> {
        val base = if (includeAuto) listOf(auto) + all else all
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base
        return base.filter {
            it.name.lowercase().contains(q) ||
                it.nativeName.lowercase().contains(q) ||
                it.code.lowercase().contains(q)
        }
    }
}

object TransliterationHelper {
    private val nonLatinBlockRegex = Regex("[\\p{InCyrillic}\\p{InGreek}\\p{InArabic}\\p{InHebrew}\\p{InDevanagari}\\p{InHiragana}\\p{InKatakana}\\p{InCJK_Unified_Ideographs}\\p{InHangul_Syllables}\\p{InThai}]")

    fun needsTransliteration(text: String): Boolean =
        text.isNotBlank() && nonLatinBlockRegex.containsMatchIn(text)

    fun toLatinOrEmpty(text: String): String {
        if (!needsTransliteration(text)) return ""
        return runCatching {
            val tr = Transliterator.getInstance("Any-Latin; Latin-ASCII")
            val out = tr.transliterate(text).trim()
            if (out.equals(text.trim(), ignoreCase = true)) "" else out
        }.getOrDefault("")
    }
}

object TranslationSearch {
    fun filter(entries: List<TranslationEntry>, query: String): List<TranslationEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries
        return entries.filter { e ->
            e.sourceText.lowercase().contains(q) ||
                e.translatedText.lowercase().contains(q) ||
                e.transliteration.lowercase().contains(q)
        }
    }
}

object TranslationRepository {
    private const val MAX_HISTORY = 150

    private fun storeFile(context: Context): File =
        File(File(context.applicationContext.filesDir, "translate_store").apply { mkdirs() }, "history.json")

    @Synchronized
    fun loadAll(context: Context): List<TranslationEntry> {
        val f = storeFile(context)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) add(TranslationEntry.fromJson(arr.getJSONObject(i)))
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun upsert(context: Context, entry: TranslationEntry): List<TranslationEntry> {
        val current = loadAll(context).filterNot { it.id == entry.id }
        val combined = (listOf(entry) + current).sortedByDescending { it.createdAtMs }
        // Keep all starred items plus up to MAX_HISTORY recent unsaved items
        val saved = combined.filter { it.isSaved }
        val recentUnsaved = combined.filter { !it.isSaved }.take(MAX_HISTORY)
        val trimmed = (saved + recentUnsaved).sortedByDescending { it.createdAtMs }
        saveAll(context, trimmed)
        return trimmed
    }

    @Synchronized
    fun delete(context: Context, id: String): List<TranslationEntry> {
        val updated = loadAll(context).filterNot { it.id == id }
        saveAll(context, updated)
        return updated
    }

    @Synchronized
    fun clearUnsavedHistory(context: Context): List<TranslationEntry> {
        val kept = loadAll(context).filter { it.isSaved }
        saveAll(context, kept)
        return kept
    }

    private fun saveAll(context: Context, entries: List<TranslationEntry>) {
        val arr = JSONArray().apply { entries.forEach { put(it.toJson()) } }
        val target = storeFile(context)
        val tmp = File(target.parentFile, "history.json.tmp")
        tmp.writeText(arr.toString(2))
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
