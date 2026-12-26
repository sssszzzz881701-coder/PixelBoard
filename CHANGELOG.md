## 261223-0925-30 (2026-12-26)
- Added `ReikoSpeechDenoiser.java` (`GTCRN` 523 KB + `VoxLock` target-speaker isolation via verified `sherpa-onnx 2.0.4` reflection).
- Added `ReikoLocalLlmEngine.java` (one-tap `Qwen3-1.7B` / `Gemma 3 1B` GGUF download, 2.5-min idle RAM auto-unload, local OpenAI endpoint + llama.cpp reflection + 0-ms fallback).
- Added 0-ms muted italic filler-word highlighting in `ReikoVoicePillOverlay.java`.
- Added opt-in smooth `typewriter` insertion with instant touch-down atomic flush in `ReikoVoiceRouter.java` & `GboardTrackpadRuntime.java`.
- Upgraded `ReikoSpeakerVerifier.java` with metro/echo presets and automatic 16 kHz WAV export for `VoxLock`.

## 261223-0925-29 (2026-12-26)
- P0 GigaAM-v4: асинхронный FIFO-пайплайн (`GigaAmChunkDecoder`) + Silero VAD (`com.k2fsa.sherpa.onnx.Vad`, ~629 КБ по запросу/автодокачке).
- P0 GigaAM-v4: `modified_beam_search` (4 пути) + `bpe.vocab` + `hotwords.txt` (с откатом на `greedy_search`).
- P0 GigaAM-v4: мгновенный пост-фильтр (0 мс), личный словарь замен и фильтр одиночных фантомов (`Oh.`, `Okay.`, `Mm-hmm.`).
- P0 GigaAM-v4: фикс повторных инициализаций `model_loaded` (`PREWARMING`, нормализация `appCtx`, `release()` при смене конфига).
- Настройки микрофона: раздельные выбор `VOICE_RECOGNITION` / `MIC` и тумблер `NoiseSuppressor`.

## 261223-0925-28 (2026-12-26)
- **Кнопка `И✦` (`46dp`), связка с микрофоном и `↺` (`42dp`) (`ReikoAiFloatingOverlay.java`):** увеличен размер `И✦` и `↺`, добавлена контрастная тёмно-фиолетовая подложка под `↺` и светящийся шлейф от `И✦` вниз к микрофону.
- **Меню `И✦` поверх системной плашки (`ReikoAiFloatingOverlay.java`, `ReikoTextCorrector.java`):** переведено на `TYPE_APPLICATION_ABOVE_SUB_PANEL` + `setFocusable(true)` (приоритет над плашкой Заметок и чистое закрытие по тапу мимо), убрана жёсткая рамка, добавлено полупрозрачное облако и 4 отдельные стеклянные плашки-пункты с чёткими подписями.
- **Яркий микрофон и неоновые кольца (`ReikoMicBadgeFactory.java`, `GboardTrackpadRuntime.java`, `ReikoAiFloatingOverlay.java`):** в покое микрофон окрашен в яркий фиолетово-розовый градиент (`#C084FC → #EC4899`); при записи добавлен неперехватывающий оверлей широких пульсирующих колец поверх серого круга кнопки.
- **Свайп вверх на `И✦` (`ReikoVoiceRouter.java`, `ReikoAiFloatingOverlay.java`):** отображение активного стиля на цели свайпа, живой статус «✨ Обрабатываю…» с пульсацией `И✦`, гарантированное сохранение `И✦` и показ `↺` после вставки (убрано скрытие при неизменённом тексте) + запоминание выбранного стиля.

## 261223-0925-24 (2026-12-25)

## 261223-0925-27 (2026-12-26)
- **Бесшовное облачко диктовки (`ReikoVoicePillOverlay.java`):** полностью убраны `Dialog` и `Window.setBackgroundBlurRadius()` («мутное стёклышко» с контурами на светлых фонах); возвращено бесшовное `CloudGlowBgView` с более плотным ядром за буквами, волной и `×`, уходящим в 0% прозрачности по краям.
- **Компактная кнопка `И✦` (`ReikoAiFloatingOverlay.java`):** опущена прямо над кнопкой микрофона (~28dp), уменьшена до `40dp`, окрашена в градиент Gemini (`#4285F4` → `#9B72CB` → `#D96570`), эмодзи `✨` заменён на одну 4-лучевую искру `✦`.
- **Полоса свайпа влево (`ReikoAiFloatingOverlay.java`):** непрозрачная на всю ширину в точный цвет фона тулбара (скрывает иконки под собой), красный кружок `×` перенесён в самый левый край с `clipChildren=false` и отступом (без обрезки при увеличении), срабатывание на середине пути.
- **Иконка микрофона (`ReikoMicBadgeFactory.java`, `GboardTrackpadRuntime.java`):** убран системный серый фильтр (иммунитет к `setColorFilter`), в покое чистая белая иконка, во время записи — ярко-фиолетовый градиент с плавной пульсацией.
- **Буфер обмена — Вариант А (`GboardPatchesSettingsPatch.kt`):** отключён `gboardClipboardSyncPatch` (принудительный `handler.v(true)` + `FileObserver`), скриншотами управляет родной Gboard, а 6 чистых расширений буфера сохранены.

