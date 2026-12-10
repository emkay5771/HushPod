// Speech to text with whisper.cpp (DTW token timestamps) + Silero VAD for HushCast.
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>
#include <thread>
#include <vector>

#include "whisper.h"
#ifdef HUSHCAST_HAS_VULKAN
#include <vulkan/vulkan.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <android/log.h>
#endif
#endif
#define DR_MP3_IMPLEMENTATION
#include "dr_mp3.h"
#include "mp3_seek_cache.h"

namespace {

void fail(JNIEnv * env, const std::string & msg) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), msg.c_str());
}

void quiet_log(ggml_log_level level, const char * text, void *) {
    (void) level; (void) text;
}

struct WhisperHandle {
    whisper_context * ctx = nullptr;
    whisper_vad_context * vad_ctx = nullptr;
    std::string vad_path;
    int dtw_preset = 0;
};

struct VadSpanMap {
    float filtered_start;
    float filtered_end;
    float orig_start;
};

static float map_vad_time(float t_filtered, const std::vector<VadSpanMap> & spans) {
    if (spans.empty()) return t_filtered;
    for (const auto & s : spans) {
        if (t_filtered <= s.filtered_end) {
            const float local = std::max(0.0f, t_filtered - s.filtered_start);
            return s.orig_start + local;
        }
    }
    const auto & last = spans.back();
    return last.orig_start + std::max(0.0f, t_filtered - last.filtered_start);
}

#ifdef HUSHCAST_HAS_VULKAN
// Allow Vulkan GPU offload only on Android 14+ devices with >= 6 GB RAM and a fast
// mobile hardware GPU (Adreno, Mali/Immortalis, AMD/Xclipse), never SwiftShader/CPU
// or Imagination PowerVR (0x1010, where ggml Vulkan compute stalls vs. ARMv9 i8mm/KleidiAI CPU).
static bool should_use_vulkan_gpu() {
    const long pages = sysconf(_SC_PHYS_PAGES);
    const long page_size = sysconf(_SC_PAGE_SIZE);
    const uint64_t total_ram_bytes = (pages > 0 && page_size > 0) ? (uint64_t) pages * (uint64_t) page_size : 0;
    constexpr uint64_t MIN_RAM_BYTES = 5ULL * 1024ULL * 1024ULL * 1024ULL; // ~5 GiB reported on 6 GB devices
    if (total_ram_bytes < MIN_RAM_BYTES) return false;

    VkApplicationInfo app_info{};
    app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app_info.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo create_info{};
    create_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    create_info.pApplicationInfo = &app_info;
    VkInstance instance = VK_NULL_HANDLE;
    if (vkCreateInstance(&create_info, nullptr, &instance) != VK_SUCCESS || !instance) {
        return false;
    }
    bool supported = false;
    uint32_t dev_count = 0;
    if (vkEnumeratePhysicalDevices(instance, &dev_count, nullptr) == VK_SUCCESS && dev_count > 0) {
        std::vector<VkPhysicalDevice> devs(dev_count);
        if (vkEnumeratePhysicalDevices(instance, &dev_count, devs.data()) == VK_SUCCESS) {
            for (VkPhysicalDevice dev : devs) {
                VkPhysicalDeviceProperties props{};
                vkGetPhysicalDeviceProperties(dev, &props);
                const bool is_hw = (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU ||
                                    props.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU);
                const bool known_vendor = (props.vendorID == 0x5143 || // Qualcomm Adreno
                                           props.vendorID == 0x13B5 || // ARM Mali / Immortalis
                                           props.vendorID == 0x1002);  // AMD / Samsung Xclipse
                if (is_hw && known_vendor) {
                    supported = true;
#ifdef __ANDROID__
                    __android_log_print(ANDROID_LOG_INFO, "HushCastPerf",
                        "Whisper Vulkan GPU enabled: %s (vendor=0x%x type=%d ramGB=%.1f)",
                        props.deviceName, props.vendorID, (int) props.deviceType,
                        total_ram_bytes / (1024.0 * 1024.0 * 1024.0));
#endif
                    break;
                } else {
#ifdef __ANDROID__
                    __android_log_print(ANDROID_LOG_INFO, "HushCastPerf",
                        "Whisper Vulkan GPU skipped (using CPU): %s (vendor=0x%x type=%d)",
                        props.deviceName, props.vendorID, (int) props.deviceType);
#endif
                }
            }
        }
    }
    vkDestroyInstance(instance, nullptr);
    return supported;
}
#endif

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_load(
        JNIEnv * env, jclass, jstring jpath, jboolean useDtw, jboolean useFlashAttn, jint dtwPreset) {
    whisper_log_set(quiet_log, nullptr);
    const char * path = env->GetStringUTFChars(jpath, nullptr);
    whisper_context_params cp = whisper_context_default_params();
#ifdef HUSHCAST_HAS_VULKAN
    cp.use_gpu = should_use_vulkan_gpu();
#else
    cp.use_gpu = false;
#endif
    cp.flash_attn = useFlashAttn ? true : false;
    if (!useFlashAttn && useDtw) {
        cp.dtw_token_timestamps = true;
        if (dtwPreset == 1) {
            cp.dtw_aheads_preset = WHISPER_AHEADS_TINY_EN;
        } else if (dtwPreset == 2) {
            cp.dtw_aheads_preset = WHISPER_AHEADS_SMALL_EN;
        } else {
            cp.dtw_aheads_preset = WHISPER_AHEADS_BASE_EN;
        }
    }
    whisper_context * ctx = whisper_init_from_file_with_params(path, cp);
#ifdef HUSHCAST_HAS_VULKAN
    if (!ctx && cp.use_gpu) {
#ifdef __ANDROID__
        __android_log_print(ANDROID_LOG_WARN, "HushCastPerf", "Whisper Vulkan init failed, falling back to CPU");
#endif
        cp.use_gpu = false;
        ctx = whisper_init_from_file_with_params(path, cp);
    }
#endif
    env->ReleaseStringUTFChars(jpath, path);
    if (!ctx) {
        fail(env, "could not load the whisper model");
        return 0;
    }
    auto * h = new WhisperHandle{ctx, nullptr, "", (int) dtwPreset};
    return reinterpret_cast<jlong>(h);
}

