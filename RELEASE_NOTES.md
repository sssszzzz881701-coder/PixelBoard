# ReiPixelBoard 29.55 GPU (270101-0110-29.55-GPU)

Главный фокус релиза — исправление всех 4 проблем, найденных R&D-командой по логам `29.53_GPU`:
1. **Говорун 2 (AIDL v1):** исправлен сдвиг transaction codes в `IRecognitionService.aidl` под `v2.3.2` — теперь приходят ответы и в `continuous`, и в `oneshot`, работает `cancel`, добавлен 25 с watchdog и единый OLED-статус «Говорун 2» с живым RMS.
2. **Adreno Vulkan GPU `Qwen3.5-0.8B`:** добавлена явная остановка по `<|im_end|>` в нативном JNI, пересчитан `maxTokens` от токенов и добавлена полная телеметрия (`backend`, `load_ms`, `prefill_ms`, `gen_ms`, `tok_s`, `stop_reason`).
3. **Локальный `GigaAM-v4`:** перенос `RuPunct` на склеенный текст (ноль ложных точек на паузах), `450 мс` pre-roll на чанки `2+`, `maxSpeechDuration = 25 с` и автомиграция словаря терминов (`Говорун`, `сборка`, `Grok`, `Qwen`, `Gemma`, `промпта`).
4. **CI-защита:** проверка 16 KB page alignment (`0x4000`) для Android 17 / OnePlus 15.
