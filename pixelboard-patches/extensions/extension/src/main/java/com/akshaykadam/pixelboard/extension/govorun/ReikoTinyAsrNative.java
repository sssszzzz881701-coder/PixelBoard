package com.akshaykadam.pixelboard.extension.govorun;

/**
 * 29.23: Thin JNI bridge to Telegram's open-source TinyASR (Rust C-API, GPL-3.0).
 * Fails closed gracefully if libtinyasr_jni.so is not bundled in the APK.
 */
public final class ReikoTinyAsrNative {
    private static volatile boolean loaded = false;
    private static volatile String loadError = "";

    static {
        try {
            System.loadLibrary("tinyasr_jni");
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
            loadError = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    private ReikoTinyAsrNative() {}

    public static boolean isLoaded() {
        return loaded;
    }

    public static String getLoadError() {
        return loadError;
    }

    public static native int nativeVersion();
    public static native String nativeLastError();
    public static native long nativeLoadFile(String asrPath, String vadPath);
    public static native void nativeSetThreads(long modelPtr, int threads);
    public static native void nativeFreeModel(long modelPtr);
    public static native long nativeSessionNew(long modelPtr, String lang, int beam, boolean lowCpu);
    public static native void nativeSessionSetContext(long sessionPtr, String title, String description, String caption, float score);
    public static native String nativeSessionPush(long sessionPtr, float[] pcm, int count);
    public static native String nativeSessionFinish(long sessionPtr);
    public static native void nativeSessionFree(long sessionPtr);
}
