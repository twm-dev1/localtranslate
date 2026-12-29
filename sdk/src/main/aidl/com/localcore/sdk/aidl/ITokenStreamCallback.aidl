package com.localcore.sdk.aidl;

oneway interface ITokenStreamCallback {
    void onToken(String requestId, String piece);
    void onCompleted(String requestId, String fullText, String metricsJson);
    void onError(String requestId, int errorCode, String message);
}
