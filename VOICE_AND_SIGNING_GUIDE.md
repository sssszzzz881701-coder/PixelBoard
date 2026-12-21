# Постоянный ключ подписи и параметры GigaAM-v4 / Govorun API v1

## Постоянный ключ подписи (один раз)
```bash
keytool -genkeypair -v -storetype PKCS12 -keystore reiko-release.jks -alias reiko -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Reiko, OU=Mobile, O=Reiko, C=RU"
base64 -w 0 reiko-release.jks
```
Секреты GitHub (Settings -> Secrets and variables -> Actions):
- `PIXELBOARD_KEYSTORE_BASE64` — строка Base64
- `PIXELBOARD_KEYSTORE_PASSWORD` — пароль хранилища
- `PIXELBOARD_KEYSTORE_ALIAS` — `reiko`
- `KEY_PASSWORD` — тот же пароль (для PKCS12)

## Проверенные компоненты офлайн-голоса (декабрь 2026)
- `sherpa-onnx`: `v2.0.4` (ORT `1.28.2`, фикс Snapdragon 8 Elite `SIGILL`).
- Основная модель `GigaAM-v4` RU+EN с пунктуацией: `sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28.tar.bz2` (`159.26 MiB`).
- VAD: `silero_vad.int8.onnx` (`212 860` B).
- Лимит сегмента: `MAX_PASS_SECONDS = 30` (защита от роста native heap).
- `Govorun` (`com.govorun.lite`): SHA-256 `190e293847873495c5b79d203650bae2b9f7c90ba1a27648fa203ab88cff6d42`, action `com.govorun.api.RECOGNITION_SERVICE`. На Android 16+ для запуска `PendingIntent` требуется `ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE`.

## Дополнительные секреты и кодирование ключа
- `GBOARD_DRIVE_URL` — прямая ссылка Google Диска на стоковый `gboard.apkm` (обязательна для GitHub Actions).
- macOS: `base64 -i reiko-release.jks | tr -d '\n'`
- Windows (PowerShell): `[Convert]::ToBase64String([IO.File]::ReadAllBytes("reiko-release.jks")) | Set-Clipboard`
