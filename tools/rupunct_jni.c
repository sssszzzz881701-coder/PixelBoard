#include <pthread.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
#include <android/log.h>

#ifndef ORT_API_VERSION
#define ORT_API_VERSION 17
#endif
#include "onnxruntime_c_api.h"

#define LOG_TAG "ReikoRuPunctJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static _Thread_local char g_last_err[512] = {0};

static void set_err(const char *msg) {
    if (!msg) {
        g_last_err[0] = '\0';
        return;
    }
    strncpy(g_last_err, msg, sizeof(g_last_err) - 1);
    g_last_err[sizeof(g_last_err) - 1] = '\0';
}

typedef const OrtApiBase *(ORT_API_CALL *OrtGetApiBaseFn)(void);

static const OrtApi *g_ort = NULL;
static void *g_ort_dl = NULL;
static pthread_once_t g_ort_once = PTHREAD_ONCE_INIT;

static void init_ort_api_once(void) {
    g_ort_dl = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_LOCAL);
    if (!g_ort_dl) {
        g_ort_dl = dlopen("libonnxruntime.so", RTLD_LAZY);
    }
    if (!g_ort_dl) {
        const char *de = dlerror();
        set_err(de ? de : "dlopen(libonnxruntime.so) failed");
        return;
    }
    OrtGetApiBaseFn get_base = (OrtGetApiBaseFn)dlsym(g_ort_dl, "OrtGetApiBase");
    if (!get_base) {
        set_err("dlsym(OrtGetApiBase) failed");
        return;
    }
    const OrtApiBase *base = get_base();
    if (!base || !base->GetApi) {
        set_err("OrtGetApiBase returned NULL");
        return;
    }
    g_ort = base->GetApi(ORT_API_VERSION);
    if (!g_ort) {
        set_err("OrtApi v17 unavailable in libonnxruntime.so");
    }
}

static const OrtApi *ensure_ort_api(void) {
    pthread_once(&g_ort_once, init_ort_api_once);
    return g_ort;
}

typedef struct {
    OrtEnv *env;
    OrtSession *session;
    OrtMemoryInfo *mem_info;
} RuPunctHandle;

static int check_status(const OrtApi *ort, OrtStatus *st) {
    if (!st) return 1;
    const char *msg = ort->GetErrorMessage(st);
    set_err(msg ? msg : "ORT error");
    LOGE("ORT error: %s", g_last_err);
    ort->ReleaseStatus(st);
    return 0;
}

JNIEXPORT jboolean JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoRuPunctNative_nativeProbe(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    set_err("");
    return ensure_ort_api() != NULL ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoRuPunctNative_nativeLastError(
        JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_err);
}

JNIEXPORT jlong JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoRuPunctNative_nativeCreateSession(
        JNIEnv *env, jclass clazz, jstring jModelPath, jint numThreads) {
    (void)clazz;
    set_err("");
    const OrtApi *ort = ensure_ort_api();
    if (!ort) return 0;
    if (!jModelPath) {
        set_err("null model path");
        return 0;
    }
    const char *modelPath = (*env)->GetStringUTFChars(env, jModelPath, NULL);
    if (!modelPath) {
        set_err("GetStringUTFChars failed");
        return 0;
    }

    RuPunctHandle *h = (RuPunctHandle *)calloc(1, sizeof(RuPunctHandle));
    if (!h) {
        (*env)->ReleaseStringUTFChars(env, jModelPath, modelPath);
        set_err("oom handle");
        return 0;
    }

    OrtSessionOptions *opts = NULL;
    int ok = 0;

    if (!check_status(ort, ort->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "ReikoRuPunct", &h->env))) {
        goto cleanup;
    }
    if (!check_status(ort, ort->CreateSessionOptions(&opts))) {
        goto cleanup;
    }
    int threads = (numThreads > 0 && numThreads <= 8) ? (int)numThreads : 2;
    (void)ort->SetIntraOpNumThreads(opts, threads);
    (void)ort->SetInterOpNumThreads(opts, 1);
    (void)ort->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL);

    if (!check_status(ort, ort->CreateSession(h->env, modelPath, opts, &h->session))) {
        goto cleanup;
    }
    if (!check_status(ort, ort->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &h->mem_info))) {
        goto cleanup;
    }
    ok = 1;

cleanup:
    if (opts) ort->ReleaseSessionOptions(opts);
    (*env)->ReleaseStringUTFChars(env, jModelPath, modelPath);
    if (!ok) {
        if (h->mem_info) ort->ReleaseMemoryInfo(h->mem_info);
        if (h->session) ort->ReleaseSession(h->session);
        if (h->env) ort->ReleaseEnv(h->env);
        free(h);
        return 0;
    }
    return (jlong)(intptr_t)h;
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoRuPunctNative_nativeReleaseSession(
        JNIEnv *env, jclass clazz, jlong handlePtr) {
    (void)env;
    (void)clazz;
    if (handlePtr == 0) return;
    const OrtApi *ort = ensure_ort_api();
    RuPunctHandle *h = (RuPunctHandle *)(intptr_t)handlePtr;
    if (ort) {
        if (h->mem_info) ort->ReleaseMemoryInfo(h->mem_info);
        if (h->session) ort->ReleaseSession(h->session);
        if (h->env) ort->ReleaseEnv(h->env);
    }
    free(h);
}

