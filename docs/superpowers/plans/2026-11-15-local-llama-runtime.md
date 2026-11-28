# PocketBrain Local llama.cpp Runtime Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add genuine offline GGUF text generation to PocketBrain on Android.

**Architecture:** Build a pinned llama.cpp revision into the native C++ library, expose model load/generate/free through JNI, and add an Android model picker that copies GGUF files to app-private storage. Run all blocking operations on a single background executor.

**Tech Stack:** Kotlin, Android SDK 35, Android NDK, CMake, C++17, llama.cpp C API, SQLite, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-11-15-local-llama-runtime-design.md`

## Global Constraints

- No paid/cloud LLM API.
- ARM64 only for this inference milestone.
- llama.cpp pinned to commit `a956a852c9c8bc1fb07206364838ddef299178c0`.
- Keep generation CPU-only and bounded to at most 256 new tokens.
- Use model-provided chat template where available.
- Never copy partial GGUF data into the active model path.
- Run model loading and generation off the main thread.

## Review Focus

- Empty, missing, non-GGUF and zero-byte model files are rejected.
- Very long prompts do not exceed the configured context.
- Native model load failure returns a readable error without leaking a handle.
- Inference failure frees temporary context, sampler and batch resources.
- Switching models or closing the Activity does not reuse a freed native handle.
- Import and inference do not block the UI thread.

---

### Task 1: Model file validation and tests

**Files:**
- Create: `app/src/main/java/com/pocketbrain/ai/ModelFileRules.kt`
- Create: `app/src/test/java/com/pocketbrain/ai/ModelFileRulesTest.kt`
- Modify: `app/build.gradle.kts`

**Interfaces:**
- Produces `ModelFileRules.validate(file: File): String?`; null means valid, otherwise the result is a user-readable error.

- [x] Write tests for valid GGUF, wrong extension, missing file, empty file and invalid GGUF magic.
- [x] Run unit tests and confirm they fail because `ModelFileRules` is absent.
- [x] Implement the validator.
- [x] Run unit tests and confirm all cases pass.

### Task 2: Native llama.cpp runtime

**Files:**
- Modify: `app/src/main/cpp/CMakeLists.txt`
- Modify: `app/src/main/cpp/native-lib.cpp`
- Modify: `app/build.gradle.kts`

**Interfaces:**
- JNI: `nativeLoadModel(path: String): Long`
- JNI: `nativeGenerate(handle: Long, prompt: String, maxTokens: Int): String`
- JNI: `nativeFreeModel(handle: Long)`

- [x] Pin and fetch the official llama.cpp source in CMake.
- [x] Set Android-safe CMake options and ARM64 ABI.
- [x] Add a native model owner with synchronized generation and RAII cleanup.
- [x] Use `llama_model_chat_template`, `llama_chat_apply_template`, `llama_tokenize`, `llama_batch_ext`, `llama_process`, and a sampler chain.
- [x] Ensure all error paths release temporary inference resources.

### Task 3: Kotlin engine lifecycle

**Files:**
- Modify: `app/src/main/java/com/pocketbrain/ai/BrainEngine.kt`

**Interfaces:**
- `loadModel(path: String)`
- `answer(question: String, externalContext: String? = null, maxTokens: Int = 192): String`
- `close()`

- [x] Replace the placeholder native normalization bridge with model lifecycle methods.
- [x] Keep retrieval fallback behavior when no model is loaded.
- [x] Free the previous native handle when a new model loads.

### Task 4: Android model import and background execution

**Files:**
- Modify: `app/src/main/java/com/pocketbrain/ai/MainActivity.kt`

- [x] Add a Storage Access Framework GGUF picker and a direct HTTPS download for Qwen3 0.6B Q4_0 (~429 MB).
- [x] Copy selected model to a temporary app-private file and atomically rename it.
- [x] Download to a temporary file, verify HTTP length and GGUF magic, then atomically rename.
- [x] Persist selected model path in SharedPreferences.
- [x] Load model and run generation on a single-thread executor.
- [x] Display model loading, ready, error and offline status.
- [x] Restore the previously selected model on startup.
- [x] Shut down executor and close native model safely.
- [x] Add optional Russian/Ukrainian/English Wikipedia retrieval with clickable source links and source context for local inference.

### Task 5: CI and documentation

**Files:**
- Modify: `.github/workflows/android.yml`
- Modify: `README.md`

- [x] Build ARM64 only with the pinned NDK and current required CMake version.
- [ ] Run `testDebugUnitTest` and `assembleDebug` successfully after the Vulkan-header fix.
- [ ] Upload and inspect the debug APK artifact.
- [x] Document model import, memory constraints and the fact that hardware benchmarks are still required.

### Task 6: Verification

- [x] Re-read the main application, JNI, CMake, tests, workflow and documentation changes.
- [ ] Run unit tests and Android debug build successfully in CI.
- [ ] Inspect the successful workflow run and APK artifact.
- [ ] Report device testing as outstanding until the APK is installed and exercised on the Tab A11+ and POCO F6.
