package com.localcore.translate.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Lightweight wrapper around Android's system offline TextToSpeech engine
 * (works seamlessly with SherpaTTS, RHVoice, eSpeak, or any offline GrapheneOS TTS provider).
 */
class OfflineTtsController(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    fun speak(text: String, locale: Locale, onUnavailable: () -> Unit = {}) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (tts == null) {
            tts = TextToSpeech(appContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    speakNow(clean, locale, onUnavailable)
                } else {
                    onUnavailable()
                }
            }
            return
        }

        if (ready) {
            speakNow(clean, locale, onUnavailable)
        } else {
            onUnavailable()
        }
    }

    private fun speakNow(text: String, locale: Locale, onUnavailable: () -> Unit) {
        val engine = tts ?: return
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Still try speaking in case a multilingual TTS voice (like SherpaTTS) handles it
            val speakRc = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "localtranslate_tts")
            if (speakRc != TextToSpeech.SUCCESS) {
                onUnavailable()
            }
        } else {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "localtranslate_tts")
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        ready = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
