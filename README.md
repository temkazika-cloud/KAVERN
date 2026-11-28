# KAVERN

**KAVERN** is an offline-first AI assistant for Android. It combines local language-model inference, built-in utilities, multi-step agent workflows, persistent memory, document tools, voice interaction and optional online research or remote AI providers.

## Features currently implemented

### Chat and local AI
- Chat interface with conversation history, new chats, message copying and answer regeneration.
- On-device GGUF model inference powered by llama.cpp through C++17/JNI.
- Local chat can run without internet after a model has been downloaded or imported.
- Model catalog with several Qwen model sizes and quantizations, model download, GGUF file import, installed-model selection and model switching.
- Defensive GGUF header/file checks, bounded downloads/imports, free-memory preflight checks and incomplete-download cleanup.
- Runtime profiles adapt context size, output budget, CPU threads, micro-batches and GPU offload to available memory and thermal status.
- CPU inference and optional Vulkan acceleration on compatible 64-bit ARM devices; CPU fallback is available.
- Request cancellation for local generation and supported network/download operations.

### Built-in tools
- **Calculator:** deterministic arithmetic evaluation, including operator precedence, parentheses and supported arithmetic operations.
- **Unit converter:** supported conversions for length, mass, volume, speed, power, time and temperature.
- **JSON validator/formatter:** syntax validation for JSON objects and arrays, plus formatting of a selected JSON document.
- **Code structure checker:** basic structural checks for brackets and quoted strings. This is not a compiler, static analyzer or test runner.
- **Text utilities:** text statistics (characters, non-whitespace characters, words and lines), Base64 encoding/decoding and SHA-256 hashing.
- **Document tools:** work with a user-selected text document; search within it, show selected line ranges, list headings, calculate document statistics, read a bounded excerpt for analysis and format JSON. Document operations are read-only and size-limited.
- Tool routing uses an allowlist; the model can propose a tool, but only registered local tools can be executed.

### Agent and reasoning workflow
- Multi-step agent pipeline with a manager that turns a request into a bounded task plan.
- Specialized worker roles for reasoning, coding, translation and research.
- Dependency-aware task ordering and execution in small batches.
- Checkpoint reviews of completed work and a final independent critique.
- Code-focused review of generated code fragments and whole-code consistency.
- Bounded prompt/output sizes and task-count limits.
- Configurable reasoning effort levels that affect planning depth and token/task budgets.
- Project-intake questions for supported game-development requests when essential requirements are missing.
- Pipeline run history and saved execution steps in the local database.
- The model is instructed not to claim that code was executed or tests passed without actual execution evidence.

### Search and external AI
- Optional web research using Bing RSS, DuckDuckGo Lite and Wikipedia.
- Multi-source result interleaving, relevance ranking, deduplication, safe-URL filtering, evidence-size limits and source diversity checks.
- Research prompts are designed to cite supplied source titles and URLs, compare sources and disclose uncertainty or missing evidence.
- Optional remote AI providers: Gemini, Groq and OpenRouter-compatible endpoints.
- Configured remote agents can run in parallel after the user explicitly enables remote inference.
- Memory sharing with remote providers has a separate opt-in control.
- Search queries and selected web excerpts may be sent to the configured search services and, when remote inference is enabled, included in provider requests.

### Memory and knowledge
- Local SQLite storage for conversations, long-term memories and agent pipeline runs.
- Full-text memory search (FTS4) and retrieval of relevant saved context for new requests.
- Explicit memory saving using messages beginning with Запомни.
- Conversation history and memory controls in the app.
- Personal-data clearing removes conversations, long-term memory and agent traces while preserving built-in knowledge, model files and API credentials.
- Automatic retention limits keep storage bounded.
- Built-in knowledge entries are stored separately from personal memory.

### Voice and attachments
- Voice input through the Android speech-recognition service, with language selection.
- Spoken answers through Android Text-to-Speech, including an automatic speech option.
- Attachment menu with camera, photo picker and general file picker entry points.
- Speech recognition language and offline availability depend on the recognition service installed on Android.

### Interface
- Chat screen with message composer, send and stop controls.
- Navigation drawer and quick panel.
- Settings for model selection/download, web search, reasoning effort, online providers, memory and speech.
- Conversation history, memory view, document selection, answer regeneration and copy controls.

## Model catalog

The current catalog includes:
- Qwen3 0.6B Q4_0
- Qwen3 1.7B Q4_K_M
- Qwen3 4B Q4_K_M
- Qwen2.5 7B Instruct Q4_K_M
- Experimental Qwen3 8B Q2_K and Q3_K_S
- Experimental Qwen3 14B IQ2_XS

The app filters recommendations and downloads using available-memory checks. Larger quantized models are experimental and can be slow, unstable or unavailable when Android has insufficient free memory. Lower-bit quantization can reduce model quality. Model size alone does not guarantee better answers.

## Platform and architecture

- Kotlin Android application with C++17/JNI native inference.
- llama.cpp CPU backend; optional Vulkan GPU offload on compatible 64-bit ARM builds.
- APK native ABI targets: **64-bit ARM (arm64-v8a) and 32-bit ARM (armeabi-v7a)**.
- ARM32 uses CPU inference; Vulkan offload is configured for ARM64.
- Minimum Android version: Android 9 (API 28).
- Runtime device detection includes memory, CPU capability, 64-bit support, Vulkan availability and thermal status.

## Privacy and security

- Local conversations and long-term memory are stored in the app's private SQLite database. The database itself is not encrypted at rest.
- API credentials are encrypted using Android Keystore-backed AES-GCM.
- Remote inference requires explicit opt-in; memory sharing requires a separate opt-in.
- User input, model output and external context are bounded before being passed through the pipeline.
- Security rules scrub likely credentials before optional remote-provider egress and treat memory, documents, web excerpts and agent outputs as untrusted context.
- Cleartext network traffic is disabled, Android backup is disabled and no analytics SDK is included.
- Online provider privacy, retention, quotas and availability are governed by those providers.

## Build

Requirements:
- JDK 17
- Android SDK Platform 35
- Android Gradle Plugin 8.7.3 / Gradle 8.9
- Android NDK 27.2.12479018
- CMake 3.31.6
- Vulkan and SPIR-V headers plus shader compiler for the ARM64 native build

Build and run unit tests and lint:

~~~bash
gradle --no-daemon assembleDebug testDebugUnitTest lintDebug
~~~

GitHub Actions builds debug APKs for the configured native ABIs, runs JVM unit tests and Android Lint, and uploads APK artifacts. Debug APKs are for testing and are not signed production releases.

## Main source layout

- MainActivity.kt: chat UI, settings, model management, voice and attachment entry points.
- BrainEngine.kt / native-lib.cpp: model lifecycle and llama.cpp inference.
- ModelCatalog.kt, ModelFileRules.kt, ModelFileCopyRules.kt: model catalog and bounded model-file handling.
- DeviceDetector.kt / DeviceRuntimeProfile.kt: hardware detection and adaptive runtime limits.
- BrainCore.kt / ToolRouter.kt / DocumentTools.kt / LocalTextTools.kt: deterministic local tools.
- AgentPipeline.kt and agent rule classes: planning, worker roles, checkpoints, critique and output review.
- WebSearch.kt / WikipediaSearch.kt: multi-source research.
- OnlineAgents.kt: optional remote providers and encrypted API-key storage.
- BrainDatabase.kt: conversations, knowledge, long-term memory and pipeline history.
- SecurityKernel.kt: input/output bounds, trust boundaries and credential redaction.

The migration/PocketBrain-AI directory is a historical snapshot, not the active app module.
