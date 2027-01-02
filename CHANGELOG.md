## 29.70_PREBETA (`270102-1815-29.70-PREBETA`) — Параллельная Пребета
- **Параллельная установка с `29.69_GPU`:** отдельный пакет `com.rpixlboard.keyboard.prebeta`, имя **`Рэйко Пребета 29.70`**, отдельные broadcast-экшены Fluid Cloud и новая оранжевая иконка **`BETA` + `β`** (не перепутается с синей `TINY`).
- **Новые модули (`ReikoPreBetaFeatures.java`):**
  - Фича-флаг замены стокового тулбара Gboard капсулой `0x9E` (по умолчанию ВЫКЛ с безопасным fallback на сток) + переключатель микрофона внутри капсулы.
  - Однократный расчёт авто-контраста `onStartInput` (без ежекадровых тормозов на 120 Гц).
  - Опциональный профиль **O-Haptics** для OPPO/OnePlus (ColorOS 17).
  - PCM-гард против ложной индикации записи / `0 WAV`.
  - Экран **«Диагностика хуков (Hook Health)»** в настройках (по идее `KeyFlux v1.2.2`, MIT).
- **CI:** добавлена проверка согласованности пакета `com.rpixlboard.keyboard.prebeta` и проверка выравнивания `16 KB` для `libtinyasr_jni.so`/`librupunct_jni.so` + наличия `libdictation_jni.so`.

## 29.69_GPU (270102-0945-29.69-GPU) — 2027-01-02
- **OverlaySlotCoordinator (new):** lock-free priority coordinator (`VOICE_DICTATION > VOICE_GESTURE > TRACKPAD > BS2D_GESTURE > ACTION_UNDO > AI_SELECTION`), strict mutual exclusion between `↩` and `И✨`, synchronous `slotGen` reservation before `commitText("", 1)`, feature flag rollback `pref_reiko_slot_coordinator_enabled`.
- **SENSITIVE_BLOCK default:** blocks `AI_SELECTION`, `ACTION_UNDO`, `BS2D_GESTURE`, and voice dictation in `PASSWORD` / `PIN` / `OTP` fields (`TRACKPAD` remains allowed).
- **Dark OLED Glass Micro-Dock:** compact `#CC120E1C` chips (`34 dp` height, `17 dp` radius, `1 dp #66B37EFF`, `gap_mic = 6 dp`) replacing wide `toolbarSelBar` and wide `↩ Вернуть (N)` bar. Selection opens `204 dp` Style Sheet (2×2 + `Всё`/`Копир.`/`Вставить`).
- **Zero-leak per-field Undo/Redo:** `ArrayDeque<UndoEntry>` (`MAX_DEPTH = 20`) keyed by `FieldKey(pkg, fieldId, inputType, sessionSeq)` + 24-char context fingerprint; `BreakIterator` grapheme counting (`👨‍👩‍👧‍👦 = 1`); `try/finally` `endBatchEdit()`; clears stale Undo on session change / send (`36647.mp4`); Redo chip `↪` clears on typing outside.
- **Trackpad fix (`GboardTrackpadRuntime`):** calls `onTrackpadGestureStart()`/`End()` to suspend/resume Undo safely, and restores skipped `selectionCheckRunnable(140 ms)` inside `scalingActive`.
- **Video fixes (`36647.mp4` / `36648.mp4`):** clean waveform-only cloud by default (`PREF_LIVE_PARTIAL_TEXT = false`), `Winners = Windows` rule in `ReikoTextCorrector`.

## 29.62_GPU (270101-1955-29.62-GPU) — 2027-01-01
- **Запись WAV для Говоруна 2:** `ReikoAudioDebugStore.saveSample(...)` подключён к `AudioRecord`-потоку Говоруна 2 в `ReikoVoiceRouter.java` (лимит 180 с / 16 кГц PCM16).
- **Умное копирование в буфер обмена (3 режима):** `failed_only` (по умолчанию — проверяет реальную вставку и не засоряет системный буфер при успехе), `always_on_hide`, `drafts_only`.
- **Расширенные автосписки:** `LIST_INTRO_COLON` понимает живые фразы вроде *«Борщ состоит из следующих ингредиентов:»* и *«В список покупок должно войти следующее:»*.
- **UX-полировка настроек:** настоящие тумблеры (`ToggleRow`) на RuPunct и Шумодав, статус готовности модели шумодава, прогресс загрузки GGUF внутри кнопки, приглушение неактивного экрана LLM, более понятные описания ускорителя GigaAM-v4.
- **Контур «← Вернуть (N)»:** более мягкий и заметный неоново-фиолетовый контур под стиль иконки микрофона.

