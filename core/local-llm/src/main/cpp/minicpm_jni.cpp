#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include "stream_boundary.h"
#include <algorithm>
#include <cstring>
#include <exception>
#include <fstream>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "llama.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"

#define LOG_TAG "MiniCpmLlamaJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

struct MiniCpmSession {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    ggml_threadpool * threadpool = nullptr;
    int32_t n_ctx = 2048;
    int32_t n_batch = 512;
    int32_t cpu_limit = 0;
    std::string backend_info;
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

bool ensure_backend_initialized() {
    static std::atomic<bool> initialized{false};
    std::call_once(g_backend_once, []() {
        try {
            llama_backend_init();
            initialized.store(true, std::memory_order_release);
            LOGI("llama_backend_init completed");
        } catch (const std::exception & e) {
            set_last_error(std::string("Backend init failed: ") + e.what());
            LOGE("llama_backend_init exception: %s", e.what());
        } catch (...) {
            set_last_error("Backend init failed with unknown exception");
            LOGE("llama_backend_init unknown exception");
        }
    });
    return initialized.load(std::memory_order_acquire);
}

struct SamplerGuard {
    llama_sampler * ptr = nullptr;
    ~SamplerGuard() {
        if (ptr) {
            llama_sampler_free(ptr);
            ptr = nullptr;
        }
    }
};

void destroy_session(MiniCpmSession * s) {
    if (!s) return;
    if (s->ctx) {
        llama_detach_threadpool(s->ctx);
        llama_free(s->ctx);
        s->ctx = nullptr;
    }
    if (s->threadpool) {
        ggml_threadpool_free(s->threadpool);
        s->threadpool = nullptr;
    }
    if (s->model) {
        llama_model_free(s->model);
        s->model = nullptr;
    }
    delete s;
}

// 探测 Android 异构芯片中最高频的大核/超大核 CPU 索引（避开 A520 等小核拖慢屏障同步）
std::vector<int> detect_big_cores() {
    struct CoreFreq {
        int cpu_id;
        long max_freq;
    };
    std::vector<CoreFreq> cores;
    long min_freq = -1;
    long max_freq = -1;

    for (int cpu = 0; cpu < 16; ++cpu) {
        std::string online_path = "/sys/devices/system/cpu/cpu" + std::to_string(cpu) + "/online";
        std::ifstream online_file(online_path);
        if (online_file.is_open()) {
            int online_val = 1;
            online_file >> online_val;
            if (online_val == 0) continue;
        }
        std::string freq_path = "/sys/devices/system/cpu/cpu" + std::to_string(cpu) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream freq_file(freq_path);
        if (!freq_file.is_open()) continue;
        long freq = 0;
        freq_file >> freq;
        if (freq <= 0) continue;
        cores.push_back({cpu, freq});
        if (min_freq < 0 || freq < min_freq) min_freq = freq;
        if (max_freq < 0 || freq > max_freq) max_freq = freq;
    }

    if (cores.empty()) return {};

    std::sort(cores.begin(), cores.end(), [](const CoreFreq & a, const CoreFreq & b) {
        if (a.max_freq != b.max_freq) return a.max_freq > b.max_freq;
        return a.cpu_id < b.cpu_id;
    });

    std::vector<int> big_cores;
    if (max_freq > min_freq) {
        const long threshold = min_freq + (max_freq - min_freq) / 10;
        for (const auto & c : cores) {
            if (c.max_freq > threshold) {
                big_cores.push_back(c.cpu_id);
            }
        }
        if (big_cores.size() < 2) {
            big_cores.clear();
            const size_t limit = std::min<size_t>(cores.size(), 4);
            for (size_t i = 0; i < limit; ++i) {
                big_cores.push_back(cores[i].cpu_id);
            }
        }
    } else {
        for (const auto & c : cores) {
            big_cores.push_back(c.cpu_id);
        }
    }
    return big_cores;
}

ggml_threadpool * create_big_core_threadpool(
    const std::vector<int> & big_cores,
    int32_t n_threads,
    uint32_t poll_level,
    enum ggml_sched_priority prio
) {
    struct ggml_threadpool_params tpp = ggml_threadpool_params_default(n_threads);
    tpp.prio = prio;
    tpp.poll = poll_level;
    // 默认以暂停态创建，仅在推理执行时唤醒，空闲时 0 功耗防后台被系统查杀
    tpp.paused = true;
    if (!big_cores.empty()) {
        std::memset(tpp.cpumask, 0, sizeof(tpp.cpumask));
        for (int cpu_id : big_cores) {
            if (cpu_id >= 0 && cpu_id < GGML_MAX_N_THREADS) {
                tpp.cpumask[cpu_id] = true;
            }
        }
        // 允许全部线程自由调度至整组大核集群，避免单核硬绑引发 cpuset 节流
        tpp.strict_cpu = false;
    }
    return ggml_threadpool_new(&tpp);
}

struct ThreadpoolPauseGuard {
    ggml_threadpool * pool = nullptr;
    ~ThreadpoolPauseGuard() {
        if (pool) {
            ggml_threadpool_pause(pool);
        }
    }
};

// 加载期执行 1-token 冒烟 decode 并清理记忆，提前拦截驱动/KV/线程池不兼容并在加载阶段完成降级
bool probe_context_decode(llama_model * model, llama_context * ctx, ggml_threadpool * pool) {
    if (!model || !ctx) return false;
    const llama_vocab * vocab = llama_model_get_vocab(model);
    if (!vocab) return false;
    llama_token tok = llama_vocab_bos(vocab);
    if (tok == LLAMA_TOKEN_NULL || tok < 0) {
        tok = 0;
    }
    try {
        ThreadpoolPauseGuard pause_guard{pool};
        llama_memory_t mem = llama_get_memory(ctx);
        if (mem) {
            llama_memory_clear(mem, true);
        }
        llama_batch batch = llama_batch_get_one(&tok, 1);
        const int32_t rc = llama_decode(ctx, batch);
        if (mem) {
            llama_memory_clear(mem, true);
        }
        return rc == 0;
    } catch (const std::exception & e) {
        LOGE("probe_context_decode exception: %s", e.what());
        return false;
    } catch (...) {
        LOGE("probe_context_decode unknown exception");
        return false;
    }
}

std::string shorten_gpu_name(const std::string & raw) {
    if (raw.empty()) return "Vulkan";
    if (raw.find("Adreno") != std::string::npos) {
        size_t pos = raw.find("Adreno");
        std::string sub = raw.substr(pos);
        if (sub.size() > 22) sub.resize(22);
        return sub;
    }
    return raw.size() > 22 ? raw.substr(0, 22) : raw;
}

// 返回值：1=继续，0=回调主动中止，-1=Java回调抛出异常
int emit_bytes(JNIEnv * env, jobject callback, jmethodID on_bytes, const char * data, size_t len) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (!arr) {
        set_last_error("Failed to allocate byte array for token callback");
        return -1;
    }
    if (len > 0) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(data));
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
    jint n_threads,
    jboolean use_gpu,
    jint gpu_layers
) {
    if (!model_path) {
        set_last_error("Model path is null");
        return 0L;
    }
    if (!ensure_backend_initialized()) {
        return 0L;
    }

    const char * c_path = env->GetStringUTFChars(model_path, nullptr);
    if (!c_path) {
        set_last_error("Failed to decode model path");
        return 0L;
    }
    std::string path(c_path);
    env->ReleaseStringUTFChars(model_path, c_path);

    MiniCpmSession * session = nullptr;
    try {
        const int32_t safe_ctx = std::max<int32_t>(512, std::min<int32_t>(n_ctx, 16384));
        const int32_t safe_batch = std::min<int32_t>(512, safe_ctx);
        const std::vector<int> big_cores = detect_big_cores();
        const int32_t big_count = static_cast<int32_t>(big_cores.size());
        const int32_t cpu_threads = (big_count >= 2)
            ? std::min<int32_t>(big_count, 6)
            : std::max<int32_t>(2, std::min<int32_t>(n_threads, 6));

        bool has_gpu = false;
        std::string gpu_desc;
        const size_t dev_count = ggml_backend_dev_count();
        for (size_t i = 0; i < dev_count; ++i) {
            ggml_backend_dev_t dev = ggml_backend_dev_get(i);
            if (dev && ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_GPU) {
                has_gpu = true;
                const char * desc = ggml_backend_dev_description(dev);
                if (desc) gpu_desc = desc;
                break;
            }
        }

        auto try_init_ctx = [&](llama_model * model, int32_t dec_t, int32_t bat_t, bool q8_kv, bool allow_gpu_offload) -> llama_context * {
            llama_context_params cparams = llama_context_default_params();
            cparams.n_ctx = static_cast<uint32_t>(safe_ctx);
            cparams.n_batch = static_cast<uint32_t>(safe_batch);
            cparams.n_ubatch = static_cast<uint32_t>(safe_batch);
            cparams.n_threads = dec_t;
            cparams.n_threads_batch = bat_t;
            cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
            cparams.type_k = q8_kv ? GGML_TYPE_Q8_0 : GGML_TYPE_F16;
            cparams.type_v = q8_kv ? GGML_TYPE_Q8_0 : GGML_TYPE_F16;
            cparams.offload_kqv = allow_gpu_offload;
            cparams.op_offload = allow_gpu_offload;
            return llama_init_from_model(model, cparams);
        };

        session = new MiniCpmSession();
        bool using_gpu = false;
        bool using_q8_kv = false;
        const bool want_gpu = (use_gpu == JNI_TRUE) && llama_supports_gpu_offload() && has_gpu;

        if (want_gpu) {
            try {
                llama_model_params mparams = llama_model_default_params();
                mparams.n_gpu_layers = gpu_layers > 0 ? gpu_layers : 99;
                session->model = llama_model_load_from_file(path.c_str(), mparams);
                if (session->model) {
                    const int32_t aux_threads = std::min<int32_t>(std::max<int32_t>(big_count, 2), 4);
                    // GPU 模式固定使用 F16 KV Cache，并立即执行 1-token 自检，异常时无缝降级 CPU
                    session->ctx = try_init_ctx(session->model, aux_threads, aux_threads, false, true);
                    if (session->ctx && probe_context_decode(session->model, session->ctx, nullptr)) {
                        using_gpu = true;
                        using_q8_kv = false;
                    }
                }
            } catch (const std::exception & e) {
                LOGE("Vulkan GPU threw C++ exception (%s), falling back to CPU", e.what());
                using_gpu = false;
            } catch (...) {
                LOGE("Vulkan GPU threw unknown C++ exception, falling back to CPU");
                using_gpu = false;
            }
            if (!using_gpu) {
                LOGE("Vulkan GPU initialization or probe failed, seamlessly falling back to CPU");
                if (session->ctx) {
                    llama_free(session->ctx);
                    session->ctx = nullptr;
                }
                if (session->model) {
                    llama_model_free(session->model);
                    session->model = nullptr;
                }
            }
        }

        if (!using_gpu) {
            static ggml_backend_dev_t kCpuOnlyDevices[] = { nullptr };
            llama_model_params mparams = llama_model_default_params();
            // 纯 CPU 模式显式清空设备列表并关闭 GPU 算子卸载，避免 llama.cpp 绑定 Vulkan 设备
            mparams.devices = kCpuOnlyDevices;
            mparams.n_gpu_layers = 0;
            session->model = llama_model_load_from_file(path.c_str(), mparams);
            if (!session->model) {
                set_last_error("Failed to load GGUF model file");
                destroy_session(session);
                return 0L;
            }
            session->ctx = try_init_ctx(session->model, cpu_threads, cpu_threads, true, false);
            if (session->ctx && probe_context_decode(session->model, session->ctx, nullptr)) {
                using_q8_kv = true;
            } else {
                if (session->ctx) {
                    llama_free(session->ctx);
                    session->ctx = nullptr;
                }
                session->ctx = try_init_ctx(session->model, cpu_threads, cpu_threads, false, false);
                if (session->ctx && probe_context_decode(session->model, session->ctx, nullptr)) {
                    using_q8_kv = false;
                } else if (session->ctx) {
                    llama_free(session->ctx);
                    session->ctx = nullptr;
                }
            }
            if (!session->ctx) {
                set_last_error("Failed to initialize or verify llama context (CPU Q8/F16)");
                destroy_session(session);
                return 0L;
            }
        }

        const int32_t pool_threads = using_gpu
            ? std::min<int32_t>(std::max<int32_t>(big_count, 2), 4)
            : cpu_threads;
        const uint32_t poll_level = 50u;
        session->threadpool = create_big_core_threadpool(
            big_cores,
            pool_threads,
            poll_level,
            GGML_SCHED_PRIO_NORMAL
        );
        if (session->threadpool) {
            llama_attach_threadpool(session->ctx, session->threadpool, session->threadpool);
            if (!probe_context_decode(session->model, session->ctx, session->threadpool)) {
                LOGE("Custom threadpool probe failed, falling back to default thread scheduling");
                llama_detach_threadpool(session->ctx);
                ggml_threadpool_free(session->threadpool);
                session->threadpool = nullptr;
            }
        }

#ifdef GGML_USE_CPU_KLEIDIAI
        const bool has_kleidiai = true;
#else
        const bool has_kleidiai = false;
#endif
        if (using_gpu) {
            session->backend_info = "Vulkan GPU (" + shorten_gpu_name(gpu_desc) + ")";
            if (gpu_layers > 0) session->backend_info += " · " + std::to_string(gpu_layers) + " 层";
        } else {
            session->backend_info = "CPU " + std::to_string(cpu_threads) +
                (big_count >= 2 ? "大核" : "线程") +
                (has_kleidiai ? "·KleidiAI" : "");
        }
        if (using_q8_kv) {
            session->backend_info += "·Q8 KV";
        }

        session->cpu_limit = using_gpu ? 0 : cpu_threads;
        session->n_ctx = safe_ctx;
        session->n_batch = safe_batch;
        session->cached_tokens.clear();
        set_last_error("");
        LOGI(
            "Loaded GGUF model (%s, n_ctx=%d, big_cores=%d, pool_threads=%d)",
            session->backend_info.c_str(),
            safe_ctx,
            big_count,
            pool_threads
        );
        return reinterpret_cast<jlong>(session);
    } catch (const std::exception & e) {
        LOGE("nativeLoadModel caught C++ exception: %s", e.what());
        set_last_error(std::string("Native load exception: ") + e.what());
        destroy_session(session);
        return 0L;
    } catch (...) {
        LOGE("nativeLoadModel caught unknown C++ exception");
        set_last_error("Native load failed with unknown C++ exception");
        destroy_session(session);
        return 0L;
    }
}

