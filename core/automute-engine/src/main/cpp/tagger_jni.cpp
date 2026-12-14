// Minimal ONNX Runtime C API JNI bridge for app.hushpod.automute.engine.Tagger.
// Dynamically resolves OrtGetApiBase from the shared libonnxruntime.so bundled in
// sherpa-onnx, eliminating the duplicate onnxruntime-android Maven AAR (~17 MB saved)
// and avoiding SHT_GNU_verneed symbol version mismatches.
#include <jni.h>
#include <dlfcn.h>

#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "third_party/onnxruntime_c_api.h"

namespace {

using OrtGetApiBaseFn = const OrtApiBase * (ORT_API_CALL *)();

struct OrtRuntime {
    const OrtApi * api = nullptr;
    OrtEnv * env = nullptr;
    std::string initError;
};

OrtRuntime & getOrtRuntime() {
    static OrtRuntime rt;
    static std::once_flag once;
    std::call_once(once, []() {
        void * handle = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_GLOBAL);
        if (!handle) {
            const char * err = dlerror();
            rt.initError = std::string("dlopen(libonnxruntime.so) failed: ") + (err ? err : "unknown");
            return;
        }
        auto getBase = reinterpret_cast<OrtGetApiBaseFn>(dlsym(handle, "OrtGetApiBase"));
        if (!getBase) {
            const char * err = dlerror();
            rt.initError = std::string("dlsym(OrtGetApiBase) failed: ") + (err ? err : "unknown");
            return;
        }
        const OrtApiBase * base = getBase();
        if (!base) {
            rt.initError = "OrtGetApiBase returned null";
            return;
        }
        rt.api = base->GetApi(22);
        if (!rt.api) {
            rt.initError = "OrtApiBase->GetApi(22) returned null";
            return;
        }
        OrtStatus * status = rt.api->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "HushCastTagger", &rt.env);
        if (status) {
            rt.initError = rt.api->GetErrorMessage(status);
            rt.api->ReleaseStatus(status);
            rt.env = nullptr;
        }
    });
    return rt;
}

void throwIllegalState(JNIEnv * env, const std::string & msg) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), msg.c_str());
}

bool checkStatus(JNIEnv * jniEnv, const OrtApi * api, OrtStatus * status) {
    if (!status) return true;
    const char * msg = api->GetErrorMessage(status);
    std::string str = msg ? msg : "ONNX Runtime error";
    api->ReleaseStatus(status);
    throwIllegalState(jniEnv, str);
    return false;
}

struct TaggerHandle {
    const OrtApi * api = nullptr;
    OrtSession * session = nullptr;
    OrtMemoryInfo * memInfo = nullptr;
    std::string outputName;
};

