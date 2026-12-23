# (261223-1012) Рэйко

- **Встроенная плашка диктовки строго в тулбаре клавиатуры (`ReikoVoicePillOverlay`)**:
  - привязка к точным координатам `live_mic` в окне IME (больше не улетает наверх экрана и не перекрывает приложение);
  - заменяет левую часть тулбара во время записи, оставляя кнопку микрофона справа полностью видимой и кликабельной.
- **3 режима живого офлайн-черновика в одной сборке (переключаются в настройках Рэйко)**:
  - **Поверх волны (по умолчанию)** — «магический» мелкий текст без рамок с мягким градиентным затуханием по краям прямо поверх приглушённой осциллограммы;
  - **Облачко над тулбаром** — компактное полупрозрачное облачко предпросмотра над яркой волной;
  - **Прямо в тексте** — живой черновик у курсора (`setComposingText`), заменяется финальной расшифровкой `GigaAM-v4` при стопе или чисто стирается при отмене (`×`).
- **Яркая живая кнопка микрофона (`ReikoMicBadgeFactory`)**: повышенная яркость и контраст градиента, мягкая пульсация и анимация полосок в такт голосу (RMS) во время записи.
- **Фикс пробоя стокового «Говорите…»**: касания по встроенной плашке (`×` / `■`) проходят напрямую к её кнопкам, а касания по зоне микрофона надёжно перехватываются без утечки в стоковый голосовой ввод Google.
- **Потокобезопасный офлайн-превью `GigaAM-v4`**: промежуточное распознавание окна последних 10 секунд каждые ~1 с на отдельном фоновом потоке с `DECODE_LOCK`.

# (261223-1012) Рэйко

- **Живая плашка диктовки (`ReikoVoicePillOverlay`)** прямо внутри окна клавиатуры (без лишнего разрешения поверх всех окон):
  - реальная **осциллограмма (RMS)**, плавно реагирующая на голос;
  - **таймер записи** (`0:00`, `0:01`...), на этапе декодирования сменяется на `Распознаю…`;
  - кнопка отмены **`×`** (пропускает расшифровку и вставку) и кнопка стопа **`■`**.
- **Виброотклик (haptic)** на старт, стоп и отмену записи.
- **Умный пробел при цепочке диктовок**: проверяет символ перед курсором (`getTextBeforeCursor`) и не оставляет лишний пробел в конце.
- **Фикс индикации GigaAM-v4**: исправлен сброс `activeInAppGigaAm` в `ReikoVoiceRouter.java` (из-за которого в `eva13` не показывался статус `Распознаю…`).

## v1.4.2-voice-step4-eva6 (2026-12-23 05:46 МСК)
- **DIRECT BYTECODE HOOK (`GboardGovorunVoicePatch.kt`):** Injected direct call to `GboardTrackpadRuntime.attachToService(InputMethodService)` at the start of `InputMethodService.onStartInputView`. Previously `GboardGovorunVoicePatch` only called base-repo `GboardGovorunRuntime.onStartInputView`, which did not know about `GboardTrackpadRuntime`, so `attachToService` was never invoked.
- **Window attach retry (`GboardTrackpadRuntime.java`):** Added MainLooper retry in `attachToService` if `service.getWindow()` is null on first `onStartInputView`.
- **Topmost icon lookup (`GboardExpressiveLookRuntime.java`, `GboardTrackpadRuntime.java`):** `findFirstImageView` now prefers `ImageView` named `icon` (or topmost visible `ImageView` in reverse Z-order) to avoid hitting background `ImageView`s inside `SoftKeyView`.

## v1.4.2-voice-step4-eva5 (2026-12-23 05:26 МСК)
- **CRITICAL FIX (`GboardPatchesSettingsPatch.kt`):** Added missing `gboardGovorunVoicePatch` and `gboardGovorunManifestPatch` to `dependsOn(...)` of `gboardPatchesSettingsPatch`. Previously both internal patches were skipped by `patcher.jar`, so `InputMethodService.onStartInputView` never called `GboardTrackpadRuntime.attachToService(ime)` and toolbar mic interception never attached.
- **Visible BuildConfig version (`gradle.properties`):** Bumped `version = 1.4.2-voice-step4-eva5` so the settings footer visibly confirms `PixelBoard 1.4.2-voice-step4-eva5`.
- **Safe engine selection (`GboardPatchesSettingsActivity.java`):** Wrapped `syncAccessPoint` in `try/catch` and added confirmation toast on engine selection.

