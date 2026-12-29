package com.localcore.translate.ui

import android.annotation.SuppressLint
import android.app.Application
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.localcore.sdk.Capability
import com.localcore.sdk.ChatMessage
import com.localcore.sdk.FeatureStatus
import com.localcore.sdk.GenerationOptions
import com.localcore.sdk.LocalCoreClient
import com.localcore.sdk.StreamEvent
import com.localcore.translate.data.ConversationTurn
import com.localcore.translate.data.SupportedLanguages
import com.localcore.translate.data.TranslateLanguage
import com.localcore.translate.data.TranslationEntry
import com.localcore.translate.data.TranslationRegister
import com.localcore.translate.data.TranslationRepository
import com.localcore.translate.data.TranslationSearch
import com.localcore.translate.data.TransliterationHelper
import com.localcore.translate.speech.OfflineTtsController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class TranslateUiState(
    val sourceLang: TranslateLanguage = SupportedLanguages.auto,
    val targetLang: TranslateLanguage = SupportedLanguages.byCode("es"),
    val register: TranslationRegister = TranslationRegister.AUTO,
    val sourceText: String = "",
    val translatedText: String = "",
    val transliteration: String = "",
    val activeEntryId: String? = null,
    val isCurrentSaved: Boolean = false,
    val isTranslating: Boolean = false,
    val isTranslatingImage: Boolean = false,
    val isListeningMic: Boolean = false,
    // Explanation bottom sheet
    val showExplainSheet: Boolean = false,
    val isExplaining: Boolean = false,
    val explanationText: String = "",
    // Conversation mode
    val convLangA: TranslateLanguage = SupportedLanguages.byCode("en"),
    val convLangB: TranslateLanguage = SupportedLanguages.byCode("es"),
    val convTurns: List<ConversationTurn> = emptyList(),
    val convListeningSide: Int? = null, // null = idle, 0 = langA, 1 = langB
    val convLiveTranscript: String = "",
    val convFlippedTop: Boolean = false,
    val autoSpeakConversation: Boolean = true,
    // Saved & History
    val history: List<TranslationEntry> = emptyList(),
    val historySearch: String = "",
    // Settings & Capabilities
    val showTransliteration: Boolean = true,
    val statusChecked: Boolean = false,
    val textStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val speechStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val visionStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val snackbarMessage: String = "",
    val lastMetricsDetail: String = "",
) {
    val savedEntries: List<TranslationEntry>
        get() = TranslationSearch.filter(history.filter { it.isSaved }, historySearch)

    val recentEntries: List<TranslationEntry>
        get() = TranslationSearch.filter(history, historySearch)
}

class TranslateViewModel(application: Application) : AndroidViewModel(application) {
    private val localCore = LocalCoreClient(application)
    private val tts = OfflineTtsController(application)
    private val _state = MutableStateFlow(TranslateUiState())
    val state: StateFlow<TranslateUiState> = _state.asStateFlow()

    private var translateJob: Job? = null
    private var explainJob: Job? = null
    private var micJob: Job? = null
    private var activeLiveSessionId: String? = null

    init {
        loadHistory()
        refreshCapabilities()
    }

