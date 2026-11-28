# PocketBrain AI

Offline-first Android assistant for Samsung Galaxy Tab A11+ and POCO F6.

## Foundation 0.1.0

- Native Android application written in Kotlin.
- C++17 JNI library built with CMake.
- Persistent SQLite knowledge and conversation storage.
- 29 curated starter facts across science, math, computing, language, and safety.
- Minimal dark chat interface.
- No paid cloud LLM API.

## Honest capability status

This is an application foundation, not yet a generative AI. The current native bridge normalizes text; it does not run a language model. The app answers matching starter questions and clearly reports when it has no verified answer.

Conversation history is persistent memory, not model-weight training. The initial database contains 29 facts, not 1,000. Growing it safely requires source URLs, timestamps, deduplication, and contradiction handling.

## Build

Requirements:
- JDK 17
- Android SDK Platform 35
- Android Gradle Plugin 8.7.3 / Gradle 8.9
- Android NDK and CMake 3.22.1

Open the repository as a Gradle project in Android Studio, install the requested SDK/NDK components, then build the `app` module.

## Architecture

- `MainActivity.kt`: chat UI.
- `BrainEngine.kt`: question routing.
- `BrainDatabase.kt`: local knowledge and chat history.
- `native-lib.cpp`: JNI boundary for the future inference engine.

## Roadmap

1. Integrate llama.cpp through its Android CMake build and JNI generation API.
2. Add GGUF model download/selection, checksums, and RAM-budget checks.
3. Add optional web retrieval with source attribution and safe parsing.
4. Add a review queue before retrieved facts enter persistent knowledge.
5. Expand toward 1,000 source-backed knowledge entries.
6. Add automated Android builds and device smoke tests.

The 4–5 GB RAM target is a ceiling, not a guarantee. Model size, context length, KV cache, Android, and the UI all use memory. Benchmark on each target device before selecting a model.

No analytics or telemetry SDK is included. Local database files remain in the app's private storage.
