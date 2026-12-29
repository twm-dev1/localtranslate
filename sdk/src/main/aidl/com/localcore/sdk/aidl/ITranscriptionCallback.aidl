package com.localcore.sdk.aidl;

oneway interface ITranscriptionCallback {
    void onPartial(String requestId, String partialText);
    void onSegment(String requestId, long startMs, long endMs, String text);
    void onCompleted(String requestId, String fullText, String segmentsJson, String metricsJson);
    void onError(String requestId, int errorCode, String message);
}
