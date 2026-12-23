# Рэйко (261223-0612) — Overlay Test Build (eva7)

## Что исправлено после разбора видео 24502.mp4 и 24510.mp4
1. **Железобетонный перехват кнопки микрофона для Говоруна 2**:
   - `GboardGovorunVoicePatch.kt` хукает все подклассы `InputMethodService` с `onStartInputView`.
   - `GboardExpressiveLookRuntime.applyReikoMicBadge` регистрирует живую кнопку в `GboardTrackpadRuntime.registerLiveMicView`, разворачивает `InputMethodService` из контекста и вешает прямой `OnTouchListener`.
   - `isTouchInsideView` переведён на экранные координаты (`getLocationOnScreen` + `getRawX/getRawY`).
2. **Единый короткий код `261223-0612` везде**:
   - ZIP: `ReiPixelBoard (261223-0612).zip`
   - APK: `Reiko (261223-0612).apk`
   - Имя программы: `Рэйко (261223-0612)`
   - Заголовок настроек: `Настройки Рэйко (261223-0612)`
