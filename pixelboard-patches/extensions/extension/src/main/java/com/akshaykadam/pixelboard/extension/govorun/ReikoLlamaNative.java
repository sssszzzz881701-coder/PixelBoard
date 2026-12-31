package com.akshaykadam.pixelboard.extension.govorun;

/**
 * 29.52: Thin JNI binding for libreiko_llama_jni.so (llama.cpp + Adreno Vulkan GPU + CPU fallback).
 * Zero reflection, zero Jackson/SLF4J bloat, safe UnsatisfiedLinkError handling.
 */
public final class ReikoLlamaNative {
    private static volatile boolean loadAttempted = false;
    private static volatile boolean loaded = false;
    private static volatile String lastLoadError = "";

    private ReikoLlamaNative() {}

    public static boolean isAvailable() {
        ensureLoaded();
        return loaded;
    }

    public static String getLastLoadError() {
        return lastLoadError == null ? "" : lastLoadError;
    }

    private static void ensureLoaded() {
        if (loadAttempted) return;
        synchronized (ReikoLlamaNative.class) {
            if (loadAttempted) return;
            loadAttempted = true;
            try {
                System.loadLibrary("reiko_llama_jni");
                loaded = true;
                lastLoadError = "";
            } catch (Throwable t) {
                loaded = false;
                lastLoadError = t.getClass().getSimpleName()
                        + (t.getMessage() != null ? (": " + t.getMessage()) : "");
            }
        }
    }

    public static boolean isVulkanAvailable() {
        if (!isAvailable()) return false;
        try {
            return nativeIsVulkanAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getBackendInfo() {
        if (!isAvailable()) return "unavailable";
        try {
            String info = nativeGetBackendInfo();
            return info == null ? "CPU" : info;
        } catch (Throwable ignored) {
            return "CPU";
        }
    }

    public static boolean wasLastRunGpu() {
        if (!isAvailable()) return false;
        try {
            return nativeWasLastRunGpu();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getLastMetricsJson() {
        if (!isAvailable()) return "{}";
        try {
            String m = nativeGetLastMetrics();
            return m == null ? "{}" : m;
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    public static boolean isModelLoaded() {
        if (!isAvailable()) return false;
        try {
            return nativeIsModelLoaded();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void unload() {
        if (!isAvailable()) return;
        try {
            nativeUnload();
        } catch (Throwable ignored) {}
    }

    public static String complete(
            String modelPath, String prompt, int nGpuLayers, int nCtx, int nThreads, int maxTokens) {
        if (!isAvailable()) return null;
        return nativeComplete(modelPath, prompt, nGpuLayers, nCtx, nThreads, maxTokens);
    }

    private static native boolean nativeIsVulkanAvailable();
    private static native String nativeGetBackendInfo();
    private static native boolean nativeWasLastRunGpu();
    private static native String nativeGetLastMetrics();
    private static native boolean nativeIsModelLoaded();
    private static native void nativeUnload();
    private static native String nativeComplete(
            String modelPath, String prompt, int nGpuLayers, int nCtx, int nThreads, int maxTokens);
}
