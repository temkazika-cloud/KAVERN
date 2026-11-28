# Local llama.cpp Runtime Design

**Date:** 2026-11-15

## Intent

Turn PocketBrain's existing Android shell into an offline text-generation app by running a user-selected GGUF model locally on the device. Keep all inference on-device and do not add a paid/cloud LLM dependency.

## Goals

- Compile a pinned upstream llama.cpp revision into the Android native library.
- Load and retain one local GGUF model in native memory.
- Generate text from the model through JNI using the model's embedded chat template when available.
- Let the user select a GGUF file through Android's Storage Access Framework or download the recommended Qwen3 0.6B Q4_0 GGUF over HTTPS; copy it into app-private storage before native loading.
- Keep model loading and generation off the UI thread.
- Free native resources when switching models or destroying the engine.
- Default to conservative CPU inference, bounded context and bounded output tokens.
- Build ARM64 Android APKs in GitHub Actions.

## Non-goals for this milestone

- General-purpose web search and automatic fact ingestion. This milestone includes opt-in Wikipedia lookup only.
- A 1,000-entry curated corpus.
- Fine-tuning or changing model weights on-device.
- GPU/Vulkan/Qualcomm acceleration before a reliable CPU baseline exists.
- Bundling model weights inside the APK.
- Multi-model concurrency or streaming token-by-token UI.

## Constraints

- Android Kotlin app with C++17 JNI and CMake.
- Use official llama.cpp public C API from a pinned upstream commit.
- Android NDK cross-compilation must disable host-native CPU tuning and unsupported optional backends. Minimum Android API is 28; target ABI is ARM64.
- Only ARM64 is targeted for the first inference milestone; both named target devices are ARM64 Android devices.
- Model memory is device-dependent. Keep context and generation bounded; do not promise a particular model fits until measured on hardware.
- A missing/invalid model must produce a clear UI error, not a crash.
- Never send prompts or chat history to a remote LLM.

## Approaches considered

1. **Direct C++ integration through llama.cpp C API (chosen):** one native library, no extra wrapper runtime, exact control over model/context lifecycle. Trade-off: JNI and CMake integration require careful maintenance against upstream API changes.
2. **Java/Kotlin llama.cpp wrapper:** less JNI code, but adds another wrapper's release cadence and dependencies.
3. **Remote inference:** simpler device requirements but violates the offline-first and no-cloud-LLM requirements.

## Architecture

- `ModelFileRules.kt`: pure Kotlin validation for imported model files.
- `BrainEngine.kt`: owns the model path/handle and exposes load, generate and close operations.
- `native-lib.cpp`: owns llama backend/model/context/sampler lifecycle and generation.
- `MainActivity.kt`: model picker, background import/load/generate operations, opt-in Wikipedia search toggle, clickable source links, status and chat UI.
- `WikipediaSearch.kt`: MediaWiki search/extract API client.
- `CMakeLists.txt`: fetches a fixed llama.cpp commit and links the llama target.
- Unit tests cover model file validation and boundary cases.
- CI runs unit tests and builds a debug APK.

## Safety and failure behavior

- Accept only non-empty `.gguf` files.
- Copy to a temporary file, then rename only after successful copy; never replace the currently selected model with a partial download/copy.
- Reject prompt/context overflow and clamp generated tokens.
- Synchronize access to each native model handle.
- Free context, sampler and batch on every generation path; free the model on replacement/close.
- Show actionable errors for copy, load and inference failures.

## Later milestones

1. Add verified direct model downloads with resumable transfer, checksum validation, progress and cancellation.
2. Add opt-in online retrieval with source URLs and a review queue before persistent ingestion.
3. Expand the curated knowledge corpus with provenance and duplicate/contradiction checks.
4. Benchmark RAM, load time, prompt processing and tokens/second on both target devices before changing defaults.
