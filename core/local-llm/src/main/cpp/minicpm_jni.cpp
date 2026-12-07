#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <algorithm>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "MiniCpmLlamaJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

struct MiniCpmSession {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    int32_t n_ctx = 2048;
    int32_t n_batch = 512;
    std::vector<llama_token> cached_tokens;
    std::atomic<bool> cancel_requested{false};
};

std::mutex g_error_mutex;
std::string g_last_error;
std::once_flag g_backend_once;

void set_last_error(const std::string & msg) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    g_last_error = msg;
}

void ensure_backend_initialized() {
    std::call_once(g_backend_once, []() {
        llama_backend_init();
        LOGI("llama_backend_init completed");
    });
}

void destroy_session(MiniCpmSession * s) {
    if (!s) return;
    if (s->ctx) {
        llama_free(s->ctx);
        s->ctx = nullptr;
    }
    if (s->model) {
        llama_model_free(s->model);
        s->model = nullptr;
    }
    delete s;
}

// 返回值：1=继续，0=回调主动中止，-1=Java回调抛出异常
int emit_bytes(JNIEnv * env, jobject callback, jmethodID on_bytes, const char * data, size_t len) {
    if (len == 0) return 1;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (!arr) {
        set_last_error("Failed to allocate byte array for token callback");
        return -1;
    }
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(data));
    jboolean keep_going = env->CallBooleanMethod(callback, on_bytes, arr);
    env->DeleteLocalRef(arr);
    if (env->ExceptionCheck()) {
        set_last_error("Token callback threw Java exception");
        LOGE("Java exception thrown inside onTokenBytes callback");
        env->ExceptionClear();
        return -1;
    }
    return (keep_going == JNI_TRUE) ? 1 : 0;
}

size_t find_stop_marker(const std::string & text) {
    const size_t p1 = text.find("<|im_end|>");
    const size_t p2 = text.find("<|endoftext|>");
    if (p1 == std::string::npos) return p2;
    if (p2 == std::string::npos) return p1;
    return std::min(p1, p2);
}