// The audio buffer (PcmBuffer): 16 kHz mono float32 in native memory, off the Java heap.
extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmNew(JNIEnv *, jclass, jint capacity) {
    auto * v = new std::vector<float>();
    v->reserve(capacity > 0 ? (size_t) capacity : 0);
    return reinterpret_cast<jlong>(v);
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmAppend(
        JNIEnv * env, jclass, jlong pcm, jfloatArray x, jint offset, jint count) {
    auto * v = reinterpret_cast<std::vector<float> *>(pcm);
    const size_t at = v->size();
    v->resize(at + (size_t) count);
    env->GetFloatArrayRegion(x, offset, count, v->data() + at);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmSize(JNIEnv *, jclass, jlong pcm) {
    auto * v = reinterpret_cast<std::vector<float> *>(pcm);
    return v ? static_cast<jint>(v->size()) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmFree(JNIEnv *, jclass, jlong pcm) {
    delete reinterpret_cast<std::vector<float> *>(pcm);
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmKeepTail(JNIEnv *, jclass, jlong pcm, jint keepSamples) {
    auto * v = reinterpret_cast<std::vector<float> *>(pcm);
    if (!v) return;
    if (keepSamples <= 0) {
        v->clear();
        return;
    }
    const size_t k = (size_t) keepSamples;
    if (k < v->size()) {
        const size_t drop = v->size() - k;
        std::memmove(v->data(), v->data() + drop, k * sizeof(float));
        v->resize(k);
    }
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmCopy(
        JNIEnv * env, jclass, jlong pcm, jint startSample, jint count) {
    auto * v = reinterpret_cast<std::vector<float> *>(pcm);
    if (!v || v->empty() || count <= 0) {
        return env->NewFloatArray(0);
    }
    const int total = (int) v->size();
    const int s0 = std::max(0, std::min((int) startSample, total));
    const int n = std::max(0, std::min((int) count, total - s0));
    jfloatArray out = env->NewFloatArray(n);
    if (n > 0) {
        env->SetFloatArrayRegion(out, 0, n, v->data() + s0);
    }
    return out;
}

extern "C" JNIEXPORT jfloat JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_pcmRms(
        JNIEnv *, jclass, jlong pcm, jint startSample, jint endSample) {
    auto * v = reinterpret_cast<std::vector<float> *>(pcm);
    if (!v || v->empty()) return 0.0f;
    const int total = (int) v->size();
    const int s0 = std::max(0, std::min((int) startSample, total));
    const int s1 = std::max(s0, std::min((int) endSample, total));
    if (s1 <= s0) return 0.0f;
    double sumSq = 0.0;
    const float * data = v->data();
    for (int i = s0; i < s1; i++) {
        const double x = data[i];
        sumSq += x * x;
    }
    return (jfloat) std::sqrt(sumSq / (double) (s1 - s0));
}

struct WhisperProgressCtx {
    JNIEnv * env;
    jobject cb;
    jmethodID method;
    jmethodID abort_method;
    int last_pct;
    std::atomic<bool> aborted;
    std::thread::id owner;
    std::chrono::steady_clock::time_point last_check;
};

static void whisper_jni_progress(struct whisper_context *, struct whisper_state *, int progress, void * user_data) {
    auto * c = reinterpret_cast<WhisperProgressCtx *>(user_data);
    if (!c || !c->cb || !c->method) return;
    if (std::this_thread::get_id() != c->owner) return;
    if (progress > c->last_pct) {
        c->last_pct = progress;
        c->env->CallVoidMethod(c->cb, c->method, (jint) progress);
        if (c->env->ExceptionCheck()) c->env->ExceptionClear();
    }
}

// ggml may call this per graph node and potentially from worker threads: only touch JNI from the
// thread that owns the JNIEnv, and at most every 250 ms.
static bool whisper_jni_abort(void * user_data) {
    auto * c = reinterpret_cast<WhisperProgressCtx *>(user_data);
    if (!c || !c->cb || !c->abort_method) return false;
    if (c->aborted.load()) return true;
    if (std::this_thread::get_id() != c->owner) return false;
    const auto now = std::chrono::steady_clock::now();
    if (now - c->last_check < std::chrono::milliseconds(250)) return false;
    c->last_check = now;
    const jboolean r = c->env->CallBooleanMethod(c->cb, c->abort_method);
    if (c->env->ExceptionCheck()) {
        c->env->ExceptionClear();
        return false;
    }
    if (r) c->aborted.store(true);
    return c->aborted.load();
}

// Transcribes [startSample, endSample) (or full buffer if endSample < 0).
// Returns Object[] { float[] (segment, start, end per word, seconds), byte[][] (UTF-8 word text) }.
extern "C" JNIEXPORT jobjectArray JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_transcribeRange(
        JNIEnv * env, jclass, jlong h, jlong pcm, jint startSample, jint endSample,
        jint threads, jstring jlang, jint beam_size, jstring jvadPath, jstring jinitialPrompt, jobject jcb) {
    auto * handle = reinterpret_cast<WhisperHandle *>(h);
    auto * ctx = handle ? handle->ctx : nullptr;
    auto * audio = reinterpret_cast<std::vector<float> *>(pcm);
    if (!ctx || !audio) {
        fail(env, "whisper not initialized");
        return nullptr;
    }
    const int total = (int) audio->size();
    const int s0 = std::max(0, std::min(startSample, total));
    const int s1 = (endSample < 0) ? total : std::max(s0, std::min(endSample, total));
    const float * samples = audio->data() + s0;
    const int n_samples = s1 - s0;
    const float offset_sec = s0 / 16000.0f;

    const char * lang = env->GetStringUTFChars(jlang, nullptr);
    const char * vadPath = jvadPath ? env->GetStringUTFChars(jvadPath, nullptr) : nullptr;
    const char * initialPrompt = jinitialPrompt ? env->GetStringUTFChars(jinitialPrompt, nullptr) : nullptr;
    whisper_full_params p = whisper_full_default_params(
        beam_size > 1 ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    p.beam_search.beam_size = beam_size;
    p.n_threads = std::max(1, (int) threads);
    p.language = lang;
    p.translate = false;
    p.no_context = true;
    p.token_timestamps = true;
    if (initialPrompt && *initialPrompt) {
        p.initial_prompt = initialPrompt;
        p.carry_initial_prompt = true;
    }
    // Disable temperature fallback retries on music/crosstalk to avoid multi-pass stalls
    p.temperature_inc = 0.0f;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_timestamps = false;
    p.print_special = false;

    // Run Silero VAD with n_threads = 1 using a cached context to avoid whisper_full()'s
    // hardcoded n_thread = 4 thread-spawn storm (5,625 tiny 32ms graph computes per 180s chunk).
    std::vector<float> filtered_samples;
    std::vector<VadSpanMap> vad_spans;
    const float * run_samples = samples;
    int run_n_samples = n_samples;
    bool used_external_vad = false;

    if (vadPath && *vadPath && n_samples > 0) {
        if (!handle->vad_ctx || handle->vad_path != vadPath) {
            if (handle->vad_ctx) {
                whisper_vad_free(handle->vad_ctx);
                handle->vad_ctx = nullptr;
            }
            whisper_vad_context_params vcp = whisper_vad_default_context_params();
            vcp.n_threads = 1;
            vcp.use_gpu = false;
            handle->vad_ctx = whisper_vad_init_from_file_with_params(vadPath, vcp);
            handle->vad_path = handle->vad_ctx ? vadPath : "";
        }
        if (handle->vad_ctx) {
            whisper_vad_params vp = whisper_vad_default_params();
            vp.threshold = 0.35f;
            vp.min_silence_duration_ms = 1000;
            whisper_vad_segments * segs = whisper_vad_segments_from_samples(
                handle->vad_ctx, vp, samples, n_samples);
            if (segs) {
                const int n_vad = whisper_vad_segments_n_segments(segs);
                const int overlap_samples = (int) (vp.samples_overlap * 16000.0f);
                const int pad_silence = 1600; // 0.1s between segments
                int total_needed = 0;
                std::vector<std::pair<int, int>> ranges;
                ranges.reserve((size_t) n_vad);
                for (int i = 0; i < n_vad; i++) {
                    int s_start = std::max(0, (int) (whisper_vad_segments_get_segment_t0(segs, i) * 160.0f));
                    int s_end = (int) (whisper_vad_segments_get_segment_t1(segs, i) * 160.0f);
                    if (i < n_vad - 1) s_end += overlap_samples;
                    s_end = std::min(s_end, n_samples);
                    if (s_end > s_start) {
                        ranges.emplace_back(s_start, s_end);
                        total_needed += (s_end - s_start);
                    }
                }
                whisper_vad_free_segments(segs);
                used_external_vad = true;
                if (ranges.empty()) {
                    env->ReleaseStringUTFChars(jlang, lang);
                    if (vadPath) env->ReleaseStringUTFChars(jvadPath, vadPath);
                    if (initialPrompt) env->ReleaseStringUTFChars(jinitialPrompt, initialPrompt);
                    jfloatArray emptyTimes = env->NewFloatArray(0);
                    jclass bytes_class = env->FindClass("[B");
                    jobjectArray emptyWords = env->NewObjectArray(0, bytes_class, nullptr);
                    jobjectArray emptyResult = env->NewObjectArray(2, env->FindClass("java/lang/Object"), nullptr);
                    env->SetObjectArrayElement(emptyResult, 0, emptyTimes);
                    env->SetObjectArrayElement(emptyResult, 1, emptyWords);
                    return emptyResult;
                }
                if (ranges.size() > 1) total_needed += (int) (ranges.size() - 1) * pad_silence;
                filtered_samples.reserve((size_t) total_needed);
                vad_spans.reserve(ranges.size());
                for (size_t i = 0; i < ranges.size(); i++) {
                    const int s_start = ranges[i].first;
                    const int s_end = ranges[i].second;
                    const float f_start = filtered_samples.size() / 16000.0f;
                    filtered_samples.insert(filtered_samples.end(), samples + s_start, samples + s_end);
                    const float f_end = filtered_samples.size() / 16000.0f;
                    vad_spans.push_back({f_start, f_end, s_start / 16000.0f});
                    if (i + 1 < ranges.size()) {
                        filtered_samples.insert(filtered_samples.end(), (size_t) pad_silence, 0.0f);
                    }
                }
                run_samples = filtered_samples.data();
                run_n_samples = (int) filtered_samples.size();
            }
        }
    }

    WhisperProgressCtx pctx;
    pctx.env = env;
    pctx.cb = jcb;
    pctx.method = nullptr;
    pctx.abort_method = nullptr;
    pctx.last_pct = -1;
    pctx.aborted.store(false);
    pctx.owner = std::this_thread::get_id();
    pctx.last_check = std::chrono::steady_clock::time_point{};
    if (jcb) {
        jclass cls = env->GetObjectClass(jcb);
        pctx.method = env->GetMethodID(cls, "onProgress", "(I)V");
        if (env->ExceptionCheck()) { env->ExceptionClear(); pctx.method = nullptr; }
        pctx.abort_method = env->GetMethodID(cls, "shouldAbort", "()Z");
        if (env->ExceptionCheck()) { env->ExceptionClear(); pctx.abort_method = nullptr; }
        env->DeleteLocalRef(cls);
        if (pctx.method) {
            p.progress_callback = whisper_jni_progress;
            p.progress_callback_user_data = &pctx;
        }
        if (pctx.abort_method) {
            p.abort_callback = whisper_jni_abort;
            p.abort_callback_user_data = &pctx;
        }
    }

    const int rc = whisper_full(ctx, p, run_samples, run_n_samples);
    env->ReleaseStringUTFChars(jlang, lang);
    if (vadPath) env->ReleaseStringUTFChars(jvadPath, vadPath);
    if (initialPrompt) env->ReleaseStringUTFChars(jinitialPrompt, initialPrompt);
    if (pctx.aborted) {
        env->ThrowNew(env->FindClass("java/util/concurrent/CancellationException"), "whisper aborted");
        return nullptr;
    }
    if (rc != 0) {
        fail(env, "whisper_full failed (rc=" + std::to_string(rc) + ")");
        return nullptr;
    }

    const whisper_token eot = whisper_token_eot(ctx);
    std::vector<float> times;
    std::vector<std::string> words;
    const int n_seg = whisper_full_n_segments(ctx);
    for (int s = 0; s < n_seg; s++) {
        std::string cur;
        float t0 = 0, t1 = 0;
        float prev_dtw = -1.0f;
        const int n_tok = whisper_full_n_tokens(ctx, s);
        for (int t = 0; t < n_tok; t++) {
            const whisper_token_data d = whisper_full_get_token_data(ctx, s, t);
            if (d.id >= eot) continue;
            const char * text = whisper_full_get_token_text(ctx, s, t);
            if (!text || !*text) continue;
            const float own_dtw = (d.t_dtw >= 0) ? (d.t_dtw / 100.0f) : -1.0f;
            const bool has_prev = (prev_dtw >= 0.0f && own_dtw >= 0.0f && prev_dtw <= own_dtw && (own_dtw - prev_dtw) < 2.0f);
            float raw_t0;
            if (own_dtw >= 0.0f) {
                if (handle->dtw_preset == 1) {
                    // tiny.en: previous token's t_dtw - 60 ms, clamped to max 500 ms pullback
                    raw_t0 = has_prev ? std::max(std::max(0.0f, prev_dtw - 0.06f), own_dtw - 0.50f) : own_dtw;
                } else if (handle->dtw_preset == 2) {
                    // small.en: previous token's t_dtw, clamped to max 450 ms pullback
                    raw_t0 = has_prev ? std::max(prev_dtw, own_dtw - 0.45f) : own_dtw;
                } else {
                    // base.en: midpoint of previous and own t_dtw, clamped to max 400 ms pullback
                    raw_t0 = has_prev ? std::max(0.5f * (prev_dtw + own_dtw), own_dtw - 0.40f) : own_dtw;
                }
                prev_dtw = own_dtw;
            } else {
                raw_t0 = d.t0 / 100.0f;
            }
            const float raw_t1 = (d.t1 >= d.t0) ? (d.t1 / 100.0f) : (raw_t0 + 0.05f);
            const float tok_t0 = used_external_vad ? map_vad_time(raw_t0, vad_spans) : raw_t0;
            const float tok_t1 = used_external_vad ? std::max(tok_t0 + 0.01f, map_vad_time(raw_t1, vad_spans)) : raw_t1;
            if (text[0] == ' ' || cur.empty()) {
                if (!cur.empty()) {
                    times.insert(times.end(), {(float) s, offset_sec + t0, offset_sec + t1});
                    words.push_back(cur);
                }
                cur = text;
                t0 = tok_t0;
            } else {
                cur += text;
            }
            t1 = std::max(t0, tok_t1);
        }
        if (!cur.empty()) {
            times.insert(times.end(), {(float) s, offset_sec + t0, offset_sec + t1});
            words.push_back(cur);
        }
    }

    jfloatArray jtimes = env->NewFloatArray((jsize) times.size());
    env->SetFloatArrayRegion(jtimes, 0, (jsize) times.size(), times.data());
    jclass bytes_class = env->FindClass("[B");
    jobjectArray jwords = env->NewObjectArray((jsize) words.size(), bytes_class, nullptr);
    for (size_t i = 0; i < words.size(); i++) {
        jbyteArray b = env->NewByteArray((jsize) words[i].size());
        env->SetByteArrayRegion(b, 0, (jsize) words[i].size(), reinterpret_cast<const jbyte *>(words[i].data()));
        env->SetObjectArrayElement(jwords, (jsize) i, b);
        env->DeleteLocalRef(b);
    }
    jobjectArray result = env->NewObjectArray(2, env->FindClass("java/lang/Object"), nullptr);
    env->SetObjectArrayElement(result, 0, jtimes);
    env->SetObjectArrayElement(result, 1, jwords);
    return result;
}

// Runs ggml Silero VAD on the PcmBuffer and returns float[] { start0, end0, start1, end1, ... } in seconds.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_vadDetectSpeech(
        JNIEnv * env, jclass, jstring jvadPath, jlong pcm, jint threads,
        jfloat threshold, jint minSilenceDurationMs) {
    whisper_log_set(quiet_log, nullptr);
    const char * vadPath = env->GetStringUTFChars(jvadPath, nullptr);
    whisper_vad_context_params vcp = whisper_vad_default_context_params();
    // Silero VAD processes 512-sample (32ms) frames; multi-threading causes severe thread-spawn overhead.
    (void) threads;
    vcp.n_threads = 1;
    vcp.use_gpu = false;
    whisper_vad_context * vctx = whisper_vad_init_from_file_with_params(vadPath, vcp);
    env->ReleaseStringUTFChars(jvadPath, vadPath);
    if (!vctx) {
        fail(env, "could not load Silero VAD model");
        return nullptr;
    }

    auto * audio = reinterpret_cast<std::vector<float> *>(pcm);
    whisper_vad_params vp = whisper_vad_default_params();
    vp.threshold = threshold;
    vp.min_silence_duration_ms = minSilenceDurationMs;

    std::vector<float> spans;
    whisper_vad_segments * segs = whisper_vad_segments_from_samples(
        vctx, vp, audio->data(), (int) audio->size());
    if (segs) {
        const int n = whisper_vad_segments_n_segments(segs);
        spans.reserve((size_t) n * 2);
        for (int i = 0; i < n; i++) {
            spans.push_back(whisper_vad_segments_get_segment_t0(segs, i));
            spans.push_back(whisper_vad_segments_get_segment_t1(segs, i));
        }
        whisper_vad_free_segments(segs);
    }
    whisper_vad_free(vctx);

    jfloatArray out = env->NewFloatArray((jsize) spans.size());
    if (!spans.empty()) {
        env->SetFloatArrayRegion(out, 0, (jsize) spans.size(), spans.data());
    }
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_free(JNIEnv *, jclass, jlong h) {
    auto * handle = reinterpret_cast<WhisperHandle *>(h);
    if (!handle) return;
    if (handle->vad_ctx) whisper_vad_free(handle->vad_ctx);
    if (handle->ctx) whisper_free(handle->ctx);
    delete handle;
}

// ---------- Native NEON Polyphase Resampler ----------
#if defined(__aarch64__) || defined(_M_ARM64)
#include <arm_neon.h>
#define HUSHCAST_USE_NEON 1
#endif

namespace {

static int gcd_int(int a, int b) {
    while (b != 0) { int t = a % b; a = b; b = t; }
    return a;
}

static double bessel_i0(double x) {
    double sum = 1.0, term = 1.0;
    int k = 1;
    while (term > 1e-12 * sum) {
        double r = x / (2.0 * k);
        term *= r * r;
        sum += term;
        k++;
    }
    return sum;
}

struct NativeResampler {
    int in_rate;
    int out_rate;
    bool passthrough;
    double fc;
    int half;
    int taps;
    int g;
    int phases;
    double i0b;
    std::vector<std::vector<float>> bank;
    std::vector<float> hist;
    int64_t hist_base = 0;
    int64_t next_out = 0;
    std::vector<float> out_buf;

    double kernel(double d) const {
        if (std::abs(d) >= half) return 0.0;
        const double x = 2.0 * fc * d;
        const double sinc = (x == 0.0) ? 1.0 : std::sin(M_PI * x) / (M_PI * x);
        const double r = d / half;
        return 2.0 * fc * sinc * bessel_i0(9.0 * std::sqrt(std::max(0.0, 1.0 - r * r))) / i0b;
    }

    NativeResampler(int inR, int outR)
        : in_rate(inR), out_rate(outR), passthrough(inR == outR) {
        fc = 0.97 * std::min(in_rate, out_rate) / (2.0 * in_rate);
        half = (int) std::ceil(16.0 / (2.0 * fc));
        taps = 2 * half;
        g = gcd_int(in_rate, out_rate);
        phases = out_rate / g;
        i0b = bessel_i0(9.0);
        if (!passthrough && phases <= 4096) {
            bank.resize((size_t) phases);
            for (int p = 0; p < phases; p++) {
                double frac = (double) p * g / out_rate;
                bank[p].resize((size_t) taps);
                for (int j = 0; j < taps; j++) {
                    bank[p][j] = (float) kernel(j - half + 1 - frac);
                }
            }
        }
        hist.reserve(1 << 16);
        out_buf.reserve(1 << 14);
    }

    void produce(int64_t last_input) {
        out_buf.clear();
        const float * hptr = hist.data();
        const int64_t hist_len = (int64_t) hist.size();
        const bool have_bank = !bank.empty();
        while (true) {
            const int64_t num = next_out * in_rate;
            const int64_t center = num / out_rate;
            if (center >= last_input) break;
            if (center + half >= hist_base + hist_len) break;
            const int64_t rem = num % out_rate;
            const int base = (int) (center - half + 1 - hist_base);
            const int j0 = (base < 0) ? -base : 0;
            if (have_bank) {
                const float * b = bank[(size_t) (rem / g)].data();
                const float * x = hptr + base;
                int j = j0;
                float acc = 0.0f;
#ifdef HUSHCAST_USE_NEON
                float32x4_t vsum = vdupq_n_f32(0.0f);
                for (; j + 4 <= taps; j += 4) {
                    float32x4_t vx = vld1q_f32(x + j);
                    float32x4_t vb = vld1q_f32(b + j);
                    vsum = vfmaq_f32(vsum, vx, vb);
                }
                acc = vaddvq_f32(vsum);
#endif
                for (; j < taps; j++) {
                    acc += x[j] * b[j];
                }
                out_buf.push_back(acc);
            } else {
                double acc = 0.0;
                const double frac = (double) rem / out_rate;
                for (int j = j0; j < taps; j++) {
                    acc += (double) hptr[base + j] * kernel(j - half + 1 - frac);
                }
                out_buf.push_back((float) acc);
            }
            next_out++;
        }
        const int64_t keep_from = (next_out * in_rate) / out_rate - half - 1;
        const int64_t drop = keep_from - hist_base;
        if (drop > 0 && drop < (int64_t) hist.size()) {
            const size_t rem_len = hist.size() - (size_t) drop;
            std::memmove(hist.data(), hist.data() + drop, rem_len * sizeof(float));
            hist.resize(rem_len);
            hist_base += drop;
        }
    }
};

struct NativeFft {
    int n;
    std::vector<double> cos_t;
    std::vector<double> sin_t;
    std::vector<int> rev;

    explicit NativeFft(int size) : n(size) {
        int bits = 0;
        while ((1 << bits) < n) bits++;
        cos_t.resize((size_t) n / 2);
        sin_t.resize((size_t) n / 2);
        for (int i = 0; i < n / 2; i++) {
            double ang = 2.0 * M_PI * i / n;
            cos_t[i] = std::cos(ang);
            sin_t[i] = std::sin(ang);
        }
        rev.resize((size_t) n);
        for (int i = 0; i < n; i++) {
            int r = 0, v = i;
            for (int b = 0; b < bits; b++) {
                r = (r << 1) | (v & 1);
                v >>= 1;
            }
            rev[i] = r;
        }
    }

    void transform(double * re, double * im, bool inverse) const {
        for (int i = 0; i < n; i++) {
            const int j = rev[i];
            if (j > i) {
                std::swap(re[i], re[j]);
                std::swap(im[i], im[j]);
            }
        }
        const double sgn = inverse ? 1.0 : -1.0;
        for (int size = 2; size <= n; size <<= 1) {
            const int half = size >> 1;
            const int step = n / size;
            for (int start = 0; start < n; start += size) {
                int k = 0;
                for (int j = start; j < start + half; j++) {
                    const int l = j + half;
                    const double c = cos_t[k];
                    const double s = sgn * sin_t[k];
                    const double tr = re[l] * c - im[l] * s;
                    const double ti = re[l] * s + im[l] * c;
                    re[l] = re[j] - tr;
                    im[l] = im[j] - ti;
                    re[j] += tr;
                    im[j] += ti;
                    k += step;
                }
            }
        }
    }
};

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_resamplerNew(JNIEnv *, jclass, jint inRate, jint outRate) {
    return reinterpret_cast<jlong>(new NativeResampler(inRate, outRate));
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_resamplerProcess(
        JNIEnv * env, jclass, jlong h, jfloatArray jinput, jint offset, jint count) {
    auto * r = reinterpret_cast<NativeResampler *>(h);
    if (r->passthrough) {
        jfloatArray out = env->NewFloatArray(count);
        if (count > 0) {
            r->out_buf.resize((size_t) count);
            env->GetFloatArrayRegion(jinput, offset, count, r->out_buf.data());
            env->SetFloatArrayRegion(out, 0, count, r->out_buf.data());
        }
        return out;
    }
    const size_t old_sz = r->hist.size();
    r->hist.resize(old_sz + (size_t) count);
    if (count > 0) {
        env->GetFloatArrayRegion(jinput, offset, count, r->hist.data() + old_sz);
    }
    r->produce(INT64_MAX);
    const jsize n_out = (jsize) r->out_buf.size();
    jfloatArray out = env->NewFloatArray(n_out);
    if (n_out > 0) {
        env->SetFloatArrayRegion(out, 0, n_out, r->out_buf.data());
    }
    return out;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_resamplerFinish(JNIEnv * env, jclass, jlong h) {
    auto * r = reinterpret_cast<NativeResampler *>(h);
    if (r->passthrough) return env->NewFloatArray(0);
    const int64_t end = r->hist_base + (int64_t) r->hist.size();
    const size_t pad = (size_t) (r->half + 1);
    r->hist.resize(r->hist.size() + pad, 0.0f);
    r->produce(end);
    const jsize n_out = (jsize) r->out_buf.size();
    jfloatArray out = env->NewFloatArray(n_out);
    if (n_out > 0) {
        env->SetFloatArrayRegion(out, 0, n_out, r->out_buf.data());
    }
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_resamplerFree(JNIEnv *, jclass, jlong h) {
    delete reinterpret_cast<NativeResampler *>(h);
}

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_fftNew(JNIEnv *, jclass, jint n) {
    return reinterpret_cast<jlong>(new NativeFft(n));
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_fftTransform(
        JNIEnv * env, jclass, jlong h, jdoubleArray jre, jdoubleArray jim, jboolean inverse) {
    auto * f = reinterpret_cast<NativeFft *>(h);
    jdouble * re = (jdouble *) env->GetPrimitiveArrayCritical(jre, nullptr);
    jdouble * im = (jdouble *) env->GetPrimitiveArrayCritical(jim, nullptr);
    if (re && im) {
        f->transform(re, im, inverse);
    }
    if (im) env->ReleasePrimitiveArrayCritical(jim, im, 0);
    if (re) env->ReleasePrimitiveArrayCritical(jre, re, 0);
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_fftFree(JNIEnv *, jclass, jlong h) {
    delete reinterpret_cast<NativeFft *>(h);
}

struct NativeMp3Decoder {
    drmp3 mp3;
    std::string path;
    // Bound to mp3 once a seek needs it; shared with the per-file cache (mp3_seek_cache.h).
    std::shared_ptr<const hushcast::Mp3SeekTable> seekTable;
    bool seekTableTried = false;
    std::vector<float> interleaved;
    std::vector<float> mid;
    std::vector<float> side;
};

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3Open(JNIEnv * env, jclass, jstring jpath) {
    const char * path = env->GetStringUTFChars(jpath, nullptr);
    auto * dec = new NativeMp3Decoder();
    if (!drmp3_init_file(&dec->mp3, path, nullptr)) {
        env->ReleaseStringUTFChars(jpath, path);
        delete dec;
        return 0L;
    }
    dec->path = path;
    env->ReleaseStringUTFChars(jpath, path);
    return reinterpret_cast<jlong>(dec);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3SampleRate(JNIEnv *, jclass, jlong h) {
    return (jint) reinterpret_cast<NativeMp3Decoder *>(h)->mp3.sampleRate;
}

extern "C" JNIEXPORT jint JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3Channels(JNIEnv *, jclass, jlong h) {
    return (jint) reinterpret_cast<NativeMp3Decoder *>(h)->mp3.channels;
}

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3TotalFrames(JNIEnv *, jclass, jlong h) {
    return (jlong) drmp3_get_pcm_frame_count(&reinterpret_cast<NativeMp3Decoder *>(h)->mp3);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3ReadChunk(
        JNIEnv * env, jclass, jlong h, jfloatArray jmid, jfloatArray jside) {
    auto * dec = reinterpret_cast<NativeMp3Decoder *>(h);
    const jsize maxFrames = env->GetArrayLength(jmid);
    const drmp3_uint32 ch = dec->mp3.channels;
    if (maxFrames <= 0 || ch == 0) return 0;

    dec->interleaved.resize((size_t) maxFrames * ch);
    const drmp3_uint64 n = drmp3_read_pcm_frames_f32(&dec->mp3, (drmp3_uint64) maxFrames, dec->interleaved.data());
    if (n == 0) return 0;

    dec->mid.resize((size_t) n);
    const float * src = dec->interleaved.data();
    float * mid = dec->mid.data();
    if (ch >= 2) {
        dec->side.resize((size_t) n);
        float * side = dec->side.data();
        for (drmp3_uint64 i = 0; i < n; i++) {
            const float l = src[i * ch];
            const float r = src[i * ch + 1];
            mid[i] = (l + r) * 0.5f;
            side[i] = (l - r) * 0.5f;
        }
        if (jside != nullptr) {
            env->SetFloatArrayRegion(jside, 0, (jsize) n, side);
        }
    } else {
        std::copy(src, src + n, mid);
    }
    env->SetFloatArrayRegion(jmid, 0, (jsize) n, mid);
    return (jint) n;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3Seek(
        JNIEnv *, jclass, jlong h, jlong frameIndex) {
    auto * dec = reinterpret_cast<NativeMp3Decoder *>(h);
    if (frameIndex < 0) frameIndex = 0;
    // Past the first ~30 s a brute-force seek decodes everything before the target, so bind the
    // file's seek table (built once per file, then cached).  Decoded samples are unchanged.
    const drmp3_uint64 rate = dec->mp3.sampleRate ? dec->mp3.sampleRate : 44100;
    if (!dec->seekTableTried && (drmp3_uint64) frameIndex > rate * 30) {
        dec->seekTableTried = true;
        dec->seekTable = hushcast::bindCachedMp3SeekTable(&dec->mp3, dec->path);
    }
    return drmp3_seek_to_pcm_frame(&dec->mp3, (drmp3_uint64) frameIndex) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_WhisperJni_mp3Close(JNIEnv *, jclass, jlong h) {
    auto * dec = reinterpret_cast<NativeMp3Decoder *>(h);
    drmp3_uninit(&dec->mp3);
    delete dec;
}

