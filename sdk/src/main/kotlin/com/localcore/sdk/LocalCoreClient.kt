package com.localcore.sdk

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.localcore.sdk.aidl.ILocalCoreService
import com.localcore.sdk.aidl.ITokenStreamCallback
import com.localcore.sdk.aidl.ITranscriptionCallback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Idiomatic Kotlin Coroutines / Flow client for LocalCore's AIDL Bound Service.
 * Requires ZERO INTERNET permission in client apps (Recorder, Journal, Notebook, Translate).
 *
 * Automatically unbinds after [idleUnbindMs] of inactivity (and shortly after one-shot status checks)
 * so Android/GrapheneOS can freeze `:engine` when idle for zero background battery draw.
 */
class LocalCoreClient(
    private val context: Context,
    private val idleUnbindMs: Long = 20_000L,
) {
    private val appContext = context.applicationContext
    private val bindMutex = Mutex()
    private val activeOps = AtomicInteger(0)

    @Volatile
    private var service: ILocalCoreService? = null
    @Volatile
    private var connection: ServiceConnection? = null
    @Volatile
    private var unbindFuture: ScheduledFuture<*>? = null

    val isConnected: Boolean
        get() = service?.asBinder()?.isBinderAlive == true

    private fun cancelScheduledUnbind() {
        unbindFuture?.cancel(false)
        unbindFuture = null
    }

    private fun beginOp() {
        activeOps.incrementAndGet()
        cancelScheduledUnbind()
    }

    private fun endOp(delayMs: Long = idleUnbindMs) {
        val remaining = activeOps.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0 && delayMs > 0L) {
            scheduleIdleUnbind(delayMs)
        }
    }

    private fun scheduleIdleUnbind(delayMs: Long) {
        cancelScheduledUnbind()
        unbindFuture = idleScheduler.schedule(
            {
                if (activeOps.get() == 0) {
                    disconnectInternal()
                }
            },
            delayMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun disconnectInternal() {
        val conn = connection ?: return
        connection = null
        service = null
        runCatching { appContext.unbindService(conn) }
    }

    suspend fun connect(timeoutMs: Long = 10_000L): ILocalCoreService = bindMutex.withLock {
        cancelScheduledUnbind()
        val current = service
        if (current != null && current.asBinder().isBinderAlive) return current

        val deferred = CompletableDeferred<ILocalCoreService>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val iface = ILocalCoreService.Stub.asInterface(binder)
                service = iface
                if (!deferred.isCompleted) deferred.complete(iface)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }

            override fun onBindingDied(name: ComponentName?) {
                service = null
                if (!deferred.isCompleted) {
                    deferred.completeExceptionally(IllegalStateException("LocalCore engine binding died"))
                }
            }
        }

        val intent = Intent(LocalCoreContract.SERVICE_ACTION).apply {
            setClassName(LocalCoreContract.SERVICE_PACKAGE, LocalCoreContract.SERVICE_CLASS)
        }
        val bound = appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        if (!bound) {
            throw IllegalStateException("LocalCore is not installed or refused binding")
        }
        connection = conn

        try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (t: Throwable) {
            runCatching { appContext.unbindService(conn) }
            connection = null
            service = null
            throw t
        }
    }

    fun disconnect() {
        cancelScheduledUnbind()
        activeOps.set(0)
        disconnectInternal()
    }

    suspend fun checkStatus(capability: Capability): FeatureStatus = withContext(Dispatchers.IO) {
        beginOp()
        try {
            val svc = connect()
            FeatureStatus.fromCode(svc.checkStatus(capability.wireName))
        } finally {
            // Release binding quickly after one-shot status checks so `:engine` can freeze when idle
            endOp(delayMs = 2_500L)
        }
    }

    suspend fun getCapabilitiesJson(): JSONObject = withContext(Dispatchers.IO) {
        beginOp()
        try {
            val svc = connect()
            JSONObject(svc.getCapabilitiesJson())
        } finally {
            endOp(delayMs = 5_000L)
        }
    }

    fun generateStream(
        messages: List<ChatMessage>,
        options: GenerationOptions = GenerationOptions(),
    ): Flow<StreamEvent> = streamRequest(
        JSONObject().apply {
            put("task", "prompt")
            put("messages", JSONArray().apply { messages.forEach { put(it.toJson()) } })
            put("options", options.toJson())
        },
    )

    fun summarize(
        text: String,
        style: SummaryStyle = SummaryStyle.THREE_BULLETS,
        options: GenerationOptions = GenerationOptions(maxTokens = 320, temperature = 0.25f),
    ): Flow<StreamEvent> = streamRequest(
        JSONObject().apply {
            put("task", "summarize")
            put("input", text)
            put("style", style.wireName)
            put("options", options.toJson())
        },
    )

    fun rewrite(
        text: String,
        tone: RewriteTone = RewriteTone.CONCISE,
        options: GenerationOptions = GenerationOptions(maxTokens = 384, temperature = 0.35f),
    ): Flow<StreamEvent> = streamRequest(
        JSONObject().apply {
            put("task", "rewrite")
            put("input", text)
            put("tone", tone.wireName)
            put("options", options.toJson())
        },
    )

    fun proofread(
        text: String,
        options: GenerationOptions = GenerationOptions(maxTokens = 384, temperature = 0.15f),
    ): Flow<StreamEvent> = streamRequest(
        JSONObject().apply {
            put("task", "proofread")
            put("input", text)
            put("options", options.toJson())
        },
    )

    fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String = "auto",
        options: GenerationOptions = GenerationOptions(maxTokens = 512, temperature = 0.15f),
        register: String = "auto",
    ): Flow<StreamEvent> = streamRequest(
        JSONObject().apply {
            put("task", "translate")
            put("input", text)
            put("sourceLang", sourceLanguage)
            put("targetLang", targetLanguage)
            put("register", register)
            put("options", options.toJson())
        },
    )

    fun describeImage(
        imageUri: Uri,
        prompt: String = "Describe this image clearly and concisely.",
        options: GenerationOptions = GenerationOptions(maxTokens = 256, temperature = 0.3f),
    ): Flow<StreamEvent> = callbackFlow {
        beginOp()
        val opEnded = AtomicBoolean(false)
        fun finishOp() {
            if (opEnded.compareAndSet(false, true)) endOp()
        }

        val svc = try {
            connect()
        } catch (t: Throwable) {
            finishOp()
            trySend(StreamEvent.Error("", -1, t.message ?: "Connection failed"))
            close()
            return@callbackFlow
        }
        val pfd = appContext.contentResolver.openFileDescriptor(imageUri, "r")
        if (pfd == null) {
            finishOp()
            trySend(StreamEvent.Error("", -2, "Could not open image URI"))
            close()
            return@callbackFlow
        }
        val cb = object : ITokenStreamCallback.Stub() {
            override fun onToken(requestId: String, piece: String) {
                trySend(StreamEvent.Token(requestId, piece))
            }

            override fun onCompleted(requestId: String, fullText: String, metricsJson: String) {
                finishOp()
                trySend(StreamEvent.Completed(requestId, fullText, GenerationMetrics.fromJson(metricsJson)))
                close()
            }

            override fun onError(requestId: String, errorCode: Int, message: String) {
                finishOp()
                trySend(StreamEvent.Error(requestId, errorCode, message))
                close()
            }
        }
        val reqId = try {
            svc.describeImage(pfd, prompt, options.toJson().toString(), cb)
        } catch (t: Throwable) {
            finishOp()
            trySend(StreamEvent.Error("", -3, t.message ?: "describeImage failed"))
            close()
            ""
        } finally {
            runCatching { pfd.close() }
        }
        awaitClose {
            if (reqId.isNotEmpty()) runCatching { svc.cancelRequest(reqId) }
            finishOp()
        }
    }

    suspend fun embedTexts(texts: List<String>): EmbeddingResult = withContext(Dispatchers.IO) {
        beginOp()
        try {
            val svc = connect()
            val bundle = svc.embedTexts(texts.toTypedArray())
            val ok = bundle.getBoolean("ok", false)
            val dims = bundle.getInt("dims", 0)
            val count = bundle.getInt("count", 0)
            val flat = bundle.getFloatArray("values") ?: FloatArray(0)
            val durationMs = bundle.getLong("durationMs", 0L)
            val err = bundle.getString("error")
            val vectors = if (ok && dims > 0 && count > 0 && flat.size >= dims * count) {
                List(count) { idx -> flat.copyOfRange(idx * dims, (idx + 1) * dims) }
            } else {
                emptyList()
            }
            EmbeddingResult(ok = ok, dimensions = dims, vectors = vectors, durationMs = durationMs, error = err)
        } finally {
            endOp()
        }
    }

    fun transcribeAudioFile(
        file: File,
        useVad: Boolean = true,
        language: String = "auto",
    ): Flow<TranscriptionEvent> = callbackFlow {
        val pfd = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()
        if (pfd == null) {
            trySend(TranscriptionEvent.Error("", -2, "Cannot open audio file: ${file.name}"))
            close()
            return@callbackFlow
        }
        transcribePfd(pfd, useVad, language)
    }

    fun transcribeAudioUri(
        uri: Uri,
        useVad: Boolean = true,
        language: String = "auto",
    ): Flow<TranscriptionEvent> = callbackFlow {
        val pfd = appContext.contentResolver.openFileDescriptor(uri, "r")
        if (pfd == null) {
            trySend(TranscriptionEvent.Error("", -2, "Cannot open audio URI"))
            close()
            return@callbackFlow
        }
        transcribePfd(pfd, useVad, language)
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<TranscriptionEvent>.transcribePfd(
        pfd: ParcelFileDescriptor,
        useVad: Boolean,
        language: String,
    ) {
        beginOp()
        val opEnded = AtomicBoolean(false)
        fun finishOp() {
            if (opEnded.compareAndSet(false, true)) endOp()
        }

        val svc = try {
            connect()
        } catch (t: Throwable) {
            finishOp()
            runCatching { pfd.close() }
            trySend(TranscriptionEvent.Error("", -1, t.message ?: "Connection failed"))
            close()
            return
        }
        val opts = JSONObject()
            .put("useVad", useVad)
            .put("language", language)
            .toString()
        val cb = object : ITranscriptionCallback.Stub() {
            override fun onPartial(requestId: String, partialText: String) {
                trySend(TranscriptionEvent.Partial(requestId, partialText))
            }

            override fun onSegment(requestId: String, startMs: Long, endMs: Long, text: String) {
                trySend(TranscriptionEvent.Segment(requestId, TranscriptionSegment(startMs, endMs, text)))
            }

            override fun onCompleted(requestId: String, fullText: String, segmentsJson: String, metricsJson: String) {
                finishOp()
                val m = runCatching { JSONObject(metricsJson) }.getOrNull()
                trySend(
                    TranscriptionEvent.Completed(
                        requestId = requestId,
                        fullText = fullText,
                        segments = TranscriptionSegment.listFromJson(segmentsJson),
                        durationMs = m?.optLong("durationMs", 0L) ?: 0L,
                        audioDurationMs = m?.optLong("audioDurationMs", 0L) ?: 0L,
                    ),
                )
                close()
            }

            override fun onError(requestId: String, errorCode: Int, message: String) {
                finishOp()
                trySend(TranscriptionEvent.Error(requestId, errorCode, message))
                close()
            }
        }
        val reqId = try {
            svc.transcribeAudio(pfd, opts, cb)
        } catch (t: Throwable) {
            finishOp()
            trySend(TranscriptionEvent.Error("", -3, t.message ?: "transcribeAudio failed"))
            close()
            ""
        } finally {
            runCatching { pfd.close() }
        }
        awaitClose {
            if (reqId.isNotEmpty()) runCatching { svc.cancelRequest(reqId) }
            finishOp()
        }
    }

    suspend fun startLiveTranscription(
        language: String = "auto",
        onPartial: (String) -> Unit = {},
        onSegment: (TranscriptionSegment) -> Unit = {},
        onCompleted: (String, List<TranscriptionSegment>, Long) -> Unit = { _, _, _ -> },
        onError: (Int, String) -> Unit = { _, _ -> },
    ): String = withContext(Dispatchers.IO) {
        beginOp()
        val opEnded = AtomicBoolean(false)
        fun finishOp() {
            if (opEnded.compareAndSet(false, true)) endOp()
        }

        try {
            val svc = connect()
            val opts = JSONObject().put("language", language).toString()
            val cb = object : ITranscriptionCallback.Stub() {
                override fun onPartial(requestId: String, partialText: String) = onPartial(partialText)
                override fun onSegment(requestId: String, startMs: Long, endMs: Long, text: String) =
                    onSegment(TranscriptionSegment(startMs, endMs, text))
                override fun onCompleted(requestId: String, fullText: String, segmentsJson: String, metricsJson: String) {
                    finishOp()
                    val dur = runCatching { JSONObject(metricsJson).optLong("durationMs", 0L) }.getOrDefault(0L)
                    onCompleted(fullText, TranscriptionSegment.listFromJson(segmentsJson), dur)
                }
                override fun onError(requestId: String, errorCode: Int, message: String) {
                    finishOp()
                    onError(errorCode, message)
                }
            }
            svc.startLiveTranscription(opts, cb)
        } catch (t: Throwable) {
            finishOp()
            throw t
        }
    }

    suspend fun feedLiveAudio(sessionId: String, pcm16: ShortArray, sampleRate: Int = 16_000) {
        val svc = service ?: return
        val bytes = ByteArray(pcm16.size * 2)
        for (i in pcm16.indices) {
            val s = pcm16[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        svc.feedLiveAudio(sessionId, bytes, sampleRate)
    }

    suspend fun feedLiveAudioBytes(sessionId: String, pcm16LeBytes: ByteArray, sampleRate: Int = 16_000) {
        val svc = service ?: return
        svc.feedLiveAudio(sessionId, pcm16LeBytes, sampleRate)
    }

    suspend fun finishLiveTranscription(sessionId: String) {
        val svc = service ?: return
        withContext(Dispatchers.IO) {
            svc.finishLiveTranscription(sessionId)
        }
    }

    suspend fun cancelRequest(requestId: String) {
        val svc = service ?: return
        runCatching { svc.cancelRequest(requestId) }
    }

    suspend fun unloadModels() {
        beginOp()
        try {
            val svc = connect()
            withContext(Dispatchers.IO) { svc.unloadModels() }
        } finally {
            endOp(delayMs = 1_500L)
        }
    }

    companion object {
        private val idleScheduler = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "lc-client-idle").apply { isDaemon = true }
        }

        /**
         * Creates an Intent that opens LocalCore directly to the Models tab filtered to [capability].
         */
        fun createSetupIntent(capability: Capability): Intent =
            Intent(LocalCoreContract.ACTION_SETUP_CAPABILITY).apply {
                setPackage(LocalCoreContract.SERVICE_PACKAGE)
                putExtra(LocalCoreContract.EXTRA_CAPABILITY, capability.wireName)
            }
    }

    private fun streamRequest(payload: JSONObject): Flow<StreamEvent> = callbackFlow {
        beginOp()
        val opEnded = AtomicBoolean(false)
        fun finishOp() {
            if (opEnded.compareAndSet(false, true)) endOp()
        }

        val svc = try {
            connect()
        } catch (t: Throwable) {
            finishOp()
            trySend(StreamEvent.Error("", -1, t.message ?: "Connection failed"))
            close()
            return@callbackFlow
        }
        val cb = object : ITokenStreamCallback.Stub() {
            override fun onToken(requestId: String, piece: String) {
                trySend(StreamEvent.Token(requestId, piece))
            }

            override fun onCompleted(requestId: String, fullText: String, metricsJson: String) {
                finishOp()
                trySend(StreamEvent.Completed(requestId, fullText, GenerationMetrics.fromJson(metricsJson)))
                close()
            }

            override fun onError(requestId: String, errorCode: Int, message: String) {
                finishOp()
                trySend(StreamEvent.Error(requestId, errorCode, message))
                close()
            }
        }
        val reqId = try {
            svc.generateStream(payload.toString(), cb)
        } catch (t: Throwable) {
            finishOp()
            trySend(StreamEvent.Error("", -3, t.message ?: "generateStream failed"))
            close()
            ""
        }
        awaitClose {
            if (reqId.isNotEmpty()) runCatching { svc.cancelRequest(reqId) }
            finishOp()
        }
    }
}