## 29.61_GPU (`270101-1220-29.61-GPU`) — 01.01.2027
- **Постобработка Говоруна 2 (0 мс):** `ReikoTextCorrector.applyPostFilter()` подключён к финальным коммитам Говоруна 2 (и в Direct, и в буферизованном/гибридном `flushGovorunBufferIfReady`), управляемый отдельным тумблером.
- **Расширенные автосписки (`ReikoTextCorrector.formatOrdinalDictatedList` & `formatDictatedList`):** добавлено распознавание числовых порядковых маркеров (`1-е`, `1-я`, `1-й`, `2-е`, `3-е`, `1)`, `2)`, `3)`) наряду со словесными (`первое`, `во-первых` и т. д.), нормализация `;`/`,` в конце пунктов в `.`, расширен список вводных слов перед двоеточием (`особенности`, `перечисляю`, `причины`, `критерии`, `преимущества`, `недостатки`, `параметры`, `требования`, `этапы`, `моменты`).
- **Гранулярные тумблеры оформления (экран «Словарь и пост-фильтр»):**
  - «Постобработка для Говоруна 2 (0 мс)»
  - «Автосписки (1. / 2. / 3. и - )»
  - «Заглавные буквы после точек»
- Сохранены все P0/P1/P2-фиксы `29.60_GPU`.

## 29.60_GPU (`270101-1150-29.60-GPU`) — 01.01.2027
- **P0 Hold fix (`ReikoVoiceRouter.java`):** удержание микрофона с **Говоруном 2** / **Гибридом** теперь сохраняет `HOLD_SMART_MODE=true` и `TAP_TOGGLE_MODE=false` (остановка при отпускании и свайп вверх на замочек работают).
- **P0 Swipe-up LLM gate (`GboardTrackpadRuntime.java`):** жест и подсказка `↑ Отпустите: Исправить` больше не взводятся, если локальная LLM выключена или не скачана.
- **P0 Accordion fix (`GboardVoiceSelectorSettings.java`, `GboardPatchesSettingsActivity.java`):** выделен отдельный ключ `pref_reiko_accordion_open`, все 5 секций в «3 · Аккордеон» открываются штатно.
- **P1 Govorun multi-chunk stop race:** финальный сброс буфера только в `onStopped` (или по watchdog 2 с), проверка `sessionId`, честный лог `"buffered"` / `"direct_commit"`.
- **P1 GigaAM-v4 empty-final fallback:** при пустом финале (`len: 0`) на живой речи (`rms >= 300`) подставляется последний непустой текст превью (`lastPartialText`).
- **P1 Undo pill & customizer (`ReikoBackspace2dController.java`, `GboardPatchesSettingsActivity.java`):** плотная тёмная OLED-подложка без просвечивания подсказок, `elevation`, `UNDO_PILL_TTL_MS = 6500L`, живое превью отступа сверху при движении `SeekBar`.
- **P1 Cloud readability & settings UX:** убран наезд облачка на текст (`toolbarMode` / `fieldMode`), уплотнён OLED-центр `CloudGlowBgView`, убран ложный зелёный тумблер на нескачанной `Uni-Merge-Qwen3.5-0.8B` при выключенной LLM, добавлен `renderCurrentScreenSafely()` при выключении локальной GGUF, обновлены подписи и `RELEASE_NOTES.md`.

## 29.59 GPU (270101-0220-29.59-GPU)
- Trackpad 2D fix: restored proven 29.55 `MotionEvent.obtain(event) + offsetLocation` with `scaleY = scale * 0.72f` and zero vertical deadzone.
- AudioFocus fix for Govorun 2: `acquireAudioRoutingAndFocus` / `releaseAudioRoutingAndFocus` now run on Govorun 2 sessions (Auto / Duck / Pause).
- Govorun 2 cloud modes (3 options): Direct insert + clean waveform (no "Слушаю…"), Hybrid raw TinyASR-RU-IT live cloud preview → Govorun 2 punctuated final commit, and Buffered Govorun cloud.
- Configurable Hold/Lock (`↑`) engine: GigaAM-v4 / Govorun 2 / Hybrid TinyASR → Govorun 2.
- 2D Backspace Undo pill (`↩ Вернуть (N)`): 3 positions (toolbar pill / toolbar strip / floating top with 8–96dp offset) × 2 styles (soft `CloudGlowBgView` / bordered `GradientDrawable`) + live preview customizer dialog in Settings.
- Settings OLED UX: high-contrast green ON / grey OFF switches (`Material3SwitchTrackDrawable`/`ThumbDrawable`) preserving Dusty Rose theme, green `✓ Готова` / grey `Скачать` model badges on «Файлы моделей», and red destructive confirm buttons on model delete dialogs.
- Full version string sync to `29.59 GPU` (`270101-0220-29.59-GPU`) and accurate `STOP` engine logging.