JNIEXPORT jstring JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeGetBackendInfo(
    JNIEnv * env,
    jobject /* thiz */,
    jlong handle
) {
    if (handle == 0L) {
        return env->NewStringUTF("");
    }
    try {
        auto * session = reinterpret_cast<MiniCpmSession *>(handle);
        return env->NewStringUTF(session->backend_info.c_str());
    } catch (...) {
        return env->NewStringUTF("");
    }
}

JNIEXPORT void JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeUnloadModel(
    JNIEnv * /* env */,
    jobject /* thiz */,
    jlong handle
) {
    if (handle == 0L) return;
    try {
        auto * session = reinterpret_cast<MiniCpmSession *>(handle);
        destroy_session(session);
        LOGI("Unloaded GGUF model");
    } catch (const std::exception & e) {
        LOGE("nativeUnloadModel caught C++ exception: %s", e.what());
    } catch (...) {
        LOGE("nativeUnloadModel caught unknown C++ exception");
    }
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

// Called only under the engine mutex. The batch thread budget stays independent
// of decode. A zero request queries the pool limit without changing it.
JNIEXPORT jint JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeThreads(
    JNIEnv *, jobject, jlong handle, jint requested
) {
    auto * s = reinterpret_cast<MiniCpmSession *>(handle);
    if (!s || !s->ctx || s->cpu_limit < 2) return 0;
    if (requested >= 2 && requested <= s->cpu_limit) {
        llama_set_n_threads(s->ctx, requested, s->cpu_limit);
    }
    return s->cpu_limit;
}

// One synthetic decode per JNI call lets a foreground turn preempt calibration.
// Restore exactly the previous prefix after each sample, including on errors.
JNIEXPORT jlong JNICALL
Java_com_aqaraassistant_localllm_NativeLlamaEngine_nativeSample(
    JNIEnv *, jobject, jlong handle
) {
    auto * s = reinterpret_cast<MiniCpmSession *>(handle);
    if (!s || !s->ctx || s->cpu_limit < 2 || s->cached_tokens.empty()) return 0;
    const auto pos = static_cast<llama_pos>(s->cached_tokens.size());
    if (pos >= s->n_ctx - 1) return 0;
    ThreadpoolPauseGuard pause{s->threadpool};
    auto mem = llama_get_memory(s->ctx);
    if (!mem) return 0;
    try {
        llama_token token = s->cached_tokens.back();
        auto batch = llama_batch_get_one(&token, 1);
        llama_synchronize(s->ctx);
        const auto start = std::chrono::steady_clock::now();
        const auto status = llama_decode(s->ctx, batch);
        llama_synchronize(s->ctx);
        const auto elapsed = std::chrono::steady_clock::now() - start;
        if (status == 0 && llama_memory_seq_rm(mem, 0, pos, -1)) {
            return std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count();
        }
    } catch (...) {
        LOGE("CPU calibration interrupted");
    }
    s->cached_tokens.clear();
    llama_memory_clear(mem, true);
    return 0;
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

    try {
        ThreadpoolPauseGuard pause_guard{session->threadpool};
        // Poll Kotlin cancellation even before a visible token is emitted (including warmup).
        auto check_cancel = [&]() -> int {
            if (session->cancel_requested.load(std::memory_order_acquire)) return -3;
            const int rc = emit_bytes(env, callback, on_bytes, nullptr, 0);
            return rc < 0 ? -5 : (rc == 0 ? -3 : 0);
        };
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

        const bool warmup_only = (max_tokens <= 0);
        // 1.5) 计算 Prefix KV Cache 公共前缀；非预热模式至少保留最后 1 个 token 重新 decode 以产生 logits
        const size_t min_tail_keep = warmup_only ? 0 : 1;
        const size_t max_common = std::min(
            session->cached_tokens.size(),
            prompt_tokens.size() > min_tail_keep ? prompt_tokens.size() - min_tail_keep : static_cast<size_t>(0)
        );
        size_t common_prefix = 0;
        while (common_prefix < max_common && session->cached_tokens[common_prefix] == prompt_tokens[common_prefix]) {
            ++common_prefix;
        }

        llama_memory_t mem = llama_get_memory(session->ctx);
        if (common_prefix > 0) {
            if (common_prefix < session->cached_tokens.size()) {
                if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(common_prefix), -1)) {
                    // 部分混合注意力模型（如 qwen35）仅在严格前缀追加时免清缓存，回退至全量重算
                    llama_memory_clear(mem, true);
                    common_prefix = 0;
                }
            }
            // common_prefix == cached_tokens.size() 时直接追加增量 Prefill，无需 seq_rm
        } else {
            llama_memory_clear(mem, true);
        }

        // 2) 分批增量 Prefill（跳过已命中的 Prefix KV Cache）
        for (int32_t offset = static_cast<int32_t>(common_prefix); offset < n_prompt; offset += session->n_batch) {
            if (const int rc = check_cancel(); rc != 0) {
                session->cached_tokens.clear();
                return rc;
            }
            int32_t chunk = std::min<int32_t>(session->n_batch, n_prompt - offset);
            llama_batch batch = llama_batch_get_one(prompt_tokens.data() + offset, chunk);
            if (llama_decode(session->ctx, batch) != 0) {
                session->cached_tokens.clear();
                set_last_error("llama_decode failed during prompt prefill");
                return -4;
            }
        }

        if (const int rc = check_cancel(); rc != 0) {
            session->cached_tokens.clear();
            return rc;
        }
        if (warmup_only) {
            session->cached_tokens = std::move(prompt_tokens);
            set_last_error("");
            return 0;
        }

        std::vector<llama_token> new_cached_tokens = prompt_tokens;

        // 3) 配置 Sampler Chain（补齐 top_k + 重复惩罚，抑制 1B 小模型复读退化；RAII 确保异常安全释放）
        auto sparams = llama_sampler_chain_default_params();
        SamplerGuard sampler_guard{llama_sampler_chain_init(sparams)};
        llama_sampler * sampler = sampler_guard.ptr;
        if (!sampler) {
            session->cached_tokens.clear();
            set_last_error("Failed to initialize sampler");
            return -4;
        }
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
            if (const int rc = check_cancel(); rc != 0) {
                session->cached_tokens.clear();
                return rc;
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
            size_t stop_pos = stream_boundary::stop(accumulated_tail);
            if (stop_pos != std::string::npos) {
                if (stop_pos > 0) {
                    int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), stop_pos);
                    if (rc < 0) {
                        session->cached_tokens.clear();
                        return -5;
                    }
                }
                accumulated_tail.clear();
                break;
            }
            const size_t flush_len = stream_boundary::ready(accumulated_tail);
            if (flush_len > 0) {
                int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), flush_len);
                if (rc < 0) {
                    session->cached_tokens.clear();
                    return -5;
                }
                if (rc == 0) {
                    session->cached_tokens.clear();
                    return -3;
                }
                accumulated_tail.erase(0, flush_len);
            }

            generated++;
            llama_batch next_batch = llama_batch_get_one(&next_tok, 1);
            if (llama_decode(session->ctx, next_batch) != 0) {
                session->cached_tokens.clear();
                set_last_error("llama_decode failed during token generation");
                return -4;
            }
            new_cached_tokens.push_back(next_tok);
        }

        if (!accumulated_tail.empty()) {
            size_t stop_pos = stream_boundary::stop(accumulated_tail);
            size_t final_len = (stop_pos != std::string::npos) ? stop_pos : accumulated_tail.size();
            if (final_len > 0) {
                int rc = emit_bytes(env, callback, on_bytes, accumulated_tail.data(), final_len);
                if (rc < 0) {
                    session->cached_tokens.clear();
                    return -5;
                }
            }
        }

        if (const int rc = check_cancel(); rc != 0) {
            session->cached_tokens.clear();
            return rc;
        }
        session->cached_tokens = std::move(new_cached_tokens);
        if (generated == 0) {
            set_last_error("Model emitted EOG immediately (0 tokens, n_prompt=" + std::to_string(n_prompt) + ")");
        }
        return generated;
    } catch (const std::exception & e) {
        session->cached_tokens.clear();
        LOGE("nativeGenerate caught C++ exception: %s", e.what());
        set_last_error(std::string("Native generation exception: ") + e.what());
        return -4;
    } catch (...) {
        session->cached_tokens.clear();
        LOGE("nativeGenerate caught unknown C++ exception");
        set_last_error("Native generation failed with unknown C++ exception");
        return -4;
    }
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