TaggerHandle * createSessionCommon(
        JNIEnv * jniEnv,
        jint threads,
        const char * modelPath,
        const void * modelBytes,
        size_t modelBytesLen) {
    OrtRuntime & rt = getOrtRuntime();
    if (!rt.api || !rt.env) {
        throwIllegalState(jniEnv, rt.initError.empty() ? "ORT runtime unavailable" : rt.initError);
        return nullptr;
    }
    const OrtApi * api = rt.api;

    OrtSessionOptions * opts = nullptr;
    if (!checkStatus(jniEnv, api, api->CreateSessionOptions(&opts))) return nullptr;
    if (!checkStatus(jniEnv, api, api->SetIntraOpNumThreads(opts, threads > 0 ? threads : 1))) {
        api->ReleaseSessionOptions(opts);
        return nullptr;
    }

    OrtSession * session = nullptr;
    OrtStatus * status = modelPath
        ? api->CreateSession(rt.env, modelPath, opts, &session)
        : api->CreateSessionFromArray(rt.env, modelBytes, modelBytesLen, opts, &session);
    api->ReleaseSessionOptions(opts);
    if (!checkStatus(jniEnv, api, status)) return nullptr;

    OrtMemoryInfo * memInfo = nullptr;
    if (!checkStatus(jniEnv, api, api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memInfo))) {
        api->ReleaseSession(session);
        return nullptr;
    }

    OrtAllocator * allocator = nullptr;
    if (!checkStatus(jniEnv, api, api->GetAllocatorWithDefaultOptions(&allocator))) {
        api->ReleaseMemoryInfo(memInfo);
        api->ReleaseSession(session);
        return nullptr;
    }

    char * outNameRaw = nullptr;
    if (!checkStatus(jniEnv, api, api->SessionGetOutputName(session, 0, allocator, &outNameRaw))) {
        api->ReleaseMemoryInfo(memInfo);
        api->ReleaseSession(session);
        return nullptr;
    }
    std::string outputName = outNameRaw ? outNameRaw : "probs";
    if (outNameRaw) {
        allocator->Free(allocator, outNameRaw);
    }

    auto * h = new TaggerHandle();
    h->api = api;
    h->session = session;
    h->memInfo = memInfo;
    h->outputName = std::move(outputName);
    return h;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_TaggerJni_loadFromFile(
        JNIEnv * env, jclass, jstring jpath, jint threads) {
    const char * path = env->GetStringUTFChars(jpath, nullptr);
    TaggerHandle * h = createSessionCommon(env, threads, path, nullptr, 0);
    env->ReleaseStringUTFChars(jpath, path);
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jlong JNICALL
Java_app_hushpod_automute_nativebridge_TaggerJni_loadFromBytes(
        JNIEnv * env, jclass, jbyteArray jbytes, jint threads) {
    const jsize len = env->GetArrayLength(jbytes);
    std::vector<jbyte> buf((size_t) len);
    if (len > 0) {
        env->GetByteArrayRegion(jbytes, 0, len, buf.data());
    }
    TaggerHandle * h = createSessionCommon(env, threads, nullptr, buf.data(), (size_t) len);
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_app_hushpod_automute_nativebridge_TaggerJni_probs(
        JNIEnv * env, jclass, jlong handlePtr, jfloatArray jemb, jfloatArray jfeats, jint n, jint embDim, jint featCount) {
    auto * h = reinterpret_cast<TaggerHandle *>(handlePtr);
    if (!h || !h->session) {
        throwIllegalState(env, "Tagger closed");
        return nullptr;
    }
    if (n <= 0) return env->NewFloatArray(0);

    const OrtApi * api = h->api;
    const jsize embLen = env->GetArrayLength(jemb);
    const jsize featsLen = env->GetArrayLength(jfeats);
    std::vector<float> embBuf((size_t) embLen);
    std::vector<float> featsBuf((size_t) featsLen);
    env->GetFloatArrayRegion(jemb, 0, embLen, embBuf.data());
    env->GetFloatArrayRegion(jfeats, 0, featsLen, featsBuf.data());

    const int64_t embShape[3] = {1, (int64_t) n, (int64_t) embDim};
    const int64_t featsShape[3] = {1, (int64_t) n, (int64_t) featCount};

    OrtValue * embTensor = nullptr;
    if (!checkStatus(env, api, api->CreateTensorWithDataAsOrtValue(
            h->memInfo, embBuf.data(), embBuf.size() * sizeof(float), embShape, 3,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &embTensor))) {
        return nullptr;
    }

    OrtValue * featsTensor = nullptr;
    if (!checkStatus(env, api, api->CreateTensorWithDataAsOrtValue(
            h->memInfo, featsBuf.data(), featsBuf.size() * sizeof(float), featsShape, 3,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &featsTensor))) {
        api->ReleaseValue(embTensor);
        return nullptr;
    }

    const char * inputNames[2] = {"emb", "feats"};
    const OrtValue * inputs[2] = {embTensor, featsTensor};
    const char * outputNames[1] = {h->outputName.c_str()};
    OrtValue * outputTensor = nullptr;

    OrtStatus * runStatus = api->Run(h->session, nullptr, inputNames, inputs, 2, outputNames, 1, &outputTensor);
    api->ReleaseValue(featsTensor);
    api->ReleaseValue(embTensor);
    if (!checkStatus(env, api, runStatus)) {
        return nullptr;
    }

    OrtTensorTypeAndShapeInfo * shapeInfo = nullptr;
    if (!checkStatus(env, api, api->GetTensorTypeAndShape(outputTensor, &shapeInfo))) {
        api->ReleaseValue(outputTensor);
        return nullptr;
    }
    size_t elemCount = 0;
    if (!checkStatus(env, api, api->GetTensorShapeElementCount(shapeInfo, &elemCount))) {
        api->ReleaseTensorTypeAndShapeInfo(shapeInfo);
        api->ReleaseValue(outputTensor);
        return nullptr;
    }
    api->ReleaseTensorTypeAndShapeInfo(shapeInfo);

    float * outData = nullptr;
    if (!checkStatus(env, api, api->GetTensorMutableData(outputTensor, reinterpret_cast<void **>(&outData)))) {
        api->ReleaseValue(outputTensor);
        return nullptr;
    }

    jfloatArray out = env->NewFloatArray((jsize) elemCount);
    if (out && elemCount > 0) {
        env->SetFloatArrayRegion(out, 0, (jsize) elemCount, outData);
    }
    api->ReleaseValue(outputTensor);
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hushpod_automute_nativebridge_TaggerJni_free(JNIEnv *, jclass, jlong handlePtr) {
    auto * h = reinterpret_cast<TaggerHandle *>(handlePtr);
    if (!h) return;
    if (h->memInfo) h->api->ReleaseMemoryInfo(h->memInfo);
    if (h->session) h->api->ReleaseSession(h->session);
    delete h;
}
