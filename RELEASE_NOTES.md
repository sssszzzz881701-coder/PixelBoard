# PixelBoard v1.4.2-voice-step4-eva3 (2026-12-23)

- **Исправлена главная причина игнорирования микрофона (Device-Protected Storage):** `GboardVoiceSelectorSettings` переведён с сырого `pixelboard_prefs` на единое хранилище `GboardPatchesSettings.preferences(context)` с синхронным `.commit()` — теперь IME-сервис мгновенно видит выбранный движок (`Говорун 2` / `GigaAM-v4` / `Rambler` / `Стандартный`), меняет иконку микрофона и перехватывает нажатия.
- **Чистый перехват тапа и долгого нажатия (450 мс) из любого движка:** короткий тап при Говоруне/GigaAM запускает `ReikoVoiceRouter.toggleGovorunDictation`, при Rambler/Google — работает штатно; долгое удержание (450 мс) переключает движок по кругу даже из Rambler/Google. Убран дублирующий `setOnTouchListener` в `GboardExpressiveLookRuntime`.
- **Синхронизация тумблера «Использовать Говорун как основной»** с `Движок микрофона` и `GboardGovorunSettings`.
- **Родной трекпад `step3-fix1` / `step4` не тронут** (`0.50× / 0.65× / 0.80× / 1.00×`, замок, лупа, вертикаль `×0.72`).
