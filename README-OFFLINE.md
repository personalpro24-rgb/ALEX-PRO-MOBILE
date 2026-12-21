# ALEX PRO Mobile 1.7.0
Standalone Android chat with an offline voice screen. ARM64 phones, Android 8+.
Model: Qwen2.5-0.5B-Instruct-GGUF (Apache-2.0), official Qwen Q4_K_M download ~491 MB; SHA-256 verified before use.
Inference: llama.cpp b5046 (MIT), built into the application. No external computer is required for generating text after installation and model download. Local conversations are stored on device, separate from the existing computer mode.
Voice recognition on Android 12+ uses the on-device recognizer when available, and TTS requires an installed Russian voice. The existing remote activity retains the previous account/settings and remote updater.
Model source: https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF
Inference source: https://github.com/ggml-org/llama.cpp/tree/b5046
To compile locally, clone the pinned llama.cpp tag into android/app/src/main/cpp/llama.cpp, install NDK 27.2.12479018 and CMake 3.22.1, then run Gradle 8.9 assembleRelease.
