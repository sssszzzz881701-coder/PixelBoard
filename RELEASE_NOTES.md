## 1.4.2-voice-step4-eva14-0925-29.21 (2026-12-28)
- **Всё настроено из коробки (без ручных ползунков):**
  - **Более длинный контекст для GigaAM-v4:** пауза нарезки `Silero VAD` поднята до **`0,80 с`** (с одноразовой автомиграцией со старых `0,45 с`), а максимальное окно чанка — с `8 с` до **`12 с`**, чтобы модель не рубила фразы на стыках и лучше понимала соседние слова.
  - **Одиночный значок `🎙`:** в режиме краткой пометки микрофон ставится только один раз в начале пустого поля или новой строки, а не перед каждым предложением.
  - **Мгновенная отсечка тихого хвоста на стопе:** перед `vad_tail_rescue` добавлена быстрая проверка RMS (`>= 120`), которая убирает редкие 2-секундные паузы на тишине.
  - **Расширен встроенный словарь автозамен:** добавлены `говорум = Говорун` и `вэл = Well`.

## 1.4.2-voice-step4-eva14-0925-29.20 (2026-12-28)
- **Исправлен обрыв конца фразы при остановке диктовки (`vad_tail_rescue`)**: если `sileroVad.flushAndDrain()` не отдал финальные сегменты на стопе, остаток PCM после последнего VAD-куска (от 0,2 с) теперь принудительно додекодируется — последние слова перестают теряться.
- **Надёжно скрыт родной пункт «Голосовой ввод» в меню Gboard**: фильтр в `GboardPatchesSettingsPatch.kt` теперь проверяет не только угаданный ключ, но и `voice_typing` / `voice_input` / `dictation`, имя `fragment` и локализованный заголовок («Голосовой ввод» / «Voice typing»).

## 1.4.2-voice-step4-eva14-0925-29.19 (2026-12-28)
- **Убран лишний «Расширенный голосовой ввод» (Pixel Rambler)** из расширенных настроек и скрыт родной пункт «Голосовой ввод» в главном меню Gboard — единственным голосовым движком остаётся GigaAM-v4.
- **Убрана буква «И» внутри облачка диктовки** — в облачке остались только волна, живой текст и крестик `×`.
- **Убран всплывающий «летающий остров» (`✓ Лёгкая · откат ↺`) и плавающая кнопка `↺`** после остановки диктовки, а закрытие облачка ускорено (90 мс) — после стопа текст просто тихо вставляется, без лишних плашек поверх экрана.

## 1.4.2-voice-step4-eva14-0925-29.18 (2026-12-28)
- **Оверлей `И✦` на тулбаре (Вариант А):** при выделении текста поверх слотов 2–6 тулбара появляется капсула в точном цвете темы с бейджем `И✦`, пиктограммами (`✎` Лёгкая правка, `✦` Связно, `↘` Короче, `↺` Откат, `×` Скрыть); крайняя левая кнопка (4 квадрата) остаётся полностью свободной, кнопка отправки в мессенджерах не перекрывается.
- **Перетаскиваемая кнопка «как птичка» (Вариант Б):** переключатель в настройках «Улучшение текста (ИИ)» — перетаскивание пальцем с сохранением координат, долгое нажатие или галочка в настройках для жёсткой фиксации позиции, кнопка сброса позиции.
- **Свайп вверх с микрофона:** `И✦` над микрофоном появляется строго при диктовке по свайпу вверх и больше не мешает при выделении текста.
- **Подключаемый/отключаемый локальный LLM-движок (`llama-android 6.0.0`):** добавлены транзитивные JAR-зависимости (`net.ladenthin:llama:6.0.0` + `slf4j-api`) в `build-apk.yml` и `build.gradle.kts`, живой статус LLM выведен в диалог «Улучшение текста (ИИ)».

## 1.4.2-voice-step4-eva14-0720-29.17 (2026-12-28)
- **Диктовка и точки**: убран «храповик» точек в `SlidingWindowTextStitcher`, расширена очистка промежуточных точек в живом облачке и добавлена настройка пунктуации («Обычная» / «Без точек — только запятые и ?»).
- **Плавность верхней строки облачка**: перенос считается по реальному `TextView.getLayout().getLineEnd(0)`, верхняя строка растворяется до нуля без рывка.
- **Оверлей `И✦`, меню и пульсация**: убрано залипание `И✦` поверх кнопки отправки в Gemini; в облачко добавлена градиентная буква **`И`** в ИИ-режиме; меню `И✦` переведено на компактную карточку строго над клавиатурой с описанием каждого режима (включая новый режим **«Короче»**); откат `↺` вынесен в компактную пилюлю (7 с); починена фиолетовая пульсация микрофона и привязана строго к обычному режиму (одно нажатие — диктовка, второе — стоп).
- **Настройки по образцу «Говоруна»**: трекпад гарантированно вынесен в «Общие / Управление»; добавлена справка **`ⓘ`** по цепочке «Голос и ИИ»; заглушка «Постобработка» заменена на честный экран **«Улучшение текста (ИИ)»**; два словаря объединены в единый **«Словарь диктовки»**; добавлен блок **«После диктовки»** (буфер при ошибке, таймер выгрузки GigaAM/LLM из RAM 2–60 мин / Никогда, хранение и копирование последней записи, пометка голосового текста `🎙`); добавлены настройки записи («Пауза после речи» 0.45–1.90 с с фиксом ограничения, «Не гасить экран», «Вибрация»); в настройке облачка живое превью закреплено сверху + кнопка «Сбросить» и круглая палитра акцентов.

