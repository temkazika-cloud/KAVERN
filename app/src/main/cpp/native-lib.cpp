#include <jni.h>
#include <android/log.h>
#include <llama.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <cstdint>
#include <chrono>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace {
struct ModelHandle {
    explicit ModelHandle(llama_model* value) : model(value) {}
    ~ModelHandle() {
        if (cached_context != nullptr) llama_free(cached_context);
        if (model != nullptr) llama_model_free(model);
    }
    llama_model* model;
    llama_context* cached_context = nullptr;
    uint32_t cached_n_ctx = 0;
    uint32_t cached_n_batch = 0;
    uint32_t cached_n_ubatch = 0;
    int32_t cached_threads = 0;
    ggml_type cached_kv_type = GGML_TYPE_F16;
    llama_flash_attn_type cached_flash_attention = LLAMA_FLASH_ATTN_TYPE_DISABLED;
    int32_t gpu_layers = 0;
    std::mutex mutex;
    std::atomic<uint64_t> active_request{0};
    std::atomic<uint64_t> cancelled_request{0};
};

struct GenerationCancelled : std::runtime_error {
    GenerationCancelled() : std::runtime_error("Генерация отменена.") {}
};

struct ActiveRequestGuard {
    explicit ActiveRequestGuard(ModelHandle& value) : handle(value) {}
    ~ActiveRequestGuard() { handle.active_request.store(0, std::memory_order_relaxed); }
    ModelHandle& handle;
};

bool abortGeneration(void* data) {
    auto* handle = static_cast<ModelHandle*>(data);
    const uint64_t active = handle->active_request.load(std::memory_order_relaxed);
    return active != 0 && handle->cancelled_request.load(std::memory_order_relaxed) == active;
}

std::once_flag backend_init_flag;

void throwIllegalState(JNIEnv* env, const std::string& message) {
    jclass error_class = env->FindClass("java/lang/IllegalStateException");
    if (error_class != nullptr) env->ThrowNew(error_class, message.c_str());
}

