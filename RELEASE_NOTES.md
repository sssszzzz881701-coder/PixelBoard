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

# ReiPixelBoard 29.61_GPU (`270101-1220-29.61-GPU`)

Сборка поверх `29.60_GPU` с расширенным локальным слоем оформления текста (`0 мс`, `0 МБ` RAM):
- **Говорун 2 + локальный пост-фильтр:** финальные коммиты Говоруна 2 (Direct и Hybrid/Buffered) теперь проходят через `ReikoTextCorrector.applyPostFilter()` — автозамены, автосписки, чистка пунктуации и капитализация.
- **Новые правила автосписков:** поддержка `1-е`, `1-я`, `2-е`, `3-й`, `1)`, `2)`, `3)` + словесных форм (`первое`, `во-первых`...), нормализация `;`/`,` в конце пунктов в `.`, расширенные вводные слова (`особенности:`, `перечисляю:`, `причины:` и др.).
- **Отдельные тумблеры в настройках:** «Постобработка для Говоруна 2 (0 мс)», «Автосписки (1. / 2. / 3. и - )», «Заглавные буквы после точек».
