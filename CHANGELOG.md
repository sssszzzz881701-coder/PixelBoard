## 29.54 GPU (270101-0035-29.54-GPU)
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
