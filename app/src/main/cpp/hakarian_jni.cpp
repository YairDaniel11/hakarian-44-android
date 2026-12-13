// גשר JNI דק מעל ה-C API של ONNX Runtime, להרצת מודל קול בפורמט Piper (VITS).
// כניסות צפויות: input [1,N] int64, input_lengths [1] int64, scales [3] float, sid [1] int64 (אופציונלי).
#include <jni.h>
#include <android/log.h>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>
#include "onnxruntime_c_api.h"

#define LOG_TAG "Hakarian"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static_assert(sizeof(jlong) == sizeof(int64_t), "jlong must be 64-bit");

namespace {

const OrtApi* Api() {
    static const OrtApi* api = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    return api;
}

std::string g_error;
OrtEnv* g_env = nullptr;

bool Ok(OrtStatus* st) {
    if (st == nullptr) return true;
    g_error = Api()->GetErrorMessage(st);
    Api()->ReleaseStatus(st);
    return false;
}

struct Voice {
    OrtSession* session = nullptr;
    std::vector<std::string> inputNames;
    std::vector<std::string> outputNames;
};

Voice* FromHandle(jlong h) { return reinterpret_cast<Voice*>(static_cast<intptr_t>(h)); }

std::string JStr(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

bool ReadNames(OrtSession* s, bool inputs, std::vector<std::string>& out) {
    OrtAllocator* alloc = nullptr;
    if (!Ok(Api()->GetAllocatorWithDefaultOptions(&alloc))) return false;
    size_t n = 0;
    if (!Ok(inputs ? Api()->SessionGetInputCount(s, &n) : Api()->SessionGetOutputCount(s, &n))) return false;
    for (size_t i = 0; i < n; ++i) {
        char* name = nullptr;
        if (!Ok(inputs ? Api()->SessionGetInputName(s, i, alloc, &name)
                       : Api()->SessionGetOutputName(s, i, alloc, &name))) return false;
        out.emplace_back(name);
        Ok(Api()->AllocatorFree(alloc, name));
    }
    return true;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_il_hakarian_lite_Native_load(JNIEnv* env, jclass, jstring jpath, jint threads) {
    g_error.clear();
    if (Api() == nullptr) { g_error = "ORT API version mismatch"; return 0; }
    std::string path = JStr(env, jpath);

    if (g_env == nullptr && !Ok(Api()->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "hakarian", &g_env))) return 0;

    OrtSessionOptions* so = nullptr;
    if (!Ok(Api()->CreateSessionOptions(&so))) return 0;
    // חיסכון בזיכרון למכשירים עם 512MB: בלי arena ובלי תבנית זיכרון קבועה
    if (!Ok(Api()->SetIntraOpNumThreads(so, threads > 0 ? threads : 1)) ||
        !Ok(Api()->SetInterOpNumThreads(so, 1)) ||
        !Ok(Api()->SetSessionGraphOptimizationLevel(so, ORT_ENABLE_ALL)) ||
        !Ok(Api()->DisableCpuMemArena(so)) ||
        !Ok(Api()->DisableMemPattern(so))) {
        Api()->ReleaseSessionOptions(so);
        return 0;
    }

    OrtSession* session = nullptr;
    bool ok = Ok(Api()->CreateSession(g_env, path.c_str(), so, &session));
    Api()->ReleaseSessionOptions(so);
    if (!ok) return 0;

    Voice* v = new Voice();
    v->session = session;
    if (!ReadNames(session, true, v->inputNames) || !ReadNames(session, false, v->outputNames) ||
        v->outputNames.empty()) {
        if (g_error.empty()) g_error = "model has no outputs";
        Api()->ReleaseSession(session);
        delete v;
        return 0;
    }
    LOGI("loaded %s: %zu inputs", path.c_str(), v->inputNames.size());
    return static_cast<jlong>(reinterpret_cast<intptr_t>(v));
}

JNIEXPORT jstring JNICALL
Java_il_hakarian_lite_Native_inputs(JNIEnv* env, jclass, jlong h) {
    Voice* v = FromHandle(h);
    std::string s;
    if (v) for (const auto& n : v->inputNames) { if (!s.empty()) s += ", "; s += n; }
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT jfloatArray JNICALL
Java_il_hakarian_lite_Native_synth(JNIEnv* env, jclass, jlong h, jlongArray jids,
                                   jfloat noise, jfloat length, jfloat noiseW, jint sid) {
    g_error.clear();
    Voice* v = FromHandle(h);
    if (v == nullptr) { g_error = "no model"; return nullptr; }

    const jsize n = env->GetArrayLength(jids);
    std::vector<int64_t> ids(static_cast<size_t>(n));
    env->GetLongArrayRegion(jids, 0, n, reinterpret_cast<jlong*>(ids.data()));
    int64_t lengths[1] = {n};
    float scales[3] = {noise, length, noiseW};
    int64_t sidv[1] = {sid};

    OrtMemoryInfo* mem = nullptr;
    if (!Ok(Api()->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mem))) return nullptr;

    std::vector<OrtValue*> values;
    std::vector<const char*> names;
    bool ok = true;
    for (const auto& name : v->inputNames) {
        OrtValue* val = nullptr;
        if (name == "input") {
            int64_t shape[2] = {1, n};
            ok = Ok(Api()->CreateTensorWithDataAsOrtValue(mem, ids.data(), ids.size() * sizeof(int64_t),
                    shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &val));
        } else if (name == "input_lengths") {
            int64_t shape[1] = {1};
            ok = Ok(Api()->CreateTensorWithDataAsOrtValue(mem, lengths, sizeof(lengths),
                    shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &val));
        } else if (name == "scales") {
            int64_t shape[1] = {3};
            ok = Ok(Api()->CreateTensorWithDataAsOrtValue(mem, scales, sizeof(scales),
                    shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &val));
        } else if (name == "sid") {
            int64_t shape[1] = {1};
            ok = Ok(Api()->CreateTensorWithDataAsOrtValue(mem, sidv, sizeof(sidv),
                    shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &val));
        } else {
            g_error = "unknown model input: " + name;
            ok = false;
        }
        if (!ok) break;
        values.push_back(val);
        names.push_back(name.c_str());
    }

    jfloatArray result = nullptr;
    OrtValue* out = nullptr;
    const char* outName = v->outputNames[0].c_str();
    if (ok && Ok(Api()->Run(v->session, nullptr, names.data(), values.data(), values.size(),
                            &outName, 1, &out))) {
        float* data = nullptr;
        OrtTensorTypeAndShapeInfo* info = nullptr;
        size_t count = 0;
        if (Ok(Api()->GetTensorMutableData(out, reinterpret_cast<void**>(&data))) &&
            Ok(Api()->GetTensorTypeAndShape(out, &info)) &&
            Ok(Api()->GetTensorShapeElementCount(info, &count))) {
            result = env->NewFloatArray(static_cast<jsize>(count));
            if (result) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(count), data);
        }
        if (info) Api()->ReleaseTensorTypeAndShapeInfo(info);
    }

    if (out) Api()->ReleaseValue(out);
    for (OrtValue* val : values) Api()->ReleaseValue(val);
    Api()->ReleaseMemoryInfo(mem);
    return result;
}

// ניקוד (Nakdimon): כניסה אחת float [1,n] של מזהי תווים; יציאות N/D/S בצורה [1,n,k].
// מחזיר argmax של כל ראש, ברצף: n ערכים של N, אחריהם n של D, ואחריהם n של S.
JNIEXPORT jintArray JNICALL
Java_il_hakarian_lite_Native_nakdimon(JNIEnv* env, jclass, jlong h, jfloatArray jids) {
    g_error.clear();
    Voice* v = FromHandle(h);
    if (v == nullptr || v->inputNames.empty()) { g_error = "no model"; return nullptr; }
    if (v->outputNames.size() < 3) { g_error = "nakdimon model needs 3 outputs"; return nullptr; }

    const jsize n = env->GetArrayLength(jids);
    if (n <= 0) return env->NewIntArray(0);
    std::vector<float> ids(static_cast<size_t>(n));
    env->GetFloatArrayRegion(jids, 0, n, ids.data());

    // סדר הראשים לפי שם (N, D, S), ואם אין שמות כאלה - לפי הסדר במודל
    const char* wanted[3] = {"N", "D", "S"};
    std::vector<const char*> outNames;
    for (const char* w : wanted) {
        for (const auto& name : v->outputNames) if (name == w) { outNames.push_back(name.c_str()); break; }
    }
    if (outNames.size() != 3) {
        outNames.clear();
        for (size_t i = 0; i < 3; ++i) outNames.push_back(v->outputNames[i].c_str());
    }

    OrtMemoryInfo* mem = nullptr;
    if (!Ok(Api()->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mem))) return nullptr;
    OrtValue* in = nullptr;
    int64_t shape[2] = {1, n};
    const char* inName = v->inputNames[0].c_str();
    OrtValue* outs[3] = {nullptr, nullptr, nullptr};
    jintArray result = nullptr;
    if (Ok(Api()->CreateTensorWithDataAsOrtValue(mem, ids.data(), ids.size() * sizeof(float), shape, 2,
                                                 ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in)) &&
        Ok(Api()->Run(v->session, nullptr, &inName, &in, 1, outNames.data(), 3, outs))) {
        std::vector<jint> best(static_cast<size_t>(n) * 3, 0);
        bool ok = true;
        for (int head = 0; head < 3 && ok; ++head) {
            float* data = nullptr;
            OrtTensorTypeAndShapeInfo* info = nullptr;
            size_t count = 0;
            ok = Ok(Api()->GetTensorMutableData(outs[head], reinterpret_cast<void**>(&data))) &&
                 Ok(Api()->GetTensorTypeAndShape(outs[head], &info)) &&
                 Ok(Api()->GetTensorShapeElementCount(info, &count));
            if (info) Api()->ReleaseTensorTypeAndShapeInfo(info);
            if (!ok) break;
            const size_t k = count / static_cast<size_t>(n);
            if (k == 0 || k * static_cast<size_t>(n) != count) { g_error = "unexpected output shape"; ok = false; break; }
            for (jsize i = 0; i < n; ++i) {
                const float* row = data + static_cast<size_t>(i) * k;
                size_t arg = 0;
                for (size_t j = 1; j < k; ++j) if (row[j] > row[arg]) arg = j;
                best[static_cast<size_t>(head) * n + i] = static_cast<jint>(arg);
            }
        }
        if (ok) {
            result = env->NewIntArray(static_cast<jsize>(best.size()));
            if (result) env->SetIntArrayRegion(result, 0, static_cast<jsize>(best.size()), best.data());
        }
    }
    for (OrtValue* o : outs) if (o) Api()->ReleaseValue(o);
    if (in) Api()->ReleaseValue(in);
    Api()->ReleaseMemoryInfo(mem);
    return result;
}

JNIEXPORT jstring JNICALL
Java_il_hakarian_lite_Native_lastError(JNIEnv* env, jclass) {
    return env->NewStringUTF(g_error.c_str());
}

JNIEXPORT void JNICALL
Java_il_hakarian_lite_Native_free(JNIEnv*, jclass, jlong h) {
    Voice* v = FromHandle(h);
    if (v == nullptr) return;
    if (v->session) Api()->ReleaseSession(v->session);
    delete v;
}

}  // extern "C"
