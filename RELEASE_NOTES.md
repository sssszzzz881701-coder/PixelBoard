# Рэйко v1.5.4 (21.12.2026)

## Что исправлено в этой сборке
- **Трекпад пробела (`GboardTrackpadRuntime.java`)**:
  - Свайп вверх из пробела больше не отдаёт `ACTION_MOVE` обратно в приложение (устранено сворачивание клавиатуры в чате Gemini).
  - Убран скрытый двойной тап двумя пальцами (`320 мс` + `Toast`) и сброшен `lastTwoFingerDownMs` при выходе из сессии.
  - Исправлен `findPointerIndex(primaryPointerId)` внутри `bufferingSpace`, добавлен cooldown `120 мс` после обычных клавиш против ложных срабатываний при быстром наборе.
  - В режиме двух пальцев добавлены `MIN_MOVE_DP`, сброс `accumPrimaryX/Y` и `accumSecondaryX` при передаче ведущего пальца и развороте направления.
  - Убрана обрезка `rawH * 0.87f`, исправлен зажим `left` по `decorW - w`, убран неиспользуемый `decorLoc`, снято глобальное ограничение `y / decor.getHeight() >= 0.85f` для плавающей/разделённой клавиатуры.
  - Добавлен `try/finally` в `flushBufferedEvents()`, сброс при `onWindowFocusChanged(false)`, обновление цвета оверлея при смене темы и очистка `overlayView` в `onDetachedFromWindow()`.
- **Внешний вид и производительность**:
  - `invert_top_corners` принудительно `false` по умолчанию в `ensureDefaults()` + русская подпись-предупреждение (убирает вогнутый скос наружу и зазор сверху, PixelBoard `#330`).
  - Убран покадровый вызов `applyClipboardPolish()` из `onPreDraw()` (устранена лишняя нагрузка на 120 Гц экране).
  - Почищен мёртвый код/импорты в `GboardExpressiveLookPatch.kt`.
- **Настройки, голос и обновления**:
  - Исправлен захват устаревшего значения `activeVoiceEngine` в клик-лямбде переключателя голоса.
  - Убрано устаревшее упоминание Rambler в описании Говоруна; честно помечен статус авто-закрытия буфера обмена.
  - Исправлена null-безопасность `targetPackageVersionName()` и защищены устаревшие вызовы `setStatusBarColor`/`setNavigationBarColor` на API 35+.
  - Выровнены версии (`1.5.4`), `baseGboardVer` (`v18.8.3`) и fallback-пакет (`com.rpixlboard.keyboard`).
- **Сборка и CI**:
  - Выключен `Add Gboard Signature Bypass` в `options.json` (несовместим с Gboard `18.8.3` по `Constants.kt`).
  - В `.github/workflows/build-apk.yml` добавлен жёсткий `exit 1`, если не заданы секреты подписи (`PIXELBOARD_KEYSTORE_BASE64`, `PIXELBOARD_KEYSTORE_PASSWORD`).
