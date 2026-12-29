package com.localcore.sdk.aidl;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import com.localcore.sdk.aidl.ITokenStreamCallback;
import com.localcore.sdk.aidl.ITranscriptionCallback;

interface ILocalCoreService {
    int getProtocolVersion();

    /**
     * Checks feature readiness for a capability ("text", "vision", "embeddings", "speech").
     * Returns FeatureStatus.code (0=AVAILABLE, 1=DOWNLOADABLE, 2=DOWNLOADING, 3=UNAVAILABLE,
     * 4=UNAUTHORIZED, 5=PENDING_APPROVAL).
     */
    int checkStatus(String capability);

    /**
     * Returns a JSON descriptor of active models, context window, backend, and memory state.
     */
    String getCapabilitiesJson();

    /**
     * Runs text generation or turnkey tasks (prompt, summarize, rewrite, proofread, translate).
     * Returns a requestId that may be passed to cancelRequest().
     */
    String generateStream(String requestJson, ITokenStreamCallback callback);

    /**
     * Describes or answers a question about an image passed via ParcelFileDescriptor (JPEG/PNG/WEBP).
     */
    String describeImage(
        in ParcelFileDescriptor imageFd,
        String prompt,
        String optionsJson,
        ITokenStreamCallback callback
    );

    /**
     * Computes L2-normalized dense embeddings for one or more texts.
     * Bundle keys: "ok" (Boolean), "dims" (Int), "count" (Int), "values" (FloatArray flattened),
     * "durationMs" (Long), "error" (String).
     */
    Bundle embedTexts(in String[] texts);

    /**
     * Transcribes an audio file (WAV/M4A/MP3/OGG/PCM) with optional Silero VAD segmentation.
     */
    String transcribeAudio(
        in ParcelFileDescriptor audioFd,
        String optionsJson,
        ITranscriptionCallback callback
    );

    /**
     * Live streaming speech-to-text session for Recorder / Voice Journal / Voice Translate.
     */
    String startLiveTranscription(String optionsJson, ITranscriptionCallback callback);
    void feedLiveAudio(String sessionId, in byte[] pcm16LeBytes, int sampleRate);
    void finishLiveTranscription(String sessionId);

    void cancelRequest(String requestId);

    /**
     * Requests immediate unloading of resident native models (authorized apps only).
     */
    void unloadModels();
}