## 29.58_GPU (270101-0208-29.58-GPU)
- **Восстановлена ось Y у пробела-трекпада (`GboardTrackpadRuntime.java`):** убран `deadzone 7 dp` и чрезмерное замедление `scaleY = scale * 0.55` (`0.275×`); теперь X сохраняет точность пресета (`0.50× / 0.65×`), а Y работает отзывчиво (`max(scale, 0.85×)`) без рывка активации и без мерцания.

## 29.57_GPU (270101-0155-29.57-GPU)
- **Кнопка «↩ Вернуть (N)» точно на тулбаре клавиатуры:** привязана к реальным экранным координатам `LIVE_MIC_VIEW` / `keyboard_header` (полоса подсказок `в | есть | все`), а не к полноэкранному `inputArea`.
- **2D Backspace порог перехвата `10 dp`:** отменяет нативный синий след свайпа Gboard раньше, до его старта при быстром движении влево.

## 29.56_GPU (270101-0145-29.56-GPU)
- **2D Backspace (универсальный `InputConnection.setSelection`):** работает одинаково в Gemini (`BasicTextField` / Jetpack Compose), Заметках и браузерах; мгновенный симметричный возврат пальца вниз без «вязкости» (`computeSelStart` с учётом переносов строк и слов), добавлена телеметрия `bs2d_noop`.
- **Кнопка «↩ Вернуть (N)» на тулбаре клавиатуры:** перенесена с верхнего края экрана прямо на верхнюю полосу клавиатуры (`android.R.id.inputArea` + экранные координаты) под большой палец.
- **Пробел-трекпад без рывков и мерцания:** убрана ступенька `15–19 px` при входе в масштабирование, пересборка `MotionEvent` через `PointerCoords` без искажения `historical`-точек 120 Гц, вертикальный `deadzone 7 dp` + мягкий `scaleY = 0.55×`, блокировка `ReikoAiFloatingOverlay` во время активного трекпада (`isTrackpadActive()`).
- **Говорун 2 (Тап → превью в облачке → чистый коммит на Стоп):** фразовые чанки `onFinalResult` накапливаются в буфере и плавно выводятся в облачке (`updatePartialText`), на «Стоп» дожидается финальный чанк (`onStopped`, таймаут `2 с`) и вставляется целиком; «Отмена» сбрасывает буфер без мусора.
- **Чистый OLED UI облачка + Fluid Cloud:** убран дубль `G✦ · ` рядом с таймером, добавлено правильное склонение «слово / слова / слов», при активном Fluid Cloud таймер и счётчик слов живут там, а центральное облачко в Hold/Замочке остаётся минимально чистым.

## 29.54 GPU (270101-0110-29.55-GPU)
- **Говорун 2 AIDL (фикс молчания):** порядок методов `IRecognitionService.aidl` выровнен 1-в-1 с `amidexe/govorun-lite v2.3.2` (`TX +0..+9`); восстановлены `getCapabilities`, `supportsContinuousRecognition`, `recognize`, `recognizeContinuous` и `cancel` (с передачей `oneShotSessionId`), добавлен 25-секундный watchdog-таймаут и очистка соединений/временных PCM-файлов.
- **Единый OLED-статус для Говоруна 2:** подключены `showListening`, живой `updateRms`, фаза `showDecoding` и автоскрытие с меткой «Говорун 2».
- **Vulkan GPU `Qwen3.5-0.8B` (фикс `safety_guard_reject`):** явная остановка в `reiko_llama_jni.cpp` по `<|im_end|>`, `<|endoftext|>`, `<end_of_turn>`, `<|im_start|>`, `<|eot_id|>` + строковый стоп-гард + таймаут 9 с; `maxTokens` считается от токенов; фикс `(?isu)` в `BAD_ASSISTANT_PREFIX`; полная JSON-телеметрия (`backend`, `gpu`, `ngl`, `load_ms`, `prefill_ms`, `gen_ms`, `tok_s`, `stop_reason`, `reject_reason`) в логах; добавлен `onTrimMemory`.
- **Локальный `GigaAM-v4` (MIT-улучшения из Говоруна):** `RuPunct` и постобработка перенесены с по-чанкового цикла на полный склеенный текст после `collapseStutters` (убирает ложные точки на границах VAD); добавлен `450 мс` pre-roll для чанков `2+`; `maxSpeechDuration` увеличен до `25 с`; порог `silenceGateBlocked` снижен до `250 мс`; расширены `DEFAULT_HOTWORDS` и словарь (`Говорун`, `сборка`, `Grok`, `Qwen`, `Gemma`, `промпта`, автомиграция схемы `2954`).
- **CI:** запинен `SPIRV-Headers` (с fallback) и добавлена проверка `llvm-readelf -l` на 16 KB (`0x4000`) выравнивание всех `.so`.