// 检测最近生成的 token 序列是否陷入长度为 1..8 的连续重复周期（>= 5 次），防止小模型复读刷屏
bool has_repetition_loop(const std::vector<llama_token> & tokens) {
    const size_t total = tokens.size();
    for (size_t period = 1; period <= 8; ++period) {
        const size_t need = period * 5;
        if (total < need) continue;
        bool matched = true;
        const size_t start = total - need;
        for (size_t i = 0; i < need - period; ++i) {
            if (tokens[start + i] != tokens[start + i + period]) {
                matched = false;
                break;
            }
        }
        if (matched) return true;
    }
    return false;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeLoadModel(
    JNIEnv * env,
    jobject /* thiz */,
    jstring model_path,
    jint n_ctx,
    jint n_threads
) {
    if (!model_path) {
        set_last_error("Model path is null");
        return 0L;
    }
    ensure_backend_initialized();

    const char * c_path = env->GetStringUTFChars(model_path, nullptr);
    if (!c_path) {
        set_last_error("Failed to decode model path");
        return 0L;
    }
    std::string path(c_path);
    env->ReleaseStringUTFChars(model_path, c_path);

    auto * session = new MiniCpmSession();
    llama_model_params mparams = llama_model_default_params();

    session->model = llama_model_load_from_file(path.c_str(), mparams);
    if (!session->model) {
        set_last_error("Failed to load GGUF model file");
        destroy_session(session);
        return 0L;
    }

    const int32_t safe_ctx = std::max<int32_t>(512, std::min<int32_t>(n_ctx, 16384));
    const int32_t safe_threads = std::max<int32_t>(1, std::min<int32_t>(n_threads, 8));
    const int32_t safe_batch = std::min<int32_t>(512, safe_ctx);
    const int32_t safe_batch_threads = std::max<int32_t>(safe_threads, std::min<int32_t>(6, safe_threads + 2));

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(safe_ctx);
    cparams.n_batch = static_cast<uint32_t>(safe_batch);
    cparams.n_ubatch = static_cast<uint32_t>(safe_batch);
    cparams.n_threads = safe_threads;
    cparams.n_threads_batch = safe_batch_threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;

    session->ctx = llama_init_from_model(session->model, cparams);
    if (!session->ctx) {
        set_last_error("Failed to initialize llama context (insufficient memory)");
        destroy_session(session);
        return 0L;
    }
    session->n_ctx = safe_ctx;
    session->n_batch = safe_batch;
    session->cached_tokens.clear();
    set_last_error("");
    LOGI("Loaded GGUF model (n_ctx=%d, threads=%d, batch_threads=%d, flash_attn=1)", safe_ctx, safe_threads, safe_batch_threads);
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT void JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeUnloadModel(
    JNIEnv * /* env */,
    jobject /* thiz */,
    jlong handle
) {
    if (handle == 0L) return;
    auto * session = reinterpret_cast<MiniCpmSession *>(handle);
    destroy_session(session);
    LOGI("Unloaded GGUF model");
}

JNIEXPORT void JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeCancel(
    JNIEnv * /* env */,
    jobject /* thiz */,
    jlong handle
) {
    if (handle == 0L) return;
    auto * session = reinterpret_cast<MiniCpmSession *>(handle);
    session->cancel_requested.store(true, std::memory_order_release);
}

JNIEXPORT jint JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeGenerate(
    JNIEnv * env,
    jobject /* thiz */,
    jlong handle,
    jstring prompt_jstr,
    jint max_tokens,
    jfloat temperature,
    jfloat top_p,
    jobject callback
) {
    if (handle == 0L || !prompt_jstr || !callback) {
        set_last_error("Invalid generation arguments");
        return -1;
    }
    auto * session = reinterpret_cast<MiniCpmSession *>(handle);
    session->cancel_requested.store(false, std::memory_order_release);

    jclass cb_class = env->GetObjectClass(callback);
    if (!cb_class) {
        set_last_error("Missing callback class");
        return -1;
    }
    jmethodID on_bytes = env->GetMethodID(cb_class, "onTokenBytes", "([B)Z");
    env->DeleteLocalRef(cb_class);
    if (!on_bytes) {
        set_last_error("Missing onTokenBytes([B)Z callback");
        return -1;
    }

    const char * c_prompt = env->GetStringUTFChars(prompt_jstr, nullptr);
    if (!c_prompt) {
        set_last_error("Failed to read prompt string");
        return -1;
    }
    std::string prompt(c_prompt);
    env->ReleaseStringUTFChars(prompt_jstr, c_prompt);

    const llama_vocab * vocab = llama_model_get_vocab(session->model);
    if (!vocab) {
        set_last_error("Model vocabulary unavailable");
        return -1;
    }

    // 1) Tokenize（parse_special=true 以识别 <|im_start|> 等控制标记）
    int32_t n_prompt_est = -llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        nullptr, 0, true, true
    );
    if (n_prompt_est <= 0) {
        set_last_error("Prompt tokenization failed");
        return -1;
    }
    std::vector<llama_token> prompt_tokens(static_cast<size_t>(n_prompt_est));
    int32_t n_prompt = llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        prompt_tokens.data(), n_prompt_est, true, true
    );
    if (n_prompt < 0) {
        set_last_error("Prompt tokenization overflow");
        return -1;
    }
    prompt_tokens.resize(static_cast<size_t>(n_prompt));

    if (n_prompt >= session->n_ctx - 32) {
        set_last_error("Prompt exceeds local context window (" + std::to_string(n_prompt) + "/" + std::to_string(session->n_ctx) + ")");
        return -2; // CONTEXT_EXCEEDED
    }

    // 1.5) 计算 Prefix KV Cache 公共前缀，至少保留最后 1 个 token 重新 decode 以产生采样 logits
    const size_t max_common = std::min(
        session->cached_tokens.size(),
        prompt_tokens.size() > 1 ? prompt_tokens.size() - 1 : static_cast<size_t>(0)
    );
    size_t common_prefix = 0;
    while (common_prefix < max_common && session->cached_tokens[common_prefix] == prompt_tokens[common_prefix]) {
        ++common_prefix;
    }

    llama_memory_t mem = llama_get_memory(session->ctx);
    if (common_prefix > 0) {
        if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(common_prefix), -1)) {
            // 部分混合注意力模型（如 qwen35）不支持局部删除，安全回退至全量重算
            llama_memory_clear(mem, true);
            common_prefix = 0;
        }
    } else {
        llama_memory_clear(mem, true);
    }

    // 2) 分批增量 Prefill（跳过已命中的 Prefix KV Cache）
    for (int32_t offset = static_cast<int32_t>(common_prefix); offset < n_prompt; offset += session->n_batch) {
        if (session->cancel_requested.load(std::memory_order_acquire)) {
            session->cached_tokens.clear();
            return -3; // CANCELLED
        }
        int32_t chunk = std::min<int32_t>(session->n_batch, n_prompt - offset);
        llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, chunk);
        if (llama_decode(session->ctx, batch) != 0) {
            session->cached_tokens.clear();
            set_last_error("llama_decode failed during prompt prefill");
            return -4;
        }
    }

    std::vector<llama_token> new_cached_tokens = prompt_tokens;

    // 3) 配置 Sampler Chain（补齐 top_k + 重复惩罚，抑制 1B 小模型复读退化）
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sparams);
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(sampler, llama_sampler_init_top_p(top_p, 1));
        llama_sampler_chain_add(
            sampler,
            llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.15f, 0.05f, 0.0f)
        );
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    // 4) Autoregressive Decode 循环
    const int32_t max_new = std::max<int32_t>(1, std::min<int32_t>(max_tokens, session->n_ctx - n_prompt));
    int32_t generated = 0;
    std::string accumulated_tail;
    std::vector<llama_token> recent_generated_tokens;
    char piece_buf[256];

    for (int32_t step = 0; step < max_new; ++step) {
        if (session->cancel_requested.load(std::memory_order_acquire)) {
            session->cached_tokens.clear();
            llama_sampler_free(sampler);
            return -3;
        }
        llama_token next_tok = llama_sampler_sample(sampler, session->ctx, -1);
        if (llama_vocab_is_eog(vocab, next_tok)) {
            break;
        }
        recent_generated_tokens.push_back(next_tok);
        if (has_repetition_loop(recent_generated_tokens)) {
            LOGE("Repetition loop detected at step=%d, stopping early", step);
            break;
        }
        // special=true 保证 <function>/<param>/<think> 等 XML/结构标签不被静默吞掉
        int32_t n_bytes = llama_token_to_piece(vocab, next_tok, piece_buf, sizeof(piece_buf), 0, true);
        if (n_bytes < 0) {
            std::vector<char> large_buf(static_cast<size_t>(-n_bytes));
            n_bytes = llama_token_to_piece(vocab, next_tok, large_buf.data(), static_cast<int32_t>(large_buf.size()), 0, true);
            if (n_bytes > 0) {
                accumulated_tail.append(large_buf.data(), static_cast<size_t>(n_bytes));
            }
        } else if (n_bytes > 0) {
            accumulated_tail.append(piece_buf, static_cast<size_t>(n_bytes));
        }

        // 若提前输出文本形式的 <|im_end|> 或 <|endoftext|> 立即终止，不外泄终止标记
        size_t stop_pos = find_stop_marker(accumulated_tail);
        if (stop_pos != std::string::npos) {
            if (stop_pos > 0) {
                int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), stop_pos);
                if (rc < 0) {
                    session->cached_tokens.clear();
                    llama_sampler_free(sampler);
                    return -5;
                }
            }
            accumulated_tail.clear();
            break;
        }
        // 为避免截断跨 token 的 "<|endoftext|>"（13 字节），保留最多 14 字节尾部缓冲
        if (accumulated_tail.size() > 20) {
            size_t flush_len = accumulated_tail.size() - 14;
            int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), flush_len);
            if (rc < 0) {
                session->cached_tokens.clear();
                llama_sampler_free(sampler);
                return -5;
            }
            if (rc == 0) {
                session->cached_tokens.clear();
                llama_sampler_free(sampler);
                return -3;
            }
            accumulated_tail.erase(0, flush_len);
        }

        generated++;
        llama_batch next_batch = llama_batch_get_one(&next_tok, 1);
        if (llama_decode(session->ctx, next_batch) != 0) {
            session->cached_tokens.clear();
            set_last_error("llama_decode failed during token generation");
            llama_sampler_free(sampler);
            return -4;
        }
        new_cached_tokens.push_back(next_tok);
    }

    if (!accumulated_tail.empty()) {
        size_t stop_pos = find_stop_marker(accumulated_tail);
        size_t final_len = (stop_pos != std::string::npos) ? stop_pos : accumulated_tail.size();
        if (final_len > 0) {
            int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), final_len);
            if (rc < 0) {
                session->cached_tokens.clear();
                llama_sampler_free(sampler);
                return -5;
            }
        }
    }

    session->cached_tokens = std::move(new_cached_tokens);
    if (generated == 0) {
        set_last_error("Model emitted EOG immediately (0 tokens, n_prompt=" + std::to_string(n_prompt) + ")");
    }
    llama_sampler_free(sampler);
    return generated;
}

JNIEXPORT jstring JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeGetLastError(
    JNIEnv * env,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    return env->NewStringUTF(g_last_error.c_str());
}

} // extern "C"
