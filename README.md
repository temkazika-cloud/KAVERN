# KAVERN

**KAVERN** is an offline-first AI assistant for Android combining local language-model inference, built-in tools, persistent memory and optional online research or remote AI providers.

## Current features

- **Local AI chat:** on-device GGUF inference powered by llama.cpp (C++17/JNI). Works offline once a model is downloaded or imported.
- **Model import and catalog:** download models or import GGUF files, with defensive file checks and memory preflight safeguards.
- **Built-in calculator:** the assistant can route calculation requests to a deterministic calculator tool.
- **Unit converter:** built-in conversion utility for supported units.
- **Text utilities:** text statistics, Base64 encoding/decoding and SHA-256 hashing.
- **JSON tool:** validation and formatting of JSON.
- **Code structure utility:** built-in analysis of code structure for supported requests.
- **Document assistant:** select a text document and request searches, content inspection, statistics, headings or JSON formatting. Read-only and bounded.
- **Web research:** optional multi-source search using Bing RSS, DuckDuckGo Lite and Wikipedia.
- **Optional remote AI:** configurable Gemini, Groq and OpenRouter providers. Requests are only sent after explicit opt-in; configured agents can run in parallel.
- **Persistent memory:** local SQLite chat history and searchable memory. The explicit memory command begins with `Запомни`.
- **Memory controls:** clear conversations, memory and agent traces in the app.
- **Voice input and output:** Android speech recognition and Text-to-Speech. Language and offline availability depend on the installed recognition service.
- **Cancellation:** cancel local generation and supported downloads or network requests.
- **Privacy safeguards:** remote inference and memory sharing are separately opt-in; provider keys are encrypted using Android Keystore. Android backup is disabled and no analytics SDK is included.

## Local models

The catalog offers multiple Qwen GGUF model sizes and quantizations. Recommended options depend on available RAM and compatibility. Larger models are experimental on memory-limited devices and may be slow or unstable. Model size alone does not guarantee better answers.

## Platform and architecture

- Kotlin Android app with C++17/JNI native inference.
- llama.cpp CPU inference and optional Vulkan acceleration on compatible 64-bit ARM builds.
- Native APK variants for **64-bit ARM (`arm64-v8a`) and 32-bit ARM (`armeabi-v7a`)**. Vulkan acceleration is configured for ARM64; 32-bit ARM uses CPU inference.
- Minimum Android version: Android 9 (API 28).
- Runtime safeguards adapt inference limits based on memory and thermal conditions.

## Privacy and online services

Local inference and memory remain on-device. When web search is enabled, queries are sent to configured search services. When remote AI is explicitly enabled, questions may be sent to selected providers; memory sharing requires a separate option. Provider policies and availability are controlled by those services.

The app's local database is stored in private app storage but is not encrypted at rest. API keys use Android Keystore-backed encryption.

## Build

Requirements: JDK 17, Android SDK Platform 35, Android Gradle Plugin 8.7.3 / Gradle 8.9, Android NDK 27.2.12479018, CMake 3.31.6, and Vulkan/SPIR-V headers plus shader compiler for the ARM64 native build.

```bash
gradle --no-daemon assembleDebug testDebugUnitTest lintDebug
```

GitHub Actions builds debug APKs for native ABIs, runs JVM unit tests and Android Lint, then uploads APK artifacts. Debug builds are for testing, not signed production releases.

## Source overview

- `MainActivity.kt`: UI, chat, settings, model import/download and interactions.
- `BrainEngine.kt` and `native-lib.cpp`: native model lifecycle and inference.
- `DeviceDetector.kt` / `DeviceRuntimeProfile.kt`: memory and runtime policy.
- `ToolRouter.kt`, `BrainCore.kt` and utility implementations: built-in tool routing.
- `OnlineAgents.kt`: remote providers and encrypted configuration.
- `BrainDatabase.kt`: conversations and memory.
- `AgentPipeline.kt`: agent planning and orchestration.

`migration/PocketBrain-AI` is a historical snapshot, not the active app module.
