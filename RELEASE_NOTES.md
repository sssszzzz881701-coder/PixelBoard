# PixelBoard v1.4.2-voice-step4-eva5 (Overlay Test Build)

## Главное исправление после разбора 24465.mp4
1. **Подключены `gboardGovorunVoicePatch` и `gboardGovorunManifestPatch` в `GboardPatchesSettingsPatch.kt`:** раньше оба внутренних патча не входили в `dependsOn(...)` главного патча настроек, из-за чего `patcher.jar` их вообще не применял — `GboardTrackpadRuntime.attachToService(ime)` ни разу не вызывался, и перехват кнопки микрофона не подключался к окну клавиатуры.
2. **Видимая версия сборки (`gradle.properties`):** версия поднята до `1.4.2-voice-step4-eva5`, так что внизу «Расширенных настроек» теперь точно будет написано `PixelBoard 1.4.2-voice-step4-eva5`.
3. **Защита выбора движка:** добавлен `try/catch` вокруг `syncAccessPoint` и тост подтверждения при выборе движка микрофона.
