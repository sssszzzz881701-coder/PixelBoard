package com.govorun.api.v1;

oneway interface IRecognitionCallback {
    void onFinalResult(String sessionId, String text);
    void onError(String sessionId, int code, String safeMessage);
    void onFinalResultTimed(
        String sessionId,
        String text,
        in long[] wordStartsMs,
        in long[] wordEndsMs,
        in String[] words
    );
}
