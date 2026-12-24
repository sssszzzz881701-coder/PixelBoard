# (261223-0925-16) ReiPixelBoard

- Исправлен `AUDIO_FOCUS_AUTO` (`IllegalStateException` из-за отсутствующего `OnAudioFocusChangeListener`).
- Добавлен переключатель **3 стилей облачка** прямо в живом превью: **Капсула** (`glass_pill`), **Плашка** (`frosted_bar`), **Неон** (`neon_pill`) — один общий `CloudGlowBgView` для превью и диктовки, оживлён `softnessRatio`.
- Резервное сохранение текста в `ReikoVoiceDraftStore` при сворачивании клавиатуры (`keyboard_hidden`), общий DE-контекст хранилища черновиков.
- Защита от затирания новой сессии в `finally` (`sessionId`), `synchronized (LOCK)` для `extractEmbedding`, лёгкий `sampleSystemMetrics(..., false)` при остановке записи.
- Очистка `Handler` и анимаций при закрытии диалога превью.
