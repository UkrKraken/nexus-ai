# Компоненты и права

Автор проекта не назначал лицензию на собственный код. Этот перечень описывает сторонние компоненты. Условия на модели и данные проверяются отдельно до их загрузки и распространения.

| Компонент | Версия | Условия |
|---|---|---|
| [llama.cpp](https://github.com/ggml-org/llama.cpp/tree/b6089) и ggml | b6089 | MIT |
| [whisper.cpp](https://github.com/ggml-org/whisper.cpp/tree/v1.7.6) | v1.7.6 | MIT |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx/tree/v1.12.14) | 1.12.14 AAR | Apache-2.0 для проекта, ONNX Runtime MIT. Дополнительные условия зависят от сборки и фонемизатора |
| [MapLibre Native](https://github.com/maplibre/maplibre-native/tree/android-v11.11.0) | Android 11.11.0 | BSD-2-Clause, сторонние компоненты по уведомлениям проекта |
| Tess-two / Tesseract | 9.1.0 | Apache-2.0 и условия библиотек обработки изображений |
| PDFBox Android | 2.0.27.0 | Apache-2.0 |
| CommonMark Java с GFM tables | 0.24.0 | BSD-2-Clause |
| AndroidX Compose BOM / Room / WorkManager / DataStore | 2025.05.01 / 2.7.2 / 2.10.2 / 1.1.7 | Apache-2.0 |
| Kotlin и плагин Compose / KSP | 2.1.21 / 2.1.21-2.0.1 | Apache-2.0 |
| AGP / Gradle | 8.10.1 / 8.11.1 | Apache-2.0, см. уведомления дистрибутива |
| JDK / Android SDK / NDK / CMake | 21 / 36 / 28.2.13676358 / 3.22.1 | По условиям соответствующих поставщиков |

Тексты основных уведомлений находятся в app/src/main/assets/licenses. Отдельная проверка транзитивных лицензий перед публичным релизом обязательна. В частности, eSpeak NG имеет GPL-3.0-or-later, голоса Piper могут иметь ограничения на распространение. Не считать все голоса Apache-2.0. Голосовые данные, GGUF, ASR, tessdata, учебники и картографические базы не поставляются. См. [MODEL_SETUP.md](MODEL_SETUP.md) и [MAP_SETUP.md](MAP_SETUP.md).