## 1.4.2-voice-step4-eva14-0600-29.16 (2026-12-28)

Стыки окон диктовки, пунктуация, телесуфлёр и голосовое облако. Проверки голосовых библиотек в CI.

## 1.4.2-voice-step4-eva14-0925-29.15 (2026-12-28)
- **Fix double repeats & partial rollbacks (`ReikoVoiceRouter.SlidingWindowTextStitcher`):**
  - Added missing `liveTail.clear()` in `hold_interior` (eliminates exact tail doubling).
  - Replaced blind `fallback_append` with fuzzy bag-of-words tail replacement (`fuzzy_tail_replace`) + digit normalization (`2↔два`, `ё↔е`) + `segmentEpoch` guard against stale pre-cut partials.
- **Faster Stop finalization (`ReikoVoiceRouter`):**
  - Added `STOP_REQUESTED` atomic flag so queued/in-flight `PARTIAL_DEC` aborts immediately on Stop instead of blocking final chunk decode on `DECODE_LOCK`.
- **2-Line Smooth Conveyor Cloud & Denser Backdrop (`ReikoVoicePillOverlay`):**
  - Set 2-line smooth conveyor as default (`isCloudTwoLineMode` default `true`, toggleable back to 1-line classic).
  - Added adaptive word pacing queue (`260→185→115→65 ms/word`), smooth per-word 180 ms fade-in, 2-line anchor retention, and smooth 240 ms top-line scroll/fade eviction (min 830 ms hold).
  - Added soft near-black OLED core (`#0B0B10`) directly behind letters for crisp readability on white backgrounds.
- **Informative Fluid Cloud (`ReikoFluidCloudController`):**
  - Expanded card displays elapsed time, live word count, and active model (`GigaAM-v4 · VAD` / `И✨`).
  - Settings option for collapsed pill: Timer vs Words & Model (`setShortCriticalText`).
- **Hold-to-Talk Smart Dictation (`И✨`):**
  - Holding the mic button (450 ms) while idle starts hold-to-talk smart dictation (waveform-only cloud, Fluid Cloud `И✨` icon + 60s countdown).
  - Releasing finger immediately stops & runs AI improvement (`И✨`); auto-stops at 60s with 5s red Fluid Cloud + cloud flicker + 3 light warning vibrations (3s/2s/1s) with 35 ms PCM micro-mute (+ settings toggle).

## 261223-0925-29.14 (2026-12-28)
- Fix compile errors from 29.13: `CloudGlowBgView` visibility changed to `public static final class`, `cachedShaderW/H` changed from `int` to `float`.
- Added auto-copy of missed/hidden dictation text to system `ClipboardManager` (1-tap toolbar chip) in `ReikoVoiceRouter.commitFinalTextToIc` (`!committed`, `ic == null`, `backupOnHide`).
- Added settings toggle **«Автокопирование в буфер при срыве»** (default: enabled) in `GboardVoiceSelectorSettings` & `GboardPatchesSettingsActivity`.
- Includes all changes planned in 29.13 (`SlidingWindowTextStitcher`, 1-line/2-line toggle, pinned settings tabs, `max_speech_s = 8.0`, `VAD_MIN_SILENCE_DEFAULT = 0.70f`, `View.setRequestedFrameRate(float)`).

## 1.4.2-voice-step4-eva14-0925-29.13 (261223-0925-29.13)

### Главное в 29.13
- **Устранено 12-секундное зависание живого текста** (`34426.mp4` / `u_70`):
  - Удалён фильтр `combined.length() >= lastRenderedCloudLen[0] - 6` в `ReikoVoiceRouter.java`.
  - Вместо сравнения от индекса `0` внедрён `SlidingWindowTextStitcher` (суффиксно-префиксное выравнивание по полному видимому тексту, `maxSkip=2`, явные ранги пунктуации `?`/`!` > `.` > `:` > `;` > `,`, без откатов и дублей).
  - Добавлен `frozenBridgeTail` и атомарный сброс сегмента на `silero_vad` / `rms_pause` cut.
  - Добавлен `silence-gate` (`350 ms`) для `PARTIAL_DEC` и снижены пороги `ReikoSileroVad` (`max_speech_s: 14.0 → 8.0`, `min_silence_s: 1.15 → 0.70`) для вдвое более коротких финальных пауз.
  - Убрано постоянное кэширование второго `OfflineRecognizer` (`cachedGreedyFallbackRecognizer`) — защита `native_heap` от удвоения до `~1.48 GB`.
