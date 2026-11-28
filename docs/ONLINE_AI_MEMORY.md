# KAVERN AI: online agents, web research and memory

## Online AI providers

Open **ОНЛАЙН-АГЕНТЫ** in the app and configure one or more provider API keys:

- Google Gemini API — OpenAI-compatible endpoint; default model: `gemini-2.5-flash-lite`.
- Groq — OpenAI-compatible endpoint; default model: `openai/gpt-oss-120b` (120B MoE, hosted remotely); model ID can be changed in the provider dialog.
- OpenRouter — free-model router; model ID can be changed in the provider dialog.

The app sends requests to configured providers in parallel (up to three). Provider quotas, available models and free access can change; free tiers are not unlimited. Create keys on the provider's official website. Keys are encrypted with AES-GCM using Android Keystore and are not committed to this repository.

## Multi-source web search

Turn on **ВЕБ-ПОИСК**. KAVERN queries Bing RSS and DuckDuckGo Lite, then supplements results from Wikipedia. Search snippets and provider responses are treated as untrusted evidence and passed to the local or online agents with source URLs.

Search requires internet access. Sites may rate-limit or block automated requests; an unavailable source is skipped.

## Persistent memory

- Every completed conversation is saved in SQLite and indexed for full-text retrieval.
- Existing conversation history is migrated into the memory index on database upgrade.
- Relevant memory is retrieved for later questions and included in local/online agent context.
- Start a message with `Запомни` to save an explicit fact.
- API keys are stored separately from conversation memory.
- Saved memory and the recent conversation context stay on the device by default. Sharing both relevant memory and recent conversation context with online providers is an explicit opt-in in the online-agent settings. User messages and supplied web snippets are still sent to the selected providers when their agents run.

## Large local models

The runtime detects the imported GGUF file size and switches to a conservative context/thread profile for GGUF files of 4 GB or larger. This reduces peak memory pressure; it does not guarantee that a model above 10B parameters will fit or run quickly. POCO F6 is sold with 8 GB or 12 GB RAM configurations. Actual available RAM depends on the configuration and current system load. Prefer a quantized GGUF and start with a short context. Physical-device benchmarks are required before claiming stable 10B+ performance.

## Experimental 14B model

The catalog includes Qwen3-14B IQ2_XS as an optional experimental download. Its file is about 4.7 GB, but 2-bit quantization causes a substantial quality reduction. It is not auto-recommended. The importer checks currently available RAM before downloading/loading; on 8 GB POCO F6 variants it will usually reject the model, while a 12 GB variant may still fail depending on free RAM. The 14B model has not been benchmarked on a physical POCO F6.
