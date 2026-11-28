# KAVERN

Offline-first Android assistant with local GGUF inference (llama.cpp), optional multi-source web research, configurable remote AI agents, and persistent SQLite memory.

## Current implementation

- Kotlin Android app with C++17/JNI llama.cpp runtime pinned to `a956a852c9c8bc1fb07206364838ddef299178c0`.
- Current APK build target: **ARM64 only** (`arm64-v8a`), matching devices such as POCO F6. Vulkan GPU offload is built for ARM64; CPU fallback is retained.
- GGUF import through Android Storage Access Framework and direct Hugging Face downloads.
- GGUF magic/version and header-count sanity checks, free-RAM preflight, streaming byte limits, free-storage reserve, and cleanup of incomplete files. Header checks are defensive screening, not a complete validation of all tensor data.
- Model switching loads the replacement before swapping handles, so a failed load preserves the current model. This transactional behavior can temporarily require memory for both models; the RAM preflight checks currently available memory, but physical-device validation is still required.
- Runtime profiles reduce context length, output length, micro-batch size, and CPU thread count under memory pressure; Android 10+ thermal status now applies additional cooling limits before local inference.
- llama.cpp uses mmap model loading, ARM64 NEON/KleidiAI kernels, Vulkan layer offload when available, Q8_0 KV cache, Flash Attention compatibility retries, and CPU fallback.
- Optional web search across Bing RSS, DuckDuckGo Lite, and Wikipedia. Results are interleaved so a single provider cannot crowd out the others.
- Optional remote agents through Gemini, Groq, and OpenRouter. Up to three configured providers run in parallel only after a separate explicit opt-in; memory sharing requires a second independent opt-in.
- Persistent SQLite conversation and memory storage with FTS4 search. Conversation history is migrated into the memory index; automatic retention bounds keep at most 500 conversations, 1,000 memory entries, and 100 agent pipeline runs.
- A one-tap personal-data wipe removes conversations, long-term memory, and agent traces while preserving built-in knowledge, model files, and API credentials.
- Explicit memory command: start a message with `Запомни`.
- API keys are encrypted with AES-GCM using Android Keystore. Cleartext traffic is disabled, Android backup is disabled, and no analytics SDK is included.
- Remote requests, web searches, model transfers, and local generation can be cancelled from the app.
- Assistant replies can be spoken through Android Text-to-Speech; voice input uses the installed Android speech recognizer with Russian, Ukrainian, or device-language selection. Speech recognition availability and offline support depend on the installed recognition service.

## Local model catalog

Available downloads include Qwen3 0.6B Q4_0, Qwen3 1.7B Q4_K_M, Qwen3 4B Q4_K_M, Qwen2.5 7B Q4_K_M, experimental Qwen3 8B Q2_K / Q3_K_S, and experimental Qwen3 14B IQ2_XS.

For an 8 GB POCO F6, the 1.7B model is the conservative default. The 4B model is offered only when current free RAM passes the preflight checks. The 8B model is experimental and offered only at 5.5 GB free RAM for Q2_K or 6.2 GB for Q3_K_S; 7B and 14B files are generally rejected on an 8 GB device. A 14B model in IQ2_XS has substantial quality loss; parameter count alone does not guarantee better answers. No stable 10B+ performance claim is made without physical-device benchmarks.

## Memory and performance safeguards

