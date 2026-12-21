package com.akshaykadam.pixelboard.extension.govorun;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 * Official Govorun 2 (amidexe/govorun-lite) Recognition API v1 contract constants
 * and human-readable Russian error descriptions.
 *
 * Transport: bind-only AIDL (com.govorun.api.RECOGNITION_SERVICE).
 * Audio format: PCM 16 kHz, mono, 16-bit signed via ParcelFileDescriptor.
 * Authorization: getAuthorizationStatus(pkg) -> createAuthorizationRequest(pkg) one-shot PendingIntent.
 */
public final class ReikoGovorunApiContract {
    public static final String GOVORUN_PACKAGE = "com.govorun.lite";
    public static final String SERVICE_CLASS = "com.govorun.lite.api.RecognitionService";
    public static final String ACTION_RECOGNITION_SERVICE = "com.govorun.api.RECOGNITION_SERVICE";
    public static final int PROTOCOL_VERSION = 1;

    // Audio contract
    public static final int SAMPLE_RATE_HZ = 16000;
    public static final int CHANNEL_COUNT = 1;
    public static final int BITS_PER_SAMPLE = 16;

    // Authorization status
    public static final int AUTHORIZATION_REQUIRED = 0;
    public static final int AUTHORIZATION_GRANTED = 1;

    // RecognitionApi.kt error codes (1..9)
    public static final int ERROR_UNAUTHORIZED = 1;
    public static final int ERROR_BUSY = 2;
    public static final int ERROR_MODEL_UNAVAILABLE = 3;
    public static final int ERROR_INVALID_AUDIO = 4;
    public static final int ERROR_RECOGNITION_FAILED = 5;
    public static final int ERROR_UNSUPPORTED_VERSION = 6;
    public static final int ERROR_CANCELED = 7;
    public static final int ERROR_LIMIT_EXCEEDED = 8;
    public static final int ERROR_PREEMPTED = 9;

    private ReikoGovorunApiContract() {}

    public static Intent buildBindIntent() {
        Intent intent = new Intent(ACTION_RECOGNITION_SERVICE);
        intent.setComponent(new ComponentName(GOVORUN_PACKAGE, SERVICE_CLASS));
        return intent;
    }

    public static boolean isGovorunInstalled(Context context) {
        if (context == null) return false;
        try {
            context.getPackageManager().getPackageInfo(GOVORUN_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static String formatError(int code, String safeMessage) {
        String prefix;
        switch (code) {
            case ERROR_UNAUTHORIZED:
                prefix = "Нет разрешения (код 1): разреши доступ в «Говорун → API для приложений»";
                break;
            case ERROR_BUSY:
                prefix = "Говорун занят другой сессией (код 2)";
                break;
            case ERROR_MODEL_UNAVAILABLE:
                prefix = "Модель в Говоруне не загружена (код 3)";
                break;
            case ERROR_INVALID_AUDIO:
                prefix = "Неверный формат аудио (нужно PCM 16 кГц моно 16-бит, код 4)";
                break;
            case ERROR_RECOGNITION_FAILED:
                prefix = "Ошибка распознавания Говоруна (код 5)";
                break;
            case ERROR_UNSUPPORTED_VERSION:
                prefix = "Несовместимая версия протокола Говоруна (код 6)";
                break;
            case ERROR_CANCELED:
                prefix = "Сессия отменена (код 7)";
                break;
            case ERROR_LIMIT_EXCEEDED:
                prefix = "Превышен лимит длины/результата (код 8)";
                break;
            case ERROR_PREEMPTED:
                prefix = "Прервано собственной диктовкой Говоруна (код 9)";
                break;
            default:
                prefix = "Ошибка Говоруна (код " + code + ")";
                break;
        }
        if (safeMessage != null && !safeMessage.trim().isEmpty()) {
            return prefix + ": " + safeMessage.trim();
        }
        return prefix;
    }
}
