# PixelBoard v1.4.2-voice-step4-eva6 (Overlay Test Build)

## Главное исправление после разбора 24478.mp4
1. **Прямой вызов `GboardTrackpadRuntime.attachToService(ime)` из `GboardGovorunVoicePatch.kt`:** раньше хук `onStartInputView` вызывал только старый `GboardGovorunRuntime.onStartInputView` из базового репо (который вообще не знал про `GboardTrackpadRuntime`), поэтому перехватчик микрофона на окне так и не цеплялся. Теперь `attachToService` вызывается напрямую из `onStartInputView` (+ ретрай на MainLooper, если окно ещё не создано).
2. **Точный поиск иконки микрофона (`icon` / верхний Z-слой):** `findFirstImageView` теперь ищет именно `ImageView` с именем `icon` или верхний видимый `ImageView` внутри `SoftKeyView`, а не фоновый слой.
3. **Версия `1.4.2-voice-step4-eva6`:** обновлена в `gradle.properties`, `build-apk.yml` и футере настроек.
