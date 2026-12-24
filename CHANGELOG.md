## 261223-0925-17 (2026-12-25)
- **Borderless frosted glass capsule:** removed `rimPaint` hard stroke outline from `CloudGlowBgView` (`ReikoVoicePillOverlay.java`) and preview style buttons — pure smooth rounded capsule/glass without visible contours.
- **3 switchable settings layouts live inside menu:** split flat 13-row `audioHeadsetRows` into 5 clean thematic groups (`Голос и движок`, `Звук и гарнитура`, `Отпечаток голоса`, `Облачко и стиль`, `Черновики и отладка`) + separate `Трекпад и Говорун`. Added live switcher `Табы / Хаб 2×2 / Аккордеон` (`PREF_SETTINGS_LAYOUT`).
- All `0925-16` fixes preserved (`OnAudioFocusChangeListener`, `saved_after_kb_hidden` DE-context drafts, `sessionId` guard, `synchronized (LOCK)` for SV, `Handler` cleanup).

## 261223-0925-16 (2026-12-25)
- **AudioFocus fix:** added `OnAudioFocusChangeListener` to `AudioFocusRequest.Builder` in `ReikoVoiceRouter.java` (eliminates 100% `focus_err=IllegalStateException: Can't use delayed focus or pause on duck without a listener`).
- **Draft safety on collapse:** `ReikoVoiceRouter` now backs up final text into `ReikoVoiceDraftStore` when `AUTO_STOP: keyboard_hidden` occurred during the session; `ReikoVoiceDraftStore` switched to device-protected storage context (`DE`) so IME and Settings always see the same drafts.
- **Session & thread safety:** guarded `audioThread` `finally` cleanup by `sessionId.equals(activeSessionId)`; synchronized `ReikoSpeakerVerifier.extractEmbedding` under `LOCK`; switched end-of-recording `sampleSystemMetrics` to cached mode (`forceMem=false`).
- **Capsule cloud styles + unified preview:** replaced horizontally-squashed `RadialGradient` with 3 smooth rounded capsule styles (`Капсула` / `Плашка` / `Неон`) right inside the live preview dialog; unified preview and live overlay on `ReikoVoicePillOverlay.CloudGlowBgView`; wired `softnessRatio` so it actively controls glow spread; added `Handler` cleanup on dialog dismiss.

# (261223-0925-15) Рэйко

Сборка на базе `(261223-0925-14)`.

## Что добавлено и изменено в 261223-0925-15
- **Возвращён режим «Телесуфлёр» (поездом справа налево) по умолчанию** с выделением последнего слова жирным. Режим **«Из тумана»** остался переключаемым прямо в настройках.
- **Более фиолетовый и менее прозрачный фон:** дефолт фиолетовости `68%`, плотности `88%` (мягкий эллиптический градиент без чёрного центра и рамки).
- **Живое превью облачка прямо в настройках («Вид и позиция облачка (живое превью)»):** 4 ползунка (`Фиолетовость 0–100%`, `Плотность 40–96%`, `Ширина 65–96%`, `Высота сверху 6–40%`) + кнопка переключения анимации `Телесуфлёр / Из тумана` — все изменения сразу видны на мини-экране с живой анимацией текста.
- Все исправления `0925-14` (включая `ReikoSpeakerVerifier.java` и отдельный буфер «Черновики голоса») сохранены.


# (261223-0925-14) Рэйко

Сборка на базе `(261223-0925-13)`.

## Что добавлено в 261223-0925-14
- **Отдельный буфер голоса (`ReikoVoiceDraftStore.java`, «Черновики голоса»):** при сворачивании клавиатуры или смене приложения Рэйко сначала пытается вставить текст в поле ввода (`commitText()`), а если не успела — **НЕ трогает системный буфер обмена**, а сохраняет диктовку в отдельный список последних 20 черновиков с временем записи.
- **Просмотр и ручное копирование в настройках:** новый пункт **«Черновики голоса (N)»** позволяет открыть любую недовставленную фразу, скопировать её в обычный буфер (только по желанию), удалить по одной или очистить всё.


# (261223-0925-13) Рэйко

