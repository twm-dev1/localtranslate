package com.localcore.translate

import com.localcore.translate.data.SupportedLanguages
import com.localcore.translate.data.TranslationEntry
import com.localcore.translate.data.TranslationSearch
import com.localcore.translate.data.TransliterationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslateCoreTest {
    @Test
    fun supportedLanguagesIncludeCoreEuropeanAndGlobalLanguages() {
        val codes = SupportedLanguages.all.map { it.code }.toSet()
        for (req in listOf("en", "es", "ru", "de", "fr", "it", "pt", "pl", "uk", "ja", "zh")) {
            assertTrue("Missing language $req", req in codes)
        }
        assertTrue(SupportedLanguages.byCode("ru").supportsRegister)
        assertTrue(SupportedLanguages.byCode("de").supportsRegister)
        assertTrue(SupportedLanguages.byCode("es").supportsRegister)
        assertTrue(SupportedLanguages.byCode("fr").supportsRegister)
        assertEquals(SupportedLanguages.auto, SupportedLanguages.byCode("auto"))
    }

    @Test
    fun detectsNonLatinScriptsForTransliteration() {
        assertTrue(TransliterationHelper.needsTransliteration("Привет, как дела?"))
        assertTrue(TransliterationHelper.needsTransliteration("Καλημέρα"))
        assertTrue(TransliterationHelper.needsTransliteration("こんにちは"))
        assertFalse(TransliterationHelper.needsTransliteration("Hola, ¿cómo estás?"))
        assertFalse(TransliterationHelper.needsTransliteration("Guten Morgen"))
        assertFalse(TransliterationHelper.needsTransliteration("Bonjour le monde"))
    }

    @Test
    fun filtersPhrasebookAndHistoryAcrossSourceTargetAndTransliteration() {
        val e1 = TranslationEntry(
            id = "1",
            sourceText = "Where is the train station?",
            translatedText = "Где находится вокзал?",
            transliteration = "Gde nahoditsya vokzal?",
            sourceCode = "en",
            targetCode = "ru",
            createdAtMs = 1000L,
            isSaved = true,
        )
        val e2 = TranslationEntry(
            id = "2",
            sourceText = "Check please",
            translatedText = "La cuenta por favor",
            sourceCode = "en",
            targetCode = "es",
            createdAtMs = 2000L,
            isSaved = false,
        )

        assertEquals(2, TranslationSearch.filter(listOf(e1, e2), "").size)
        assertEquals(listOf("1"), TranslationSearch.filter(listOf(e1, e2), "vokzal").map { it.id })
        assertEquals(listOf("2"), TranslationSearch.filter(listOf(e1, e2), "cuenta").map { it.id })
        assertEquals(listOf("ru"), SupportedLanguages.search("рус", includeAuto = false).map { it.code })
        assertEquals(listOf("de"), SupportedLanguages.search("deutsch", includeAuto = false).map { it.code })
    }
}
