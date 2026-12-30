package com.akshaykadam.pixelboard.extension.govorun;

/**
 * 29.39: Thin JNI bridge to librupunct_jni.so (which dynamically binds to sherpa-onnx's
 * bundled libonnxruntime.so via OrtGetApiBase v17 — zero duplicate .so, zero AAR conflict).
 */
public final class ReikoRuPunctNative {
    private static volatile boolean loaded = false;
    private static volatile String loadError = "";

    static {
        try {
            // Ensure libonnxruntime.so from sherpa-onnx is loaded in the process namespace first
            try {
                System.loadLibrary("onnxruntime");
            } catch (Throwable ignored) {}
            System.loadLibrary("rupunct_jni");
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
            loadError = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        }
    }

    private ReikoRuPunctNative() {}

    public static boolean isAvailable() {
        if (!loaded) return false;
        try {
            return nativeProbe();
        } catch (Throwable t) {
            loadError = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return false;
        }
    }

    public static String getLoadError() {
        if (!loaded) return loadError;
        try {
            String ne = nativeLastError();
            return (ne != null && !ne.isEmpty()) ? ne : loadError;
        } catch (Throwable ignored) {
            return loadError;
        }
    }

    public static native boolean nativeProbe();
    public static native String nativeLastError();
    public static native long nativeCreateSession(String modelPath, int numThreads);
    public static native void nativeReleaseSession(long handle);
    public static native int[] nativeRunArgmax(long handle, long[] inputIds, long[] attentionMask, long[] tokenTypeIds);
}