void appendUtf8(std::string& output, uint32_t codepoint) {
    if (codepoint <= 0x7F) {
        output.push_back(static_cast<char>(codepoint));
    } else if (codepoint <= 0x7FF) {
        output.push_back(static_cast<char>(0xC0 | (codepoint >> 6)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else if (codepoint <= 0xFFFF) {
        output.push_back(static_cast<char>(0xE0 | (codepoint >> 12)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else {
        output.push_back(static_cast<char>(0xF0 | (codepoint >> 18)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    }
}

std::string fromJavaString(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const jsize length = env->GetStringLength(value);
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) return {};

    std::string result;
    result.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t codepoint = chars[i];
        if (codepoint >= 0xD800 && codepoint <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                codepoint = 0x10000 + ((codepoint - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            } else {
                codepoint = 0xFFFD;
            }
        } else if (codepoint >= 0xD800 && codepoint <= 0xDFFF) {
            codepoint = 0xFFFD;
        }
        appendUtf8(result, codepoint);
    }
    env->ReleaseStringChars(value, chars);
    return result;
}

jstring toJavaString(JNIEnv* env, const std::string& value) {
    std::vector<jchar> utf16;
    utf16.reserve(value.size());
    size_t i = 0;
    while (i < value.size()) {
        const uint8_t first = static_cast<uint8_t>(value[i]);
        uint32_t codepoint = 0xFFFD;
        size_t count = 1;
        if (first <= 0x7F) {
            codepoint = first;
        } else if ((first & 0xE0) == 0xC0 && i + 1 < value.size()) {
            codepoint = ((first & 0x1F) << 6) |
                (static_cast<uint8_t>(value[i + 1]) & 0x3F);
            count = 2;
        } else if ((first & 0xF0) == 0xE0 && i + 2 < value.size()) {
            codepoint = ((first & 0x0F) << 12) |
                ((static_cast<uint8_t>(value[i + 1]) & 0x3F) << 6) |
                (static_cast<uint8_t>(value[i + 2]) & 0x3F);
            count = 3;
        } else if ((first & 0xF8) == 0xF0 && i + 3 < value.size()) {
            codepoint = ((first & 0x07) << 18) |
                ((static_cast<uint8_t>(value[i + 1]) & 0x3F) << 12) |
                ((static_cast<uint8_t>(value[i + 2]) & 0x3F) << 6) |
                (static_cast<uint8_t>(value[i + 3]) & 0x3F);
            count = 4;
        }
        i += count;
        if (codepoint > 0x10FFFF || (codepoint >= 0xD800 && codepoint <= 0xDFFF)) {
            codepoint = 0xFFFD;
        }
        if (codepoint <= 0xFFFF) {
            utf16.push_back(static_cast<jchar>(codepoint));
        } else {
            codepoint -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (codepoint >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (codepoint & 0x3FF)));
        }
    }
    // JNI requires a valid pointer even when the UTF-16 length is zero.
    static const jchar empty_string = 0;
    const jchar* data = utf16.empty() ? &empty_string : utf16.data();
    return env->NewString(data, static_cast<jsize>(utf16.size()));
}

std::string makePrompt(const llama_model* model, const std::string& question,
                       const std::string& system_text, int32_t thinking_mode) {
    const char* chat_template = llama_model_chat_template(model, nullptr);
    if (chat_template != nullptr) {
        char description_buffer[256] = {};
        llama_model_desc(model, description_buffer, sizeof(description_buffer));
        std::string model_description(description_buffer);
        std::transform(model_description.begin(), model_description.end(),
                       model_description.begin(), [](unsigned char ch) {
                           return static_cast<char>(std::tolower(ch));
                       });
        std::string user_text = question;
        if (model_description.find("qwen3") != std::string::npos) {
            user_text += thinking_mode > 0 ? "\n/think" : "\n/no_think";
        }
        const llama_chat_message messages[] = {
            {"system", system_text.c_str()},
            {"user", user_text.c_str()}
        };
        const int32_t required = llama_chat_apply_template(
            chat_template, messages, 2, true, nullptr, 0
        );
        if (required > 0 && required < 32768) {
            std::vector<char> buffer(static_cast<size_t>(required) + 1, '\0');
            const int32_t written = llama_chat_apply_template(
                chat_template, messages, 2, true,
                buffer.data(), static_cast<int32_t>(buffer.size())
            );
            if (written > 0 && written <= static_cast<int32_t>(buffer.size())) {
                return std::string(buffer.data(), static_cast<size_t>(written));
            }
        }
    }
    return "System: " + system_text + "\nUser: " + question + "\nAssistant:";
}

bool fillBatch(llama_batch_ext* batch, const llama_token* tokens,
               int32_t token_count, llama_pos start_position) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < token_count; ++i) {
        const int32_t index = llama_batch_ext_add_token(batch, 0, tokens[i]);
        if (index < 0) return false;
        const llama_pos position = start_position + i;
        if (!llama_batch_ext_set_pos(batch, index, &position)) return false;
    }
    return llama_batch_ext_set_output_logits(batch, token_count - 1, true);
}

std::string generateText(ModelHandle& handle, const std::string& system_text,
                         const std::string& question, int32_t requested_tokens,
                         int32_t requested_prompt_limit, int32_t requested_output_limit,
                         int32_t requested_micro_batch, int32_t requested_threads,
                         int32_t thinking_mode, uint64_t request_id) {
    if (question.empty()) throw std::runtime_error("Пустой запрос.");
    if (llama_model_has_encoder(handle.model)) {
        throw std::runtime_error("Эта версия поддерживает только decoder chat-модели.");
    }

    const int32_t prompt_limit = std::clamp(requested_prompt_limit, 256, 1536);
    const int32_t output_limit = std::clamp(requested_output_limit, 32, 256);
    const int32_t max_new_tokens = std::clamp(std::min(requested_tokens, output_limit), 16, 256);
    const std::string prompt = makePrompt(handle.model, question, system_text, thinking_mode);
    const llama_vocab* vocab = llama_model_get_vocab(handle.model);
    if (vocab == nullptr) throw std::runtime_error("Не удалось получить словарь модели.");

    int32_t token_count = -llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        nullptr, 0, true, true
    );
    if (token_count <= 0) throw std::runtime_error("Не удалось токенизировать запрос.");

    std::vector<llama_token> prompt_tokens(static_cast<size_t>(token_count));
    if (llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                       prompt_tokens.data(), token_count, true, true) < 0) {
        throw std::runtime_error("Ошибка токенизации запроса.");
    }

    // Keep the beginning (system/chat template) and the newest tail (latest user
    // message) when the actual tokenizer produces more tokens than the RAM profile.
    if (token_count > prompt_limit) {
        const int32_t prefix_tokens = std::min(96, prompt_limit / 4);
        const int32_t suffix_tokens = prompt_limit - prefix_tokens;
        std::vector<llama_token> bounded_tokens;
        bounded_tokens.reserve(static_cast<size_t>(prompt_limit));
        bounded_tokens.insert(
            bounded_tokens.end(), prompt_tokens.begin(),
            prompt_tokens.begin() + prefix_tokens
        );
        bounded_tokens.insert(
            bounded_tokens.end(), prompt_tokens.end() - suffix_tokens,
            prompt_tokens.end()
        );
        prompt_tokens.swap(bounded_tokens);
        __android_log_print(
            ANDROID_LOG_WARN, "OffForge",
            "Prompt trimmed from %d to %d tokens to fit the RAM profile",
            token_count, prompt_limit
        );
        token_count = prompt_limit;
    }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(token_count + max_new_tokens);
    context_params.n_batch = static_cast<uint32_t>(token_count);
#if defined(__arm__) && !defined(__aarch64__)
    // Smaller physical micro-batches reduce peak scratch memory on 32-bit devices.
    context_params.n_ubatch = static_cast<uint32_t>(std::min(token_count, 96));
#else
    const int32_t preferred_micro_batch = std::clamp(requested_micro_batch, 32, 256);
    context_params.n_ubatch = static_cast<uint32_t>(
        std::min(token_count, preferred_micro_batch)
    );
#endif
    context_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    context_params.type_k = GGML_TYPE_Q8_0;
    context_params.type_v = GGML_TYPE_Q8_0;
    const unsigned int available_threads = std::max(1u, std::thread::hardware_concurrency());
    const int32_t device_thread_limit = std::clamp(requested_threads, 1, 8);
    const int32_t threads = std::min(
        device_thread_limit, static_cast<int32_t>(available_threads)
    );
    context_params.n_threads = threads;
    context_params.n_threads_batch = threads;
    context_params.abort_callback = abortGeneration;
    context_params.abort_callback_data = &handle;

    llama_context* context = nullptr;
    const uint32_t preferred_ubatch = context_params.n_ubatch;
    const uint32_t half_ubatch = std::max(1u, preferred_ubatch / 2u);
    const uint32_t quarter_ubatch = std::max(1u, preferred_ubatch / 4u);
    struct ContextAttempt {
        ggml_type kv_type;
        llama_flash_attn_type flash_attention;
        uint32_t ubatch;
    };
    const std::array<ContextAttempt, 6> context_attempts = {{
        {GGML_TYPE_Q8_0, LLAMA_FLASH_ATTN_TYPE_ENABLED, preferred_ubatch},
        {GGML_TYPE_Q8_0, LLAMA_FLASH_ATTN_TYPE_DISABLED, preferred_ubatch},
        {GGML_TYPE_Q8_0, LLAMA_FLASH_ATTN_TYPE_DISABLED, half_ubatch},
        {GGML_TYPE_F16, LLAMA_FLASH_ATTN_TYPE_ENABLED, half_ubatch},
        {GGML_TYPE_F16, LLAMA_FLASH_ATTN_TYPE_DISABLED, half_ubatch},
        {GGML_TYPE_F16, LLAMA_FLASH_ATTN_TYPE_DISABLED, quarter_ubatch}
    }};

    // Reuse the llama_context between turns when its capacities cover the new request.
    const uint32_t required_context = context_params.n_ctx;
    const uint32_t required_batch = context_params.n_batch;
    const uint32_t required_ubatch = context_params.n_ubatch;
    const bool can_reuse = handle.cached_context != nullptr &&
        handle.cached_n_ctx >= required_context &&
        handle.cached_n_batch >= required_batch &&
        handle.cached_n_ubatch >= required_ubatch &&
        handle.cached_threads == threads;
    if (can_reuse) {
        context = handle.cached_context;
        context_params.n_ctx = handle.cached_n_ctx;
        context_params.n_batch = handle.cached_n_batch;
        context_params.n_ubatch = handle.cached_n_ubatch;
        context_params.type_k = handle.cached_kv_type;
        context_params.type_v = handle.cached_kv_type;
        context_params.flash_attn_type = handle.cached_flash_attention;
        llama_memory_clear(llama_get_memory(context), false);
        __android_log_print(ANDROID_LOG_INFO, "KAVERN",
                            "Reusing llama context: n_ctx=%u, ubatch=%u, threads=%d",
                            handle.cached_n_ctx, handle.cached_n_ubatch, threads);
    } else {
        if (handle.cached_context != nullptr) {
            llama_free(handle.cached_context);
            handle.cached_context = nullptr;
        }
        for (const ContextAttempt& attempt : context_attempts) {
            context_params.type_k = attempt.kv_type;
            context_params.type_v = attempt.kv_type;
            context_params.flash_attn_type = attempt.flash_attention;
            context_params.n_ubatch = attempt.ubatch;
            context = llama_init_from_model(handle.model, context_params);
            if (context != nullptr) break;
        }
        if (context == nullptr) {
            throw std::runtime_error("Не удалось создать контекст даже после уменьшения micro-batch и резервных настроек KV cache. Возможно, модели не хватает памяти.");
        }
        handle.cached_context = context;
        handle.cached_n_ctx = context_params.n_ctx;
        handle.cached_n_batch = context_params.n_batch;
        handle.cached_n_ubatch = context_params.n_ubatch;
        handle.cached_threads = threads;
        handle.cached_kv_type = context_params.type_k;
        handle.cached_flash_attention = context_params.flash_attn_type;
        __android_log_print(
            ANDROID_LOG_INFO, "KAVERN",
            "Context created: KV=%s, FlashAttention=%s, ubatch=%u, threads=%d",
            context_params.type_k == GGML_TYPE_Q8_0 ? "Q8_0" : "F16",
            context_params.flash_attn_type == LLAMA_FLASH_ATTN_TYPE_ENABLED ? "ON" : "OFF",
            context_params.n_ubatch, threads
        );
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
        llama_sampler_chain_init(sampler_params), &llama_sampler_free
    );
    if (!sampler) throw std::runtime_error("Не удалось создать sampler.");
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(20));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.80f, 1));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.70f));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch(
        llama_batch_ext_init(context), &llama_batch_ext_free
    );
    if (!batch) throw std::runtime_error("Не удалось выделить batch.");
    if (!fillBatch(batch.get(), prompt_tokens.data(), token_count, 0)) {
        throw std::runtime_error("Не удалось подготовить prompt batch.");
    }

    std::string output;
    handle.active_request.store(request_id, std::memory_order_relaxed);
    ActiveRequestGuard active_guard(handle);
    if (handle.cancelled_request.load(std::memory_order_relaxed) == request_id) {
        handle.active_request.store(0, std::memory_order_relaxed);
        throw GenerationCancelled();
    }
    int32_t current_batch_tokens = token_count;
    int32_t generated_tokens = 0;
    double prompt_eval_ms = 0.0;
    double decode_ms = 0.0;
    bool first_decode = true;
    const auto generation_started = std::chrono::steady_clock::now();
    llama_pos current_position = 0;
    for (int32_t generated = 0; generated < max_new_tokens; ++generated) {
        const auto process_started = std::chrono::steady_clock::now();
        if (llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
            if (handle.cancelled_request.load(std::memory_order_relaxed) == request_id) {
                handle.active_request.store(0, std::memory_order_relaxed);
                throw GenerationCancelled();
            }
            handle.active_request.store(0, std::memory_order_relaxed);
            throw std::runtime_error("Ошибка вычисления llama.cpp.");
        }
        const auto process_finished = std::chrono::steady_clock::now();
        const double process_ms = std::chrono::duration<double, std::milli>(
            process_finished - process_started
        ).count();
        if (first_decode) {
            prompt_eval_ms = process_ms;
            first_decode = false;
        } else {
            decode_ms += process_ms;
        }
        current_position += current_batch_tokens;
        const llama_token next_token = llama_sampler_sample(sampler.get(), context, -1);
        if (llama_vocab_is_eog(vocab, next_token)) break;

        char small_buffer[256];
        int32_t piece_size = llama_token_to_piece(
            vocab, next_token, small_buffer, static_cast<int32_t>(sizeof(small_buffer)), 0, true
        );
        if (piece_size < 0) {
            std::vector<char> large_buffer(static_cast<size_t>(-piece_size));
            piece_size = llama_token_to_piece(vocab, next_token, large_buffer.data(),
                                              static_cast<int32_t>(large_buffer.size()), 0, true);
            if (piece_size < 0) throw std::runtime_error("Не удалось декодировать токен.");
            output.append(large_buffer.data(), static_cast<size_t>(piece_size));
        } else if (piece_size > 0) {
            output.append(small_buffer, static_cast<size_t>(piece_size));
        }

        ++generated_tokens;
        if (generated + 1 < max_new_tokens) {
            if (!fillBatch(batch.get(), &next_token, 1, current_position)) {
                throw std::runtime_error("Не удалось подготовить следующий токен.");
            }
            current_batch_tokens = 1;
        }
    }
    handle.active_request.store(0, std::memory_order_relaxed);
    if (handle.cancelled_request.load(std::memory_order_relaxed) == request_id) {
        throw GenerationCancelled();
    }
    const double total_ms = std::chrono::duration<double, std::milli>(
        std::chrono::steady_clock::now() - generation_started
    ).count();
    const double decode_seconds = decode_ms / 1000.0;
    const double tokens_per_second = decode_seconds > 0.0
        ? static_cast<double>(std::max(0, generated_tokens - 1)) / decode_seconds
        : 0.0;
    __android_log_print(
        ANDROID_LOG_INFO, "OffForge",
        "Inference stats: prompt=%d tokens, output=%d tokens, prompt_eval=%.1f ms, decode=%.1f ms, tok/s=%.2f, total=%.1f ms",
        token_count, generated_tokens, prompt_eval_ms, decode_ms, tokens_per_second, total_ms
    );
    return output;
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeLoadModel(JNIEnv* env, jobject, jstring model_path, jint requested_gpu_layers) {
    const std::string path = fromJavaString(env, model_path);
    if (path.empty()) {
        throwIllegalState(env, "Не указан путь к GGUF-модели.");
        return 0;
    }
    std::call_once(backend_init_flag, []() { llama_backend_init(); });
    try {
        const int32_t gpu_layers = llama_supports_gpu_offload()
            ? std::clamp(static_cast<int32_t>(requested_gpu_layers), 0, 128)
            : 0;
        // Try progressively smaller GPU allocations before falling back to CPU.
        // This keeps partial layer offload available on devices with limited VRAM.
        const int32_t capped_gpu_layers = std::min(gpu_layers, 24);
        const std::array<int32_t, 5> candidates = {
            capped_gpu_layers,
            capped_gpu_layers * 3 / 4,
            capped_gpu_layers / 2,
            capped_gpu_layers / 4,
            0
        };
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            nullptr, &llama_model_free
        );
        int32_t loaded_gpu_layers = 0;
        std::vector<int32_t> attempted;
        for (const int32_t candidate : candidates) {
            if (std::find(attempted.begin(), attempted.end(), candidate) != attempted.end()) {
                continue;
            }
            attempted.push_back(candidate);
            llama_model_params params = llama_model_default_params();
            params.load_mode = LLAMA_LOAD_MODE_MMAP;
            params.n_gpu_layers = candidate;
            model.reset(llama_model_load_from_file(path.c_str(), params));
            if (model) {
                loaded_gpu_layers = candidate;
                break;
            }
        }
        if (!model) {
            throw std::runtime_error("Не удалось загрузить GGUF. Проверь файл и свободную память.");
        }
        __android_log_print(
            ANDROID_LOG_INFO, "OffForge",
            "GGUF loaded with mmap; GPU layers=%d", loaded_gpu_layers
        );
        auto handle = std::make_unique<ModelHandle>(model.get());
        handle->gpu_layers = loaded_gpu_layers;
        model.release();
        return reinterpret_cast<jlong>(handle.release());
    } catch (const std::exception& error) {
        throwIllegalState(env, error.what());
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeGenerate(
    JNIEnv* env, jobject, jlong native_handle, jstring system_prompt, jstring question,
    jint max_tokens, jint max_prompt_tokens, jint max_output_tokens, jint requested_micro_batch,
    jint requested_threads, jint thinking_mode, jlong request_id) {
    auto* handle = reinterpret_cast<ModelHandle*>(native_handle);
    if (handle == nullptr || handle->model == nullptr) {
        throwIllegalState(env, "Сначала загрузи GGUF-модель.");
        return nullptr;
    }
    try {
        std::lock_guard<std::mutex> guard(handle->mutex);
        const std::string system_text = fromJavaString(env, system_prompt);
        const std::string prompt = fromJavaString(env, question);
        const std::string answer = generateText(
            *handle, system_text, prompt, max_tokens, max_prompt_tokens,
            max_output_tokens, requested_micro_batch, requested_threads,
            thinking_mode, static_cast<uint64_t>(request_id)
        );
        return toJavaString(env, answer);
    } catch (const GenerationCancelled& error) {
        jclass cancellation = env->FindClass("java/util/concurrent/CancellationException");
        if (cancellation != nullptr) env->ThrowNew(cancellation, error.what());
        return nullptr;
    } catch (const std::exception& error) {
        throwIllegalState(env, error.what());
        return nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeModelUsesGpu(JNIEnv*, jobject, jlong native_handle) {
    auto* handle = reinterpret_cast<ModelHandle*>(native_handle);
    return handle != nullptr && handle->gpu_layers > 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeFreeModel(JNIEnv*, jobject, jlong native_handle) {
    auto* handle = reinterpret_cast<ModelHandle*>(native_handle);
    if (handle != nullptr) {
        std::unique_lock<std::mutex> lock(handle->mutex);
        lock.unlock();
        delete handle;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_pocketbrain_ai_BrainEngine_nativeCancel(JNIEnv*, jobject, jlong native_handle, jlong request_id) {
    auto* handle = reinterpret_cast<ModelHandle*>(native_handle);
    if (handle != nullptr && request_id > 0) {
        handle->cancelled_request.store(static_cast<uint64_t>(request_id), std::memory_order_relaxed);
    }
}