    fun loadHistory() {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { TranslationRepository.loadAll(getApplication()) }
            _state.update { it.copy(history = entries) }
        }
    }

    fun refreshCapabilities() {
        viewModelScope.launch {
            val text = runCatching { localCore.checkStatus(Capability.TEXT) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            val speech = runCatching { localCore.checkStatus(Capability.SPEECH) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            val vision = runCatching { localCore.checkStatus(Capability.VISION) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            _state.update {
                it.copy(
                    statusChecked = true,
                    textStatus = text,
                    speechStatus = speech,
                    visionStatus = vision,
                )
            }
        }
    }

    fun clearSnackbar() {
        _state.update { it.copy(snackbarMessage = "") }
    }

    fun updateSourceText(text: String) {
        _state.update {
            it.copy(
                sourceText = text,
                translatedText = if (text.isBlank()) "" else it.translatedText,
                transliteration = if (text.isBlank()) "" else it.transliteration,
                activeEntryId = if (text.isBlank()) null else it.activeEntryId,
                isCurrentSaved = if (text.isBlank()) false else it.isCurrentSaved,
            )
        }
    }

    fun setSourceLanguage(lang: TranslateLanguage) {
        _state.update { st ->
            if (!lang.isAuto && lang.code == st.targetLang.code) {
                val nextTarget = if (!st.sourceLang.isAuto) st.sourceLang else SupportedLanguages.byCode(if (lang.code == "en") "es" else "en")
                st.copy(sourceLang = lang, targetLang = nextTarget)
            } else {
                st.copy(sourceLang = lang)
            }
        }
        if (_state.value.sourceText.isNotBlank() && _state.value.translatedText.isNotBlank()) {
            translateCurrent()
        }
    }

    fun setTargetLanguage(lang: TranslateLanguage) {
        if (lang.isAuto) return
        _state.update { st ->
            val nextSource = if (st.sourceLang.code == lang.code) st.targetLang else st.sourceLang
            val nextRegister = if (lang.supportsRegister) st.register else TranslationRegister.AUTO
            st.copy(
                sourceLang = nextSource,
                targetLang = lang,
                register = nextRegister,
                convLangB = lang,
            )
        }
        if (_state.value.sourceText.isNotBlank()) {
            translateCurrent()
        }
    }

    fun swapLanguages() {
        val st = _state.value
        val newSource = st.targetLang
        val newTarget = if (st.sourceLang.isAuto) {
            SupportedLanguages.byCode(if (st.targetLang.code == "en") "es" else "en")
        } else {
            st.sourceLang
        }
        val movedText = st.translatedText.ifBlank { st.sourceText }
        _state.update {
            it.copy(
                sourceLang = newSource,
                targetLang = newTarget,
                register = if (newTarget.supportsRegister) it.register else TranslationRegister.AUTO,
                sourceText = movedText,
                translatedText = "",
                transliteration = "",
                activeEntryId = null,
                isCurrentSaved = false,
            )
        }
        if (movedText.isNotBlank()) {
            translateCurrent()
        }
    }

    fun setRegister(register: TranslationRegister) {
        if (_state.value.register == register) return
        _state.update { it.copy(register = register) }
        if (_state.value.sourceText.isNotBlank()) {
            translateCurrent()
        }
    }

    fun setShowTransliteration(show: Boolean) {
        _state.update { it.copy(showTransliteration = show) }
    }

    fun setAutoSpeakConversation(enabled: Boolean) {
        _state.update { it.copy(autoSpeakConversation = enabled) }
    }

    fun toggleConversationFlip() {
        _state.update { it.copy(convFlippedTop = !it.convFlippedTop) }
    }

    fun setConvLanguage(side: Int, lang: TranslateLanguage) {
        if (lang.isAuto) return
        _state.update { st ->
            if (side == 0) {
                val other = if (lang.code == st.convLangB.code) st.convLangA else st.convLangB
                st.copy(convLangA = lang, convLangB = other)
            } else {
                val other = if (lang.code == st.convLangA.code) st.convLangB else st.convLangA
                st.copy(convLangA = other, convLangB = lang)
            }
        }
    }

    fun clearConversation() {
        _state.update { it.copy(convTurns = emptyList(), convLiveTranscript = "") }
    }

    fun updateHistorySearch(query: String) {
        _state.update { it.copy(historySearch = query) }
    }

    fun handleIncomingText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _state.update {
            it.copy(
                sourceLang = SupportedLanguages.auto,
                sourceText = clean,
                translatedText = "",
                transliteration = "",
            )
        }
        translateCurrent()
    }

    fun translateCurrent() {
        val st = _state.value
        val input = st.sourceText.trim()
        if (input.isEmpty()) return

        translateJob?.cancel()
        val srcArg = if (st.sourceLang.isAuto) "auto" else st.sourceLang.name
        val dstLang = st.targetLang
        val reg = st.register

        translateJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isTranslating = true,
                    translatedText = "",
                    transliteration = "",
                    snackbarMessage = "",
                )
            }
            val sb = StringBuilder()
            localCore.translate(
                text = input,
                targetLanguage = dstLang.name,
                sourceLanguage = srcArg,
                register = reg.wireName,
                options = GenerationOptions(maxTokens = 512, temperature = 0.1f),
            ).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> {
                        sb.append(ev.piece)
                        _state.update { it.copy(translatedText = sb.toString().trimStart()) }
                    }
                    is StreamEvent.Completed -> {
                        val finalOut = ev.fullText.ifBlank { sb.toString() }.trim()
                        val translit = TransliterationHelper.toLatinOrEmpty(finalOut)
                        val entry = TranslationEntry(
                            id = UUID.randomUUID().toString(),
                            sourceText = input,
                            translatedText = finalOut,
                            transliteration = translit,
                            sourceCode = st.sourceLang.code,
                            targetCode = dstLang.code,
                            register = reg.wireName,
                            createdAtMs = System.currentTimeMillis(),
                            isSaved = false,
                        )
                        val updatedHistory = withContext(Dispatchers.IO) {
                            TranslationRepository.upsert(getApplication(), entry)
                        }
                        val detail = "${ev.metrics.generatedTokens} tok • ${"%.1f".format(ev.metrics.decodeTokPerSec)} tok/s (${"%.1f".format(ev.metrics.totalMs / 1000.0)}s)"
                        _state.update {
                            it.copy(
                                isTranslating = false,
                                translatedText = finalOut,
                                transliteration = translit,
                                activeEntryId = entry.id,
                                isCurrentSaved = false,
                                history = updatedHistory,
                                lastMetricsDetail = detail,
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(
                                isTranslating = false,
                                snackbarMessage = ev.message,
                            )
                        }
                    }
                }
            }
        }
    }

    fun translateImageUri(imageUri: Uri) {
        val st = _state.value
        val dstLang = st.targetLang
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isTranslatingImage = true,
                    isTranslating = true,
                    sourceText = "Photo",
                    translatedText = "",
                    transliteration = "",
                    snackbarMessage = "",
                )
            }
            val prompt = "Read all visible text in this image and translate it cleanly into ${dstLang.name}. " +
                "Preserve the layout as clear lines. Output only the translated text."
            val sb = StringBuilder()
            localCore.describeImage(
                imageUri = imageUri,
                prompt = prompt,
                options = GenerationOptions(maxTokens = 512, temperature = 0.15f),
            ).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> {
                        sb.append(ev.piece)
                        _state.update { it.copy(translatedText = sb.toString().trimStart()) }
                    }
                    is StreamEvent.Completed -> {
                        val finalOut = ev.fullText.ifBlank { sb.toString() }.trim()
                        val translit = TransliterationHelper.toLatinOrEmpty(finalOut)
                        val entry = TranslationEntry(
                            id = UUID.randomUUID().toString(),
                            sourceText = "[Photo translation]",
                            translatedText = finalOut,
                            transliteration = translit,
                            sourceCode = "auto",
                            targetCode = dstLang.code,
                            createdAtMs = System.currentTimeMillis(),
                            isSaved = false,
                        )
                        val updated = withContext(Dispatchers.IO) {
                            TranslationRepository.upsert(getApplication(), entry)
                        }
                        _state.update {
                            it.copy(
                                isTranslatingImage = false,
                                isTranslating = false,
                                translatedText = finalOut,
                                transliteration = translit,
                                activeEntryId = entry.id,
                                isCurrentSaved = false,
                                history = updated,
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(
                                isTranslatingImage = false,
                                isTranslating = false,
                                snackbarMessage = ev.message,
                            )
                        }
                    }
                }
            }
        }
    }

    fun explainCurrentTranslation() {
        val st = _state.value
        if (st.sourceText.isBlank() || st.translatedText.isBlank()) return
        explainJob?.cancel()
        explainJob = viewModelScope.launch {
            _state.update {
                it.copy(showExplainSheet = true, isExplaining = true, explanationText = "")
            }
            val prompt = listOf(
                ChatMessage(
                    "system",
                    "You are a concise language tutor. Explain the translation briefly in 3–4 short bullet points: key idioms or grammar choices, tone (formal vs. casual), and 1–2 natural alternative phrasings.",
                ),
                ChatMessage(
                    "user",
                    "Original: ${st.sourceText}\nTarget language: ${st.targetLang.name}\nTranslation: ${st.translatedText}",
                ),
            )
            val sb = StringBuilder()
            localCore.generateStream(prompt, GenerationOptions(maxTokens = 320, temperature = 0.3f)).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> {
                        sb.append(ev.piece)
                        _state.update { it.copy(explanationText = sb.toString()) }
                    }
                    is StreamEvent.Completed -> {
                        _state.update {
                            it.copy(
                                isExplaining = false,
                                explanationText = ev.fullText.ifBlank { sb.toString() }.trim(),
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(
                                isExplaining = false,
                                explanationText = "Couldn't generate explanation: ${ev.message}",
                            )
                        }
                    }
                }
            }
        }
    }

    fun dismissExplainSheet() {
        explainJob?.cancel()
        _state.update { it.copy(showExplainSheet = false, isExplaining = false) }
    }

    // --- Voice Input (Translate Tab & Conversation Tab) ---
    @SuppressLint("MissingPermission")
    fun toggleTranslateMic() {
        if (_state.value.isListeningMic) {
            stopMicCapture()
            return
        }
        startMicCapture(
            onPartial = { txt -> _state.update { it.copy(sourceText = txt) } },
            onFinal = { full ->
                _state.update { it.copy(isListeningMic = false, sourceText = full) }
                if (full.isNotBlank()) translateCurrent()
            },
            onError = { msg ->
                _state.update { it.copy(isListeningMic = false, snackbarMessage = msg) }
            },
        )
        _state.update { it.copy(isListeningMic = true, convListeningSide = null) }
    }

    @SuppressLint("MissingPermission")
    fun toggleConversationMic(side: Int) {
        if (_state.value.convListeningSide == side) {
            stopMicCapture()
            return
        }
        if (_state.value.convListeningSide != null || _state.value.isListeningMic) {
            stopMicCapture()
        }
        _state.update { it.copy(convListeningSide = side, convLiveTranscript = "", isListeningMic = false) }
        startMicCapture(
            onPartial = { txt -> _state.update { it.copy(convLiveTranscript = txt) } },
            onFinal = { full ->
                _state.update { it.copy(convListeningSide = null, convLiveTranscript = "") }
                if (full.isNotBlank()) translateConversationTurn(side, full)
            },
            onError = { msg ->
                _state.update { it.copy(convListeningSide = null, convLiveTranscript = "", snackbarMessage = msg) }
            },
        )
    }

    private fun translateConversationTurn(side: Int, spokenText: String) {
        val st = _state.value
        val src = if (side == 0) st.convLangA else st.convLangB
        val dst = if (side == 0) st.convLangB else st.convLangA
        val turnId = UUID.randomUUID().toString()
        val placeholder = ConversationTurn(
            id = turnId,
            speakerSide = side,
            sourceCode = src.code,
            targetCode = dst.code,
            originalText = spokenText,
            translatedText = "…",
        )
        _state.update { it.copy(convTurns = it.convTurns + placeholder) }

        viewModelScope.launch {
            val sb = StringBuilder()
            localCore.translate(
                text = spokenText,
                targetLanguage = dst.name,
                sourceLanguage = src.name,
                options = GenerationOptions(maxTokens = 256, temperature = 0.1f),
            ).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> {
                        sb.append(ev.piece)
                        val partial = sb.toString().trimStart()
                        _state.update { cur ->
                            cur.copy(
                                convTurns = cur.convTurns.map { t ->
                                    if (t.id == turnId) t.copy(translatedText = partial) else t
                                },
                            )
                        }
                    }
                    is StreamEvent.Completed -> {
                        val finalOut = ev.fullText.ifBlank { sb.toString() }.trim()
                        val translit = TransliterationHelper.toLatinOrEmpty(finalOut)
                        _state.update { cur ->
                            cur.copy(
                                convTurns = cur.convTurns.map { t ->
                                    if (t.id == turnId) t.copy(translatedText = finalOut, transliteration = translit) else t
                                },
                            )
                        }
                        if (_state.value.autoSpeakConversation && finalOut.isNotBlank()) {
                            speakText(finalOut, dst)
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update { it.copy(snackbarMessage = ev.message) }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        micJob?.cancel()
        micJob = viewModelScope.launch {
            val sessionId = runCatching {
                localCore.startLiveTranscription(
                    onPartial = onPartial,
                    onSegment = {},
                    onCompleted = { full, _, _ -> onFinal(full.trim()) },
                    onError = { _, msg -> onError(msg) },
                )
            }.getOrElse { e ->
                onError("Set up a Speech model in LocalCore first (${e.message})")
                return@launch
            }
            activeLiveSessionId = sessionId

            withContext(Dispatchers.IO) {
                val sampleRate = 16_000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(sampleRate / 2)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    onError("Microphone couldn't start")
                    return@withContext
                }
                val buf = ShortArray(1600)
                try {
                    recorder.startRecording()
                    while (isActive && (_state.value.isListeningMic || _state.value.convListeningSide != null)) {
                        val read = recorder.read(buf, 0, buf.size)
                        if (read > 0) {
                            val slice = if (read == buf.size) buf.copyOf() else buf.copyOf(read)
                            localCore.feedLiveAudio(sessionId, slice, sampleRate)
                        }
                    }
                } finally {
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                }
            }
        }
    }

    fun stopMicCapture() {
        val sid = activeLiveSessionId
        activeLiveSessionId = null
        _state.update { it.copy(isListeningMic = false, convListeningSide = null) }
        micJob?.cancel()
        micJob = null
        if (sid != null) {
            viewModelScope.launch { localCore.finishLiveTranscription(sid) }
        }
    }

    // --- Saved Phrasebook & History ---
    fun toggleSaveCurrent() {
        val st = _state.value
        val id = st.activeEntryId ?: return
        toggleSaveEntry(id)
    }

    fun toggleSaveEntry(id: String) {
        val current = _state.value.history.firstOrNull { it.id == id } ?: return
        val nextSaved = !current.isSaved
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                TranslationRepository.upsert(getApplication(), current.copy(isSaved = nextSaved))
            }
            _state.update { st ->
                st.copy(
                    history = updated,
                    isCurrentSaved = if (st.activeEntryId == id) nextSaved else st.isCurrentSaved,
                )
            }
        }
    }

    fun deleteEntry(id: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { TranslationRepository.delete(getApplication(), id) }
            _state.update { st ->
                st.copy(
                    history = updated,
                    activeEntryId = if (st.activeEntryId == id) null else st.activeEntryId,
                    isCurrentSaved = if (st.activeEntryId == id) false else st.isCurrentSaved,
                )
            }
        }
    }

    fun clearRecentHistory() {
        viewModelScope.launch {
            val kept = withContext(Dispatchers.IO) { TranslationRepository.clearUnsavedHistory(getApplication()) }
            _state.update { it.copy(history = kept, snackbarMessage = "Recent history cleared") }
        }
    }

    fun openHistoryEntry(entry: TranslationEntry) {
        val src = SupportedLanguages.byCode(entry.sourceCode)
        val dst = SupportedLanguages.byCode(entry.targetCode)
        _state.update {
            it.copy(
                sourceLang = src,
                targetLang = dst,
                sourceText = entry.sourceText,
                translatedText = entry.translatedText,
                transliteration = entry.transliteration,
                activeEntryId = entry.id,
                isCurrentSaved = entry.isSaved,
            )
        }
    }

    // --- Offline TTS Playback ---
    fun speakText(text: String, lang: TranslateLanguage) {
        tts.speak(text, lang.toLocale()) {
            _state.update {
                it.copy(snackbarMessage = "Install an offline TTS engine (e.g. SherpaTTS) in Android Settings to hear speech")
            }
        }
    }

    override fun onCleared() {
        micJob?.cancel()
        translateJob?.cancel()
        explainJob?.cancel()
        tts.shutdown()
        localCore.disconnect()
        super.onCleared()
    }
}