## 29.53 GPU (261231-2207-29.53-GPU)
- **Говорун (внешний сервис) возвращён 4-м режимом диктовки**: в «Настройки → Голос → Движки диктовки → Режим диктовки» добавлен пункт **«Говорун · внешний сервис»** рядом с `TinyASR-RU-IT`, `Гибридный` и `GigaAM-v4` для прямого сравнения и переключения в один тап.
- **Сквозная поддержка `ENGINE_GOVORUN`**: разблокировано сохранение и чтение `ENGINE_GOVORUN` в `GboardVoiceSelectorSettings` (device-protected mirror + prefs), обновлены статусы на главном экране голоса, в «Конвейере» и в «Отпечатке голоса».
- **Предупреждение для DPDFNet**: уточнено описание модели шумодава `DPDFNet` (рекомендована только для очень шумных мест, в тишине может снижать громкость голоса).
- Все возможности `29.52 GPU` (Adreno Vulkan GPU для локальной LLM + `Uni-Merge-Qwen3.5-0.8B` + автооткат на CPU) полностью сохранены.

# Changelog — ReiPixelBoard

## 29.52 (2026-12-31, `261231-1250-29.52-GPU`)
- **GPU Adreno (Vulkan) для локальной LLM (`llama.cpp`):**
  - Встроен тонкий нативный C++17 JNI-мост `libreiko_llama_jni.so` + `libllama.so` + `libggml-vulkan.so` (Android NDK r27c, API 28+, `arm64-v8a`, выравнивание 16 KB `max-page-size=16384`), без тяжёлых зависимостей Jackson/SLF4J.
  - В `JNI_OnLoad()` отключены проблемные пути `GGML_VK_DISABLE_COOPMAT=1` / `GGML_VK_DISABLE_COOPMAT2=1` для стабильности драйверов Adreno.
  - Реализована двойная страховка от сбоев GPU: автоматический откат на CPU (`n_gpu_layers=0`) при ошибке загрузки модели/контекста в C++ и персистентный `GPU crash-guard` на стороне Java (если драйвер Vulkan упадёт, следующий запуск пойдёт на CPU без цикла вылетов).
- **Модель по умолчанию — `Uni-Merge-Qwen3.5-0.8B` (`Q4_K_M`, ~582 МБ, Apache-2.0):**
  - Настроена прямая загрузка с HuggingFace (`inclusionAI/Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1`, с резервным URL) и атомарным сохранением `.part` → `.gguf` + кнопкой отмены загрузки в меню.
  - Для Qwen3.5 добавлен явный `empty-think prefill` (`<think>\n\n</think>\n\n`) и усиленная очистка `<think>` / `Thinking Process:` (при незакрытом `<think>` безопасный откат к правилам 0 мс).
- **Нулевая нагрузка по умолчанию:**
  - Локальная LLM остаётся **выключенной по умолчанию** — 120 FPS клавиатуры и диктовка (`TinyASR-RU-IT`, `GigaAM-v4`, `GTCRN`/`DPDFNet`) работают без малейшего оверхеда, пока пользователь сам не включит LLM или кнопку И✨.
- **UI настроек (`Локальная LLM и И✨`):**
  - Добавлен переключатель **«Ускоритель LLM»** (`GPU Adreno (Vulkan, по умолчанию)` ↔ `CPU (запасной режим)`) с безопасной выгрузкой `unloadAsync("backend_switch")`.
  - Сохранены все улучшения `29.51`: `RuPunct ONNX` выключен по умолчанию, чистые подписи `TinyASR-RU-IT`, нейро-шумодав `GTCRN`/`DPDFNet`, выбор ускорителя `GigaAM-v4` (`CPU` / `XNNPACK`).

## 29.51 (2026-12-31, `261231-1215-29.51-TINY`)
- Отключён `RuPunct ONNX` по умолчанию с однократной миграцией `pref_reiko_rupunct_off_2951`.
- Вычищены подписи `TinyASR-RU-IT` в настройках, добавлен опциональный нейро-шумодав (`GTCRN` / `DPDFNet`) и выбор ускорителя `GigaAM-v4` (`CPU` / `XNNPACK`).
