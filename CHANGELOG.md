## 261223-0925-22 (2026-12-25)
- **Синхронизация номера сборки `261223-0925-22`:** обновлены `BUILD_CODE` в `.github/workflows/build-apk.yml`, `gradle.properties`, `ReikoVoiceLogger.java`, `GboardPatchesSettingsActivity.java` и `GboardPatchesSettingsPatch.kt` (чтобы APK подписывался как `(261223-0925-22) Reiko.apk`).
- **Чистка мёртвого кода буфера обмена:** из `GboardExpressiveLookRuntime.java` удалены неиспользуемые `PREF_CLIPBOARD_AUTO_CLOSE`, `isClipboardAutoCloseEnabled()`, `setClipboardAutoCloseEnabled()` и `applyClipboardPolish()`.
- Все фиксы буфера обмена из `0925-21` и калибровки облачка из `0925-20` сохранены без изменений.

## 261223-0925-21 (2026-12-25)
- **Фикс зависаний и некликабельных кнопок буфера обмена:**
  - `GboardExpressiveLookRuntime`: в `isEmojiOrMediaHeader()` и `onPreDraw()` добавлен пропуск заголовка/панели буфера обмена (`isClipboardHeader`), чтобы цикл 120 Гц не ломал раскладку, прозрачность и не отменял кадры.
  - `GboardTrackpadRuntime`: запрещён перехват правого верхнего угла (`isInTopRightMicZone`), когда открыт буфер обмена (`isClipboardPanelVisible`), а при найденной кнопке микрофона проверяются только её реальные границы.
  - `GboardTrackpadRuntime`: все ранние выходы `dispatchTouchEvent()` теперь проходят через `dispatchWithTelemetry()` — замер задержки касаний работает и в буфере обмена.
  - `ReikoUiTelemetry`: проверка содержимого буфера (`ClipboardManager.hasPrimaryClip()` / `getPrimaryClipDescription()`) вынесена в фоновый поток `ReikoClipTelemetry`, чтобы не блокировать главный поток во время тапа.

## 261223-0925-20 (2026-12-25)
- **Final calibrated organic cloud defaults (`33744.jpg` / `33745.jpg`):** opacity `51%`, violet `63%`, lens blur `8 px`, organic cloudiness `100%`, wave scale `144%`, font size `18 sp`.
- Includes 7-lobe organic cloud (3-lobe compact orb), 3-stage tactile haptics (`HAPTIC_START` / `HAPTIC_STOP` / `HAPTIC_DONE` double-tap), 3 menu layouts (`Табы / Хаб 2×2 / Аккордеон`), and all `0925-16` stability fixes.