## v1.4.2-voice-step4-eva4 (2026-12-23 05:15 МСК)
- **Root-cause fix (CE vs DE storage split):** `GboardVoiceSelectorSettings` now stores a Device-Protected Storage file mirror (`reiko_voice_engine.txt`) in addition to `GboardPatchesSettings.preferences(context)`, and auto-migrates any legacy CE `pixelboard_prefs` / `GboardGovorunSettings` flag on startup (`ensureSyncedToDeviceStorage`). Eliminates the bug where `GboardPatchesSettingsActivity` showed «Говорун 2» while `InputMethodService` (directBootAware DE context) fell back to `ENGINE_RAMBLER`.
- **Visible mic badge fix:** `findFirstImageView` in both `GboardExpressiveLookRuntime` and `GboardTrackpadRuntime` now skips `GONE`/`INVISIBLE`/empty helper `ImageView`s and targets the actual visible mic icon `ImageView`.
- **Long-press sync:** Long-pressing the toolbar mic now also syncs `GboardRamblerSettings.writeRamblerEnabled(...)`.
- **Build visibility & StarForge v0.4.6:** Footer version bumped to `PixelBoard 1.4.2-voice-step4-eva4`; `starforge.json` updated to `{"repo": "PixelBoard", "mode": "overlay"}`.

# PixelBoard v1.4.2-voice-step4-eva3 (2026-12-23)

- **Исправлена главная причина игнорирования микрофона (Device-Protected Storage):** `GboardVoiceSelectorSettings` переведён с сырого `pixelboard_prefs` на единое хранилище `GboardPatchesSettings.preferences(context)` с синхронным `.commit()` — теперь IME-сервис мгновенно видит выбранный движок (`Говорун 2` / `GigaAM-v4` / `Rambler` / `Стандартный`), меняет иконку микрофона и перехватывает нажатия.
- **Чистый перехват тапа и долгого нажатия (450 мс) из любого движка:** короткий тап при Говоруне/GigaAM запускает `ReikoVoiceRouter.toggleGovorunDictation`, при Rambler/Google — работает штатно; долгое удержание (450 мс) переключает движок по кругу даже из Rambler/Google. Убран дублирующий `setOnTouchListener` в `GboardExpressiveLookRuntime`.
- **Синхронизация тумблера «Использовать Говорун как основной»** с `Движок микрофона` и `GboardGovorunSettings`.
- **Родной трекпад `step3-fix1` / `step4` не тронут** (`0.50× / 0.65× / 0.80× / 1.00×`, замок, лупа, вертикаль `×0.72`).

# PixelBoard v1.4.2-voice-step4-eva2 (2026-12-22)

- **Родной трекпад `step3-fix1` / `step4` не тронут** (`0.50× / 0.65× / 0.80× / 1.00×`, замок, лупа, вертикаль `×0.72`).
- **Железный перехват кнопки микрофона (верхний правый угол тулбара):** помимо поиска по ID и `contentDescription`, добавлена резервная хит-зона правого верхнего угла тулбара (`relX 0.80..1.00`, `relY -0.02..0.21`), чтобы клик по микрофону **гарантированно** перехватывался до Gboard при любом ID/оформлении `18.8.3`.
- **Работает и для `Говорун 2`, и для `GigaAM-v4`:** при выбранном `GigaAM-v4` диктовка идёт через установленный `com.govorun.lite` (с честным `Toast`), без тихого отката на Google.
- **Переключение движка долгим нажатием на микрофон (`450 мс`):** виброотклик + цикл `Говорун 2 → Rambler → Обычный Google → Говорун 2` прямо с клавиатуры.
