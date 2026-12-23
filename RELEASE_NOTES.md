# PixelBoard v1.4.2-voice-step4-eva4 (Overlay Test Build)

## Что исправлено после анализа 24457.mp4
1. **Единое хранилище движка (DE file mirror + автомиграция):** в `step4-eva3` экран настроек (CE-контекст) показывал «Говорун 2» через фолбэк `GboardGovorunSettings`, тогда как сама клавиатура (`InputMethodService`, `directBootAware` DE-контекст) не видела этот ключ и падала в `Rambler`. Теперь активный движок зеркалится в файл `reiko_voice_engine.txt` внутри Device-Protected Storage и автоматически мигрирует при открытии настроек — без повторного переключения.
2. **Иконка микрофона (Gemini Live badge):** `findFirstImageView` в `GboardExpressiveLookRuntime` и `GboardTrackpadRuntime` теперь пропускает скрытые (`GONE`/`INVISIBLE`) и пустые `ImageView` внутри `SoftKeyView`, заменяя именно видимую иконку микрофона.
3. **Синхронизация Rambler при долгом нажатии:** долгое удержание микрофона на тулбаре теперь также синхронизирует флаг `GboardRamblerSettings`.
4. **Метка версии и StarForge v0.4.6:** внизу настроек отображается `PixelBoard 1.4.2-voice-step4-eva4`, а `starforge.json` содержит `"mode": "overlay"`.