- **Плавный 120 Hz оверлей + переключатель `1 строка / 2 строки`:**
  - По умолчанию возвращён 1-строчный GPU-телепромптер из `27`/`28` (`translationX` с `exp(-5.0 * dtSec)`).
  - Добавлен переключатель **«Строка облачка: 1 строка (бегущая) / 2 строки»** в настройках (2-строчный режим без жёсткой обрезки `48` символов).
  - Исправлен `applyHighRefreshRateHint` (`View.setRequestedFrameRate(float)` для Android 15–17), убран width-jitter (`ForegroundColorSpan` вместо `StyleSpan(BOLD)`), кэшируются `RadialGradient` в `CloudGlowBgView`.
- **Закреплённые вкладки настроек (Вариант A — сверху под тулбаром):**
  - `buildHorizontalTabRibbon()` вынесен из `ScrollView` в фиксированный `tabRibbonHost` с плавным `1dp` divider при прокрутке, цветами `palette.*`, `minHeight = 48dp`, сбросом скролла при смене вкладки и без дублирования `bottomInset`.

## 1.4.2-voice-step4-eva14-0925-29.12 (261223-0925-29.12)
- `ReikoVoiceRouter.java`: окно живого превью уменьшено с `12,0 с` (`384 000` Б) до **`3,5 с` (`112 000` Б)**, шаг — **`480 мс`** (перестаёт душить `DECODE_LOCK`).
- `ReikoVoicePillOverlay.java`: убрана посимвольная перерисовка `setText()` в `Choreographer` — облачко обновляется **целиком один раз на приход гипотезы** в скользящем 2-строчном окне с жирным последним словом.
- `ReikoGigaAmEngine.java`: добавлено логирование **`PARTIAL_DEC`** (`cpu_decode_ms`, `lock_wait_ms`, `audio_s`, `len`, `decode_method`).
- Сохранены все правки `29.10`–`29.11` (`tanh`-лимитер, дизейбл `NoiseSuppressor` при `VOICE_RECOGNITION`, пунктуационно-устойчивый `stabilizePartialWords()`).

## 1.4.2-voice-step4-eva14-0925-29.11 (261223-0925-29.11)
- **Честный фикс бегущей строки (воспроизведено в VM-симуляции):**
  - `ReikoVoiceRouter.java`: `stabilizePartialWords()` больше не зависает на запятых/точках (сравнивает слова без крайних знаков препинания), сразу показывает первую гипотезу (убрана секундная пустота на старте) и держит +1 живое хвостовое слово без мёртвых пауз.
  - `ReikoVoicePillOverlay.java`: убрано обнуление экрана (`setAlpha(0f)` + `setText("")`) при переполнении 2 строк — заменено на непрерывное скользящее 2-строчное окно по границам слов без пропаданий и миганий. `appendNewWordsOnly()` теперь корректно обновляет превью при смене пунктуации вместо вечной заморозки.
- Сохранены все правки `29.10`: плавный `tanh`-лимитер микрофона и честный дизейбл `Аппаратный NoiseSuppressor` при `VOICE_RECOGNITION`.

## 1.4.2-voice-step4-eva14-0925-29.10 (261223-0925-29.10)
- `ReikoVoiceRouter.java`: заменён линейный хвост лимитера на плавный `tanh`-ограничитель (потолок ~`30 000`, ≈ −0,77 dBFS), чтобы громкие короткие слова («MagSafe») не обрезались на `32 767`.
- `GboardPatchesSettingsActivity.java`: тумблер «Аппаратный NoiseSuppressor» честно отключается в UI при `VOICE_RECOGNITION` (с подписью «Только для режима MIC»), убран рассинхрон с `ns_enabled: false`.

# ReiPixelBoard (261223-0925-29.9) — Рэйко

- **Единая версия 29.9** во всех компонентах, логах и настройках (исправлен рассинхрон `29.6` / `29.8`).
- **Двухстрочное превью в капсуле диктовки**: верхняя и нижняя строки выровнены по верхнему и нижнему краям осциллограммы, перенос на 2 строки реально работает (`AlphaFadeViewport`).
- **Без точек внутри слов**: реальный `LocalAgreement-2`, вывод только целых подтверждённых слов, фильтр преждевременной пунктуации и задержка сброса `900 ms`.
- **Мелкие правки UI**: сохранение скролла ленты вкладок (`Логи`), удаление тумблера `Авто-снимки окна клавиатуры (JPEG)`, диалог выбора конкретной скачанной LLM при удалении.
