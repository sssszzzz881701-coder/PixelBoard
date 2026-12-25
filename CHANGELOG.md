## 261223-0925-23 (2026-12-25)
- **Крестик отмены `×` в облачке диктовки (`ReikoVoicePillOverlay.java`):** скрыт на фазе «Слушаю…», появляется справа зеркально волне только после начала речи; срабатывает по осознанному удержанию ~240 мс с кольцевой анимацией и виброоткликом (`HAPTIC_CANCEL`), случайные касания игнорируются.
- **Жесты от кнопки микрофона во время диктовки (`GboardTrackpadRuntime.java` + `ReikoAiFloatingOverlay.java`):** свайп влево по тулбару к красному `×` отменяет запись без вставки текста; свайп вверх на плавающую `И✨` над микрофоном завершает диктовку и сразу прогоняет текст через быстрый локальный корректор (`ReikoTextCorrector.java`, 0 мс) с откатом в 1 тап `↺`. Быстрый тап по микрофону работает как обычная остановка.
- **Плавающая кнопка `И✨` при выделении текста:** появляется прямо НАД микрофоном (не в тулбаре), открывает компактное меню из 4 режимов (*Исправить ошибки*, *Текущий стиль диктовки*, *Связно*, *Лёгкая правка*) и поддерживает 1-tap откат `↺`.
- **Буфер обмена (`GboardPatchesSettingsPatch.kt`):** убран принудительный `defaultValue="true"` с 3-го тумблера скриншотов (`enable_screenshot_in_clipboard`).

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

