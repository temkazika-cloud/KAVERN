# Brain → KAVERN migration audit

Audit date: 2026-11-16  
Target branch: `feature/local-llama-runtime`

## Source preservation

The original PocketBrain-AI source snapshot is preserved unchanged under `migration/PocketBrain-AI/`. Its migration manifest records source commit `28a93ed2b423a65d77cdea2c5ba56b2950adc50e` and 14 copied files. The archived snapshot is for reference/recovery; the active Android app at the repository root is the maintained implementation.

## Brain capabilities present in active KAVERN

| Brain capability | Active KAVERN implementation | Status |
|---|---|---|
| Local assistant / model runtime | `BrainEngine.kt` + native llama.cpp runtime | Integrated |
| Persistent conversation and knowledge storage | `BrainDatabase.kt`, SQLite | Integrated |
| Searchable long-term memory | SQLite FTS4 index, memory retrieval and migration of prior conversations | Integrated |
| Explicit memory capture | `Запомни` flow and memory storage | Integrated |
| Task decomposition and specialist agents | `AgentPipeline.kt`, manager/worker/critic stages | Integrated |
| Bounded parallel execution | `TaskScheduler.kt`, dependency checks, max 2 concurrent subtasks in pipeline, bounded retries and cancellation | Integrated |
| Deterministic math and unit conversion | `BrainCore.kt` Math Engine / Unit Engine | Integrated |
| JSON validation | `BrainCore.kt` Data Engine with input-size limits | Integrated |
| Basic source-code structure checks | `BrainCore.kt` Code Engine | Integrated; not a compiler or security sandbox |
| Web research | `WebSearch.kt`, `WikipediaSearch.kt` | Integrated |
| Optional remote model agents | `OnlineAgents.kt` (Gemini, Groq, OpenRouter) | Integrated; opt-in and network-dependent |
| Prompt-injection boundaries | `SafetyPromptRules.kt`, `AgentPromptRules.kt`, remote-agent prompt guards | Integrated |
| User data / API-key protection | Android Keystore-backed encrypted provider keys; explicit memory-sharing preference | Integrated |
| Model/device adaptation | `DeviceRuntimeProfile.kt`, `ModelCatalog.kt`, native adaptive inference | Integrated |

## Not claimed as complete

- Correction-driven learning (user says an answer was wrong, stores the correction, and uses it in future answers) is not confirmed as a complete end-to-end feature by this audit.
- Semantic/vector retrieval is not confirmed; current memory search uses SQLite FTS4 full-text search.
- The Code Engine performs bounded structural checks only. It does not compile, execute, or prove code correct.
- Physical-device performance, sustained thermals, GPU acceleration and large-model quality require measurements on the target device. CI success alone cannot establish these.

## Device and memory targets

The intended devices are POCO F6 and Samsung Galaxy Tab A11+. Keep runtime memory adaptive and conservative. The previously discussed 4 GiB RAM target and 5 GiB hard ceiling are planning limits, not proof that every model will fit; available memory must be checked at runtime. Do not promise that an 8B model will run well solely from parameter count or quantization label.

## Maintenance rule

Continue development in `feature/local-llama-runtime`. Keep `main` untouched until the owner explicitly approves merging PR #1. Before calling a feature complete, add or update tests and verify the Android CI run for the exact branch commit.
