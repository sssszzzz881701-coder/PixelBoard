#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static _Thread_local char g_last_err[512] = {0};

static void set_err(const char *msg) {
    if (!msg) {
        g_last_err[0] = '\0';
        return;
    }
    strncpy(g_last_err, msg, sizeof(g_last_err) - 1);
    g_last_err[sizeof(g_last_err) - 1] = '\0';
}

JNIEXPORT jint JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeVersion(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_version();
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeLastError(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_err);
}

JNIEXPORT jlong JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeLoadFile(
        JNIEnv *env, jclass clazz, jstring jAsrPath, jstring jVadPath) {
    (void)clazz;
    set_err("");
    if (!jAsrPath || !jVadPath) {
        set_err("null path");
        return 0;
    }
    const char *asrPath = (*env)->GetStringUTFChars(env, jAsrPath, NULL);
    const char *vadPath = (*env)->GetStringUTFChars(env, jVadPath, NULL);
    if (!asrPath || !vadPath) {
        if (asrPath) (*env)->ReleaseStringUTFChars(env, jAsrPath, asrPath);
        if (vadPath) (*env)->ReleaseStringUTFChars(env, jVadPath, vadPath);
        set_err("GetStringUTFChars OOM");
        return 0;
    }
    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asrPath, vadPath, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, jAsrPath, asrPath);
    (*env)->ReleaseStringUTFChars(env, jVadPath, vadPath);
    if (!m) {
        set_err(err[0] ? err : "tinyasr_load_file failed");
        return 0;
    }
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSetThreads(
        JNIEnv *env, jclass clazz, jlong modelPtr, jint threads) {
    (void)env;
    (void)clazz;
    if (modelPtr == 0) return;
    tinyasr_set_threads((tinyasr_models *)(intptr_t)modelPtr, (uint32_t)(threads > 0 ? threads : 4));
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeFreeModel(
        JNIEnv *env, jclass clazz, jlong modelPtr) {
    (void)env;
    (void)clazz;
    if (modelPtr == 0) return;
    tinyasr_free((tinyasr_models *)(intptr_t)modelPtr);
}

JNIEXPORT jlong JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSessionNew(
        JNIEnv *env, jclass clazz, jlong modelPtr, jstring jLang, jint beam, jboolean lowCpu) {
    (void)clazz;
    set_err("");
    if (modelPtr == 0 || !jLang) {
        set_err("null model or lang");
        return 0;
    }
    const char *lang = (*env)->GetStringUTFChars(env, jLang, NULL);
    if (!lang) {
        set_err("GetStringUTFChars OOM");
        return 0;
    }
    char err[512] = {0};
    tinyasr_session *s = tinyasr_session_new(
            (const tinyasr_models *)(intptr_t)modelPtr,
            lang,
            NULL,
            (uint32_t)(beam >= 0 ? beam : 0),
            lowCpu ? 1 : 0,
            err,
            sizeof(err));
    (*env)->ReleaseStringUTFChars(env, jLang, lang);
    if (!s) {
        set_err(err[0] ? err : "tinyasr_session_new failed");
        return 0;
    }
    return (jlong)(intptr_t)s;
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSessionSetContext(
        JNIEnv *env, jclass clazz, jlong sessionPtr, jstring jTitle, jstring jDesc, jstring jCaption, jfloat score) {
    (void)clazz;
    if (sessionPtr == 0) return;
    const char *title = jTitle ? (*env)->GetStringUTFChars(env, jTitle, NULL) : NULL;
    const char *desc = jDesc ? (*env)->GetStringUTFChars(env, jDesc, NULL) : NULL;
    const char *caption = jCaption ? (*env)->GetStringUTFChars(env, jCaption, NULL) : NULL;
    tinyasr_session_set_context((tinyasr_session *)(intptr_t)sessionPtr, title, desc, caption, score);
    if (title) (*env)->ReleaseStringUTFChars(env, jTitle, title);
    if (desc) (*env)->ReleaseStringUTFChars(env, jDesc, desc);
    if (caption) (*env)->ReleaseStringUTFChars(env, jCaption, caption);
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSessionPush(
        JNIEnv *env, jclass clazz, jlong sessionPtr, jfloatArray jPcm, jint count) {
    (void)clazz;
    if (sessionPtr == 0 || !jPcm || count <= 0) return NULL;
    jsize arrLen = (*env)->GetArrayLength(env, jPcm);
    if (count > arrLen) count = arrLen;
    jfloat *buf = (*env)->GetFloatArrayElements(env, jPcm, NULL);
    if (!buf) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *)(intptr_t)sessionPtr, buf, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, jPcm, buf, JNI_ABORT);
    if (!json || !json[0]) return NULL;
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSessionFinish(
        JNIEnv *env, jclass clazz, jlong sessionPtr) {
    (void)clazz;
    if (sessionPtr == 0) return NULL;
    const char *json = tinyasr_session_finish((tinyasr_session *)(intptr_t)sessionPtr);
    if (!json || !json[0]) return NULL;
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoTinyAsrNative_nativeSessionFree(
        JNIEnv *env, jclass clazz, jlong sessionPtr) {
    (void)env;
    (void)clazz;
    if (sessionPtr == 0) return;
    tinyasr_session_free((tinyasr_session *)(intptr_t)sessionPtr);
}