JNIEXPORT jintArray JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoRuPunctNative_nativeRunArgmax(
        JNIEnv *env, jclass clazz, jlong handlePtr,
        jlongArray jInputIds, jlongArray jAttentionMask, jlongArray jTokenTypeIds) {
    (void)clazz;
    set_err("");
    if (handlePtr == 0 || !jInputIds || !jAttentionMask || !jTokenTypeIds) {
        set_err("invalid args");
        return NULL;
    }
    const OrtApi *ort = ensure_ort_api();
    if (!ort) return NULL;
    RuPunctHandle *h = (RuPunctHandle *)(intptr_t)handlePtr;

    jsize seqLen = (*env)->GetArrayLength(env, jInputIds);
    jsize maskLen = (*env)->GetArrayLength(env, jAttentionMask);
    jsize typeLen = (*env)->GetArrayLength(env, jTokenTypeIds);
    if (seqLen <= 0 || seqLen > 512 || maskLen < seqLen || typeLen < seqLen) {
        set_err("invalid seqLen or mismatched input arrays");
        return NULL;
    }

    jlong *ids = (*env)->GetLongArrayElements(env, jInputIds, NULL);
    jlong *mask = (*env)->GetLongArrayElements(env, jAttentionMask, NULL);
    jlong *types = (*env)->GetLongArrayElements(env, jTokenTypeIds, NULL);
    if (!ids || !mask || !types) {
        if (ids) (*env)->ReleaseLongArrayElements(env, jInputIds, ids, JNI_ABORT);
        if (mask) (*env)->ReleaseLongArrayElements(env, jAttentionMask, mask, JNI_ABORT);
        if (types) (*env)->ReleaseLongArrayElements(env, jTokenTypeIds, types, JNI_ABORT);
        set_err("GetLongArrayElements failed");
        return NULL;
    }

    int64_t shape[2] = {1, (int64_t)seqLen};
    size_t byteLen = (size_t)seqLen * sizeof(int64_t);

    OrtValue *tIds = NULL;
    OrtValue *tMask = NULL;
    OrtValue *tTypes = NULL;
    OrtValue *tOut = NULL;
    OrtTensorTypeAndShapeInfo *outInfo = NULL;
    jintArray result = NULL;

    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, ids, byteLen, shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &tIds))) {
        goto done;
    }
    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, mask, byteLen, shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &tMask))) {
        goto done;
    }
    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, types, byteLen, shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &tTypes))) {
        goto done;
    }

    const char *inputNames[3] = {"input_ids", "attention_mask", "token_type_ids"};
    const OrtValue *inputs[3] = {tIds, tMask, tTypes};
    const char *outputNames[1] = {"logits"};

    if (!check_status(ort, ort->Run(
            h->session, NULL, inputNames, inputs, 3, outputNames, 1, &tOut))) {
        goto done;
    }

    if (!check_status(ort, ort->GetTensorTypeAndShape(tOut, &outInfo))) {
        goto done;
    }
    size_t dimsCount = 0;
    if (!check_status(ort, ort->GetDimensionsCount(outInfo, &dimsCount)) || dimsCount != 3) {
        set_err("unexpected logits rank");
        goto done;
    }
    int64_t outDims[3] = {0, 0, 0};
    if (!check_status(ort, ort->GetDimensions(outInfo, outDims, 3))) {
        goto done;
    }
    int64_t outSeq = outDims[1];
    int64_t numClasses = outDims[2];
    if (outDims[0] < 1 || outSeq <= 0 || numClasses <= 0) {
        set_err("invalid logits dims");
        goto done;
    }

    float *logits = NULL;
    if (!check_status(ort, ort->GetTensorMutableData(tOut, (void **)&logits)) || !logits) {
        set_err("GetTensorMutableData failed");
        goto done;
    }

    jsize n = (jsize)(outSeq < seqLen ? outSeq : seqLen);
    jint *argmax = (jint *)malloc((size_t)n * sizeof(jint));
    if (!argmax) {
        set_err("oom argmax");
        goto done;
    }
    for (jsize i = 0; i < n; i++) {
        const float *row = logits + ((size_t)i * (size_t)numClasses);
        int bestIdx = 0;
        float bestVal = row[0];
        for (int64_t c = 1; c < numClasses; c++) {
            if (row[c] > bestVal) {
                bestVal = row[c];
                bestIdx = (int)c;
            }
        }
        argmax[i] = (jint)bestIdx;
    }

    result = (*env)->NewIntArray(env, n);
    if (result) {
        (*env)->SetIntArrayRegion(env, result, 0, n, argmax);
    }
    free(argmax);

done:
    if (outInfo) ort->ReleaseTensorTypeAndShapeInfo(outInfo);
    if (tOut) ort->ReleaseValue(tOut);
    if (tTypes) ort->ReleaseValue(tTypes);
    if (tMask) ort->ReleaseValue(tMask);
    if (tIds) ort->ReleaseValue(tIds);
    (*env)->ReleaseLongArrayElements(env, jInputIds, ids, JNI_ABORT);
    (*env)->ReleaseLongArrayElements(env, jAttentionMask, mask, JNI_ABORT);
    (*env)->ReleaseLongArrayElements(env, jTokenTypeIds, types, JNI_ABORT);
    return result;
}
