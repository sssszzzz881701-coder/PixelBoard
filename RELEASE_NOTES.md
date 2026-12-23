# (261223-0925-log) Рэйко

- **Встроенный офлайн `GigaAM-v4` напрямую в Рэйко** (без Говоруна и AIDL): добавлен `ReikoGigaAmEngine.java` на базе `sherpa-onnx` (`OfflineRecognizer`, `modelType = nemo_transducer`, `featureDim = 64`, `16 kHz`, `greedy_search`).
- **Упаковка `sherpa-onnx` в CI (`build-apk.yml`)**: из AAR извлекается `classes.jar` (в `implementation` расширения) и `lib/arm64-v8a/*.so` (инъекция без сжатия в `gboard-merged.apk` перед патчингом и подписью).
- **Сохранены все фиксы `eva12` (`0853`)**: замедление трекпада `0.50×` строго на клавише пробела (`space`/`пробел`), перетаскивание плиток `Hold and drag to customize` без задержек.