Сборка на базе `(261223-0925-12)` с учётом живых тестов `33688.mp4`, `33693.mp4` и логов `Reiko_Diag_261223-0925-12_2324.zip` / `2351.zip`.

## Что нового и исправлено в 261223-0925-13
- **Критический фикс `AUDIO_FOCUS_AUTO`:** `setCommunicationDevice()` и `requestAudioFocus()` разведены в независимые `try/catch` — `IllegalStateException` на ColorOS 17 больше не блокирует аудиофокус (в `0925-12` падало 8/8 раз).
- **Убран бесконечный дубль в режиме `field`:** предпросмотр больше не дёргает `setComposingText()` на каждом чанке.
- **Двухступенчатое сохранение при сворачивании:** сначала попытка `commitText()` в поле ввода; если связь оборвалась или вернулось `false` — автоматическое копирование в буфер обмена с уведомлением.
- **Оконная фильтрация голоса (`SV` до `GigaAM`):** в предпросмотре и при финальном декодировании короткое окно проверяется отпечатком голоса *до* запуска `GigaAM`, чтобы телевизор и чужие голоса не попадали в облачко и не тратили CPU.
- **Новое широкое «стекло-облачко»:** ширина `95%` экрана сразу при открытии (без скачка), более мягкий овал без чёрного центра и фиолетового ореола, шрифт `12.5sp` с мягкой тенью, кэшированный градиент без аллокаций на кадр.
- **Анимация текста по умолчанию — «Из тумана (по 2–3 слова)».**
- **Окно записи образца голоса:** диалог с текстом для чтения, отсчётом `4… 3… 2… 1…` и защитой от двойного нажатия.
- **Расширенная телеметрия:** append-only JSONL + безопасный опрос температуры/термального статуса, RAM PSS, частот CPU (`try/catch`) без root.
- **Настройки:** честная подпись «Поверх тулбара», повышен порог отсечения шума (RMS `>= 260`) и расширен фильтр фантомных слов (`okay`, `ok`, `yes`, `угу`, `да`, `спасибо`).
- **Оптимизации `SV` и 120 FPS:** чтение профилей до EOF, кэшированный вызов `View.setFrameRate()` с `FRAME_RATE_COMPATIBILITY_DEFAULT`.


# (261223-0925-12) Рэйко

База: 261223-0925-8

## Что нового в 261223-0925-12
- Плавное GPU-дыхание облачка голоса (RadialGradient без рамки, ~60 FPS, асимметричный EMA attack=0.32 / release=0.10, +16%), масштабируется только фон, текст остаётся чётким.
- Режим без живого текста: «Слушаю…» держится до фактического начала речи (RMS-гейт, не таймер), затем схлопывается в компактное облачко с осциллограммой и снова расширяется на «Распознаю…».
- Режим с живым текстом: осциллограмма чуть смещается влево, бегущая строка с fade слева и последним распознанным словом жирным.
- Fluid Cloud: фиолетовое свечение, компактный режим без всплывающей карточки поверх записи экрана.
- GigaAM-v4: аппаратный NoiseSuppressor + жёсткий Noise Gate (VAD_DROP), pause-based chunking (15–25 с, пауза ≥ 400 мс), livePartialEnabled декодирует только активный хвост, защита и pid-логирование model_loaded, настройка потоков CPU (4/6) и встроенный бенчмарк «Проверить устройство».
- Гарнитура OnePlus Buds Pro 4: setCommunicationDevice() с приоритетом LE Audio (TYPE_BLE_HEADSET) → USB/провод → Bluetooth SCO и гарантированным clearCommunicationDevice() на всех выходах; AudioFocusRequest (Не трогать / Приглушать / На паузу); короткий звуковой сигнал старт/стоп.
- Настройки: тематические разделы с иконками (Голос, Наушники и звук, Внешний вид, Диагностика, О программе) и 4 открытых переключателя на время теста.
- Телеметрия: CLIP_TAP → CLIP_OPEN (с типом содержимого буфера без текста), TRACKPAD_SCALE_START, VAD_CUT, CHUNK_DEC, VAD_DROP, cpu_decode_ms.