## 261223-0925-26 (2026-12-26)
- **Фикс полноэкранного размытия клавиатуры (`ReikoVoicePillOverlay.java`):**
  - Убран `FLAG_BLUR_BEHIND` / `setBlurBehindRadius()` (который размывал весь экран и клавиатуру за облачком в `33923.mp4`).
  - Облачко перенесено в лёгкий сквозной `Dialog` (`TYPE_APPLICATION_PANEL`, `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) с официальным Android 12+ `Window.setBackgroundBlurRadius()` и овальной прозрачной маской — аппаратная расфокусировка работает **строго внутри капсулы прямо за буквами**, а клавиатура и весь экран остаются на 100% чёткими.

## 261223-0925-25 (2026-12-25)
- **Фикс положения крестика `×` в облачке (`ReikoVoicePillOverlay.java`, `ReikoAiFloatingOverlay.java`):**
  - Включён `setIsLayoutInScreenEnabled(true)` (API 29+) на `PopupWindow` крестика `×` и плавающих `И✨`/`↺`/меню — устранён сдвиг вниз на высоту статус-бара (~44dp).
- **Плавное появление слов из дымки справа (`AlphaFadeViewport`):**
  - Добавлен мягкий альфа-градиент (`DST_IN`, ~24dp) на правый край строки текста + правый отступ `14dp`, чтобы слова больше не «вылезали из резкой стены», а мягко появлялись из дымки.
- **Меньше фиолетового + реальная аппаратная расфокусировка за буквами (`CloudGlowBgView` + `PopupWindow`):**
  - Облачко диктовки перенесено в сквозной `PopupWindow` (`setTouchable(false)`) с настоящим Android 12+ GPU-размытием фона (`FLAG_BLUR_BEHIND` + `setBlurBehindRadius`) прямо за буквами; фиолетовый оттенок и плотность заливки смягчены (`effViolet * 0.58`, `alpha * 0.78`).
- **Типографика облачка (`ReikoVoicePillOverlay.java`):**
  - Базовый шрифт бегущего текста переведён на тонкий `sans-serif-light` (вес `300`), а жирным (`Bold`) теперь выделяются **последние 2 распознанных слова**.

- **Облачко диктовки — кликабельный дымчатый × без жёсткой рамки:**
  - Убрана жёсткая белая обводка у `×` — теперь крестик живёт в мягком дымчатом белом кружке (`RadialGradient`), уменьшен до ~26dp и сдвинут правее к «Готово», а осциллограмма (того же размера) сдвинута левее под стрелку «Назад».
  - `×` строго скрыт на экране «Слушаю…» (убран ранний триггер из `notifySpeechStarted()`) и появляется только с первыми распознанными словами.
  - Починена кликабельность `×`: само облачко остаётся на 100% сквозным для Заметок под ним, а интерактивный `CancelHoldButtonView` (удержание 240 мс) вынесен в отдельный `PopupWindow` (`TYPE_APPLICATION_PANEL`) с чистым `dismiss()` при завершении.
- **Плавающая круглая дымчато-фиолетовая кнопка `И✨` выше панели Заметок:**
  - `И✨` (и при свайпе вверх, и при выделении текста), `↺` и меню из 4 режимов перенесены в `PopupWindow` выше панели форматирования Заметок (~62–68dp над микрофоном, без обрезания окном клавиатуры).
  - Форма `И✨` стала строго круглой (`48dp × 48dp` / `52dp × 52dp` на свайпе вверх) с мягким дымчато-фиолетовым градиентом без жёсткой белой рамки.
- **Мягкий дымчатый свайп-влево для отмены:**
  - Заменена жёсткая бордовая плашка с рамкой на дымчато-фиолетовый `RadialGradient` в тон верхнему облачку, обволакивающий микрофон справа без зазора; кружок `×` слева остаётся ярко-красным с лёгким свечением.
  - Порог свайпа влево снижен с `-95dp` до `-78dp` + `HAPTIC_CANCEL` при фиксации.
- **Надёжное определение выделения текста в сторонних приложениях:**
  - Добавлен лёгкий watcher выделения (`260 мс` при активной клавиатуре, останавливается при скрытии) + опциональный хук `onUpdateSelection(IIIIII)V` в `GboardGovorunVoicePatch.kt` для мгновенного появления `И✨` при выделении текста в Заметках и других приложениях.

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