- Imports and downloads are capped while streaming, even when the file provider or HTTP server omits Content-Length.
- Copy limits account for currently available RAM and reserve at least 128 MiB of free app storage.
- 32-bit runtime policy is retained in the compatibility rules, but the current Gradle APK is ARM64-only.
- The previous native model is freed only after the replacement loads successfully. This avoids losing the working model on ordinary load failure but increases peak memory during switching; on memory-constrained devices, avoid switching between large models while other apps are active.
- Prompt trimming preserves the beginning of the system prompt and the newest end of the user context.
- Cancellation propagates to native inference and active HTTP connections.
- Runtime policy re-reads free RAM and Android thermal status before local inference. Moderate, severe, and critical thermal states progressively reduce prompt/output budgets, CPU threads, and micro-batches.
- Model profiles use the GGUF filename/model identity rather than quantized file size to distinguish 8B from smaller models. This avoids classifying a compact 8B Q2 file as a 4B model.
- Vulkan offload is selected per model and memory tier, capped at 24 layers, and retried through progressively smaller layer counts before CPU fallback. Experimental 8B profiles deliberately use CPU-only inference: Adreno shares physical RAM with Android, so GPU layer allocations can make an 8 GB phone less stable. Smaller models can still use Vulkan offload.
- Prompt micro-batches are passed from the device profile into llama.cpp and stay at 32 tokens for 8B. 8B context is capped at 256 prompt tokens with 32 output tokens for both Q2_K and Q3_K_S; the CPU-only profile uses two threads and a 32-token micro-batch. The 8B profile bypasses the multi-agent manager/worker/critic chain and answers in one local inference pass to reduce repeated context allocation and heat. Context creation retries smaller batches and compatible KV-cache/Flash-Attention combinations.
- Native inference writes prompt evaluation time, decode time, generated token count, total latency, and estimated decode tokens/second to Android logcat under the `Kavern` tag. These measurements are diagnostic, not yet a validated performance benchmark.
- Experimental Qwen3 8B options are exposed only when the free-RAM gate is met: Q2_K (about 3.28 GB, strong quality loss) from 5.5 GB free RAM, or Q3_K_S (about 3.77 GB) from 6.2 GB free RAM.
- These checks reduce risk; Android memory pressure, sustained speed, and Adreno Vulkan behavior still require real-device testing.

## Online services and privacy

- Configuring a provider key does not enable remote inference. Questions and enabled web excerpts are sent only after a separate explicit remote-agent opt-in. Up to three configured providers may receive the question when enabled.
- Relevant saved memory and the recent conversation context are not sent to online agents unless the separate memory-sharing option is enabled.
- When web search is enabled, the search query is sent to Bing, DuckDuckGo, and Wikipedia; returned snippets are also included in requests to configured remote agents.
- API keys are encrypted with Android Keystore. Conversation history and memory are stored in the app's private SQLite database, but the database itself is not encrypted at rest. Users can clear conversations, memory, and agent traces from the memory screen; built-in knowledge, model files, and API keys are preserved.
- Android backup is disabled. No analytics or telemetry SDK is included.
- Online provider quotas, retention policies, free tiers, and model availability are controlled by those providers and may change.

## Build

Requirements:

- JDK 17
- Android SDK Platform 35
- Android Gradle Plugin 8.7.3 / Gradle 8.9
- Android NDK 27.2.12479018
- CMake 3.31.6
- Vulkan and SPIR-V headers / shader compiler for the CI native build

Build and tests:

```bash
gradle --no-daemon assembleDebug testDebugUnitTest lintDebug
```

GitHub Actions builds the ARM64 debug APK, runs JVM unit tests and Android Lint, then uploads the APK artifact. A debug APK is for testing; it is not a signed production release.

## Main source layout

- `MainActivity.kt`: UI, model import/download, cancellation, online settings, and chat flow.
- `BrainEngine.kt`: synchronized native model lifecycle and local generation.
- `native-lib.cpp`: llama.cpp JNI, model/context/sampler lifecycle, KV cache fallback, and cancellation.
- `DeviceDetector.kt` / `DeviceRuntimeProfile.kt`: device memory detection and runtime limits.
- `ModelCompatibilityRules.kt` / `ModelFileRules.kt` / `ModelFileCopyRules.kt`: model size, GGUF header, and bounded streaming validation.
- `OnlineAgents.kt`: encrypted API-key storage, explicit remote-inference consent, and remote provider calls.
- `SafetyPromptRules.kt`: shared safety, uncertainty, and untrusted-context instructions for local agent roles.
- `WebSearch.kt` / `WikipediaSearch.kt`: bounded multi-source web search and response handling.
- `BrainDatabase.kt`: local knowledge, conversations, persistent memory, FTS4 index, and agent pipeline history.
- `AgentPipeline.kt` / `AgentPlanRules.kt`: bounded multi-agent planning and validation.
- `app/src/test`: unit tests for model policies, file-copy limits, memory search, prompt budgets, planning, and search result diversity.

The `migration/PocketBrain-AI` directory is a historical snapshot and is not the active app module.
