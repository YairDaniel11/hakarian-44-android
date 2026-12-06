// זיהוי דיבור זורם (streaming) בעברית: zipformer2 transducer (ivrit-ai/zipformer2-66m-streaming-he, יצוא sherpa-onnx int8).
// העתקה של scratchpad/zipf_scripts/ref.py (שנבדק מול sherpa-onnx ו-kaldi-native-fbank):
//  1. fbank בסגנון kaldi: 80 ערוצים, חלון povey 25ms, צעד 10ms, preemph 0.97, הסרת DC, snip_edges=false,
//     דגימות בטווח [-1,1] (בלי הכפלה ב-32768 - כמו sherpa עם normalize_samples).
//  2. encoder על חלונות של T=141 פריימים, התקדמות של decode_chunk_len=128, עם מצבים (states) שעוברים בין חלונות.
//  3. פענוח חמדני: joiner(encoder_out[t], decoder_out) -> argmax; טוקן שאינו blank(0) מעדכן את ה-decoder.
#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <string>
#include <vector>
#include "onnxruntime_c_api.h"

#define LOG_TAG "HakarianAsr"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

const OrtApi* Api() {
    static const OrtApi* api = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    return api;
}

std::string g_asrError;
OrtEnv* g_asrEnv = nullptr;

bool Ok(OrtStatus* st) {
    if (st == nullptr) return true;
    g_asrError = Api()->GetErrorMessage(st);
    Api()->ReleaseStatus(st);
    return false;
}

int64_t NowNs() {
    timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

std::string JStr(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

// ---------- fbank (kaldi) ----------

const double kPi = 3.14159265358979323846;
const int kSr = 16000, kWin = 400, kShift = 160, kFft = 512, kMel = 80;

double MelScale(double f) { return 1127.0 * std::log(1.0 + f / 700.0); }

struct Fbank {
    std::vector<float> povey;            // kWin
    std::vector<float> bank;             // kMel * (kFft/2)
    std::vector<int> binLo, binHi;       // לכל פילטר: [lo, hi) - התדרים שמשקלם אינו אפס
    std::vector<float> cosT, sinT;       // twiddles kFft/2
    std::vector<int> rev;                // bit reversal kFft

    Fbank() {
        povey.resize(kWin);
        for (int i = 0; i < kWin; ++i)
            povey[i] = static_cast<float>(std::pow(0.5 - 0.5 * std::cos(2.0 * kPi * i / (kWin - 1)), 0.85));
        const int nb = kFft / 2;
        bank.assign(static_cast<size_t>(kMel) * nb, 0.f);
        const double ml = MelScale(20.0), mh = MelScale(kSr / 2.0 - 400.0);
        const double dm = (mh - ml) / (kMel + 1);
        for (int b = 0; b < kMel; ++b) {
            const double l = ml + b * dm, c = ml + (b + 1) * dm, r = ml + (b + 2) * dm;
            for (int i = 0; i < nb; ++i) {
                const double m = MelScale(static_cast<double>(kSr) / kFft * i);
                if (m > l && m < r)
                    bank[static_cast<size_t>(b) * nb + i] =
                            static_cast<float>(m <= c ? (m - l) / (c - l) : (r - m) / (r - c));
            }
        }
        // לכל פילטר רק טווח קטן של תדרים אינו אפס - שומרים את הטווח כדי לא לעבור על כל 256 התדרים
        binLo.assign(kMel, 0);
        binHi.assign(kMel, 0);
        for (int b = 0; b < kMel; ++b) {
            const float* w = &bank[static_cast<size_t>(b) * nb];
            int lo = 0, hi = nb;
            while (lo < nb && w[lo] == 0.f) ++lo;
            while (hi > lo && w[hi - 1] == 0.f) --hi;
            binLo[b] = lo;
            binHi[b] = hi;
        }
        cosT.resize(nb); sinT.resize(nb);
        for (int i = 0; i < nb; ++i) {
            cosT[i] = static_cast<float>(std::cos(-2.0 * kPi * i / kFft));
            sinT[i] = static_cast<float>(std::sin(-2.0 * kPi * i / kFft));
        }
        rev.resize(kFft);
        int bits = 0;
        while ((1 << bits) < kFft) ++bits;
        for (int i = 0; i < kFft; ++i) {
            int r = 0;
            for (int k = 0; k < bits; ++k) if (i & (1 << k)) r |= 1 << (bits - 1 - k);
            rev[i] = r;
        }
    }

    // פריים i מתוך wav[0..n): out[kMel]
    void Frame(const float* wav, int n, int i, float* out) const {
        float x[kWin];
        const int st = i * kShift + kShift / 2 - kWin / 2;
        double mean = 0;
        for (int j = 0; j < kWin; ++j) {
            int s = st + j;
            if (s < 0) s = -s - 1;
            if (s >= n) s = 2 * n - 1 - s;
            if (s < 0) s = 0;  // הגנה לקלט קצר מאוד
            x[j] = wav[s];
            mean += x[j];
        }
        mean /= kWin;
        for (int j = 0; j < kWin; ++j) x[j] -= static_cast<float>(mean);
        for (int j = kWin - 1; j > 0; --j) x[j] -= 0.97f * x[j - 1];
        x[0] -= 0.97f * x[0];
        float re[kFft], im[kFft];
        for (int j = 0; j < kFft; ++j) {
            const int r = rev[j];
            re[j] = r < kWin ? x[r] * povey[r] : 0.f;
            im[j] = 0.f;
        }
        for (int len = 2; len <= kFft; len <<= 1) {
            const int half = len >> 1, step = kFft / len;
            for (int s = 0; s < kFft; s += len) {
                for (int k = 0; k < half; ++k) {
                    const float wr = cosT[k * step], wi = sinT[k * step];
                    const int a = s + k, b = a + half;
                    const float tr = re[b] * wr - im[b] * wi;
                    const float ti = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - tr; im[b] = im[a] - ti;
                    re[a] += tr; im[a] += ti;
                }
            }
        }
        const int nb = kFft / 2;
        float pw[kFft / 2];
        for (int k = 0; k < nb; ++k) pw[k] = re[k] * re[k] + im[k] * im[k];
        const float eps = 1.1920929e-07f;  // FLT_EPSILON
        for (int b = 0; b < kMel; ++b) {
            const float* w = &bank[static_cast<size_t>(b) * nb];
            double e = 0;
            for (int k = binLo[b]; k < binHi[b]; ++k) e += w[k] * pw[k];
            out[b] = std::log(std::max(static_cast<float>(e), eps));
        }
    }

    static int FramesReady(int n, bool finished) {
        int nf = (n + kShift / 2) / kShift;
        if (finished) return nf;
        while (nf > 0 && (nf - 1) * kShift + kShift / 2 - kWin / 2 + kWin > n) --nf;
        return nf;
    }
};

// ---------- model ----------

struct TensorSpec {
    std::string name;
    ONNXTensorElementDataType type;
    std::vector<int64_t> shape;  // ממדים דינמיים (-1) מוחלפים ב-1
};

struct Asr {
    OrtSession* enc = nullptr;
    OrtSession* dec = nullptr;
    OrtSession* joi = nullptr;
    OrtMemoryInfo* mem = nullptr;
    std::vector<TensorSpec> encIn;       // [0] = x, השאר מצבים
    std::vector<std::string> encOut;     // [0] = encoder_out, השאר מצבים חדשים
    int T = 141, chunkShift = 128, joinerDim = 512, vocab = 0;
    Fbank fb;

    // מצב זרם
    std::vector<OrtValue*> states;
    std::vector<float> wav;
    std::vector<float> feats;            // numFrames * kMel
    int numFrames = 0, processed = 0;
    bool finished = false;
    std::vector<int64_t> hyp;            // מתחיל ב-2 blanks (context_size=2)
    std::vector<float> decOut;
    // מדידות
    int chunks = 0;
    int64_t encNs = 0, decodeNs = 0, maxChunkNs = 0, featNs = 0;
};

Asr* FromHandle(jlong h) { return reinterpret_cast<Asr*>(static_cast<intptr_t>(h)); }

OrtSession* OpenSession(const std::string& path, int threads) {
    OrtSessionOptions* so = nullptr;
    if (!Ok(Api()->CreateSessionOptions(&so))) return nullptr;
    OrtSession* s = nullptr;
    if (Ok(Api()->SetIntraOpNumThreads(so, threads > 0 ? threads : 1)) &&
        Ok(Api()->SetInterOpNumThreads(so, 1)) &&
        Ok(Api()->SetSessionGraphOptimizationLevel(so, ORT_ENABLE_ALL)) &&
        Ok(Api()->DisableCpuMemArena(so)) &&
        Ok(Api()->DisableMemPattern(so))) {
        if (!Ok(Api()->CreateSession(g_asrEnv, path.c_str(), so, &s))) {
            g_asrError = path + ": " + g_asrError;
            s = nullptr;
        }
    }
    Api()->ReleaseSessionOptions(so);
    return s;
}

std::string Meta(OrtSession* s, const char* key) {
    OrtModelMetadata* md = nullptr;
    OrtAllocator* alloc = nullptr;
    std::string out;
    if (!Ok(Api()->GetAllocatorWithDefaultOptions(&alloc)) || !Ok(Api()->SessionGetModelMetadata(s, &md))) return out;
    char* v = nullptr;
    if (Ok(Api()->ModelMetadataLookupCustomMetadataMap(md, alloc, key, &v)) && v != nullptr) {
        out = v;
        Ok(Api()->AllocatorFree(alloc, v));
    }
    Api()->ReleaseModelMetadata(md);
    return out;
}

bool ReadInputs(OrtSession* s, std::vector<TensorSpec>& out) {
    OrtAllocator* alloc = nullptr;
    if (!Ok(Api()->GetAllocatorWithDefaultOptions(&alloc))) return false;
    size_t n = 0;
    if (!Ok(Api()->SessionGetInputCount(s, &n))) return false;
    for (size_t i = 0; i < n; ++i) {
        TensorSpec spec;
        char* name = nullptr;
        if (!Ok(Api()->SessionGetInputName(s, i, alloc, &name))) return false;
        spec.name = name;
        Ok(Api()->AllocatorFree(alloc, name));
        OrtTypeInfo* ti = nullptr;
        if (!Ok(Api()->SessionGetInputTypeInfo(s, i, &ti))) return false;
        const OrtTensorTypeAndShapeInfo* tsi = nullptr;
        size_t nd = 0;
        bool ok = Ok(Api()->CastTypeInfoToTensorInfo(ti, &tsi)) && tsi != nullptr &&
                  Ok(Api()->GetTensorElementType(tsi, &spec.type)) &&
                  Ok(Api()->GetDimensionsCount(tsi, &nd));
        if (ok) {
            spec.shape.resize(nd);
            ok = Ok(Api()->GetDimensions(tsi, spec.shape.data(), nd));
            for (auto& d : spec.shape) if (d < 0) d = 1;
        }
        Api()->ReleaseTypeInfo(ti);
        if (!ok) { if (g_asrError.empty()) g_asrError = "bad input " + spec.name; return false; }
        out.push_back(spec);
    }
    return true;
}

bool ReadOutputNames(OrtSession* s, std::vector<std::string>& out) {
    OrtAllocator* alloc = nullptr;
    if (!Ok(Api()->GetAllocatorWithDefaultOptions(&alloc))) return false;
    size_t n = 0;
    if (!Ok(Api()->SessionGetOutputCount(s, &n))) return false;
    for (size_t i = 0; i < n; ++i) {
        char* name = nullptr;
        if (!Ok(Api()->SessionGetOutputName(s, i, alloc, &name))) return false;
        out.emplace_back(name);
        Ok(Api()->AllocatorFree(alloc, name));
    }
    return true;
}

void ReleaseStates(Asr* a) {
    for (OrtValue* v : a->states) if (v) Api()->ReleaseValue(v);
    a->states.clear();
}

bool RunDecoder(Asr* a) {
    int64_t y[2] = {a->hyp[a->hyp.size() - 2], a->hyp[a->hyp.size() - 1]};
    int64_t shape[2] = {1, 2};
    OrtValue* in = nullptr;
    OrtValue* out = nullptr;
    const char* inName = "y";
    const char* outName = "decoder_out";
    bool ok = Ok(Api()->CreateTensorWithDataAsOrtValue(a->mem, y, sizeof(y), shape, 2,
                                                       ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in)) &&
              Ok(Api()->Run(a->dec, nullptr, &inName, &in, 1, &outName, 1, &out));
    if (ok) {
        float* d = nullptr;
        ok = Ok(Api()->GetTensorMutableData(out, reinterpret_cast<void**>(&d)));
        if (ok) a->decOut.assign(d, d + a->joinerDim);
    }
    if (out) Api()->ReleaseValue(out);
    if (in) Api()->ReleaseValue(in);
    return ok;
}

bool ResetStream(Asr* a) {
    ReleaseStates(a);
    a->wav.clear();
    a->feats.clear();
    a->numFrames = a->processed = 0;
    a->finished = false;
    a->hyp.assign(2, 0);
    a->chunks = 0;
    a->encNs = a->decodeNs = a->maxChunkNs = a->featNs = 0;
    OrtAllocator* alloc = nullptr;
    if (!Ok(Api()->GetAllocatorWithDefaultOptions(&alloc))) return false;
    for (size_t i = 1; i < a->encIn.size(); ++i) {
        const TensorSpec& sp = a->encIn[i];
        OrtValue* v = nullptr;
        if (!Ok(Api()->CreateTensorAsOrtValue(alloc, sp.shape.data(), sp.shape.size(), sp.type, &v))) return false;
        a->states.push_back(v);
        void* data = nullptr;
        OrtTensorTypeAndShapeInfo* info = nullptr;
        size_t count = 0;
        if (!Ok(Api()->GetTensorMutableData(v, &data)) || !Ok(Api()->GetTensorTypeAndShape(v, &info))) return false;
        bool ok = Ok(Api()->GetTensorShapeElementCount(info, &count));
        Api()->ReleaseTensorTypeAndShapeInfo(info);
        if (!ok) return false;
        const size_t el = sp.type == ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64 ? 8 : 4;
        std::memset(data, 0, count * el);
    }
    return RunDecoder(a);
}

// מריץ את ה-encoder על חלון אחד ומפענח
bool RunChunk(Asr* a) {
    const int64_t t0 = NowNs();
    int64_t xShape[3] = {1, a->T, kMel};
    OrtValue* x = nullptr;
    if (!Ok(Api()->CreateTensorWithDataAsOrtValue(a->mem, &a->feats[static_cast<size_t>(a->processed) * kMel],
                                                  static_cast<size_t>(a->T) * kMel * sizeof(float), xShape, 3,
                                                  ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &x))) return false;
    std::vector<const char*> inNames, outNames;
    std::vector<const OrtValue*> inVals;
    inNames.push_back(a->encIn[0].name.c_str());
    inVals.push_back(x);
    for (size_t i = 1; i < a->encIn.size(); ++i) {
        inNames.push_back(a->encIn[i].name.c_str());
        inVals.push_back(a->states[i - 1]);
    }
    for (const auto& n : a->encOut) outNames.push_back(n.c_str());
    std::vector<OrtValue*> outs(a->encOut.size(), nullptr);
    bool ok = Ok(Api()->Run(a->enc, nullptr, inNames.data(), inVals.data(), inVals.size(),
                            outNames.data(), outNames.size(), outs.data()));
    Api()->ReleaseValue(x);
    if (!ok) { for (OrtValue* v : outs) if (v) Api()->ReleaseValue(v); return false; }
    // מצבים חדשים במקום הישנים
    ReleaseStates(a);
    for (size_t i = 1; i < outs.size(); ++i) a->states.push_back(outs[i]);
    const int64_t t1 = NowNs();

    OrtValue* eo = outs[0];
    float* e = nullptr;
    OrtTensorTypeAndShapeInfo* info = nullptr;
    int64_t dims[3] = {0, 0, 0};
    size_t nd = 0;
    ok = Ok(Api()->GetTensorMutableData(eo, reinterpret_cast<void**>(&e))) &&
         Ok(Api()->GetTensorTypeAndShape(eo, &info)) && Ok(Api()->GetDimensionsCount(info, &nd)) && nd == 3 &&
         Ok(Api()->GetDimensions(info, dims, 3));
    if (info) Api()->ReleaseTensorTypeAndShapeInfo(info);
    if (ok && dims[2] != a->joinerDim) { g_asrError = "encoder_out dim mismatch"; ok = false; }

    int64_t jShape[2] = {1, a->joinerDim};
    const char* jIn[2] = {"encoder_out", "decoder_out"};
    const char* jOut = "logit";
    for (int64_t t = 0; ok && t < dims[1]; ++t) {
        OrtValue* jv[2] = {nullptr, nullptr};
        OrtValue* lg = nullptr;
        ok = Ok(Api()->CreateTensorWithDataAsOrtValue(a->mem, e + t * a->joinerDim, a->joinerDim * sizeof(float),
                                                      jShape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &jv[0])) &&
             Ok(Api()->CreateTensorWithDataAsOrtValue(a->mem, a->decOut.data(), a->joinerDim * sizeof(float),
                                                      jShape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &jv[1])) &&
             Ok(Api()->Run(a->joi, nullptr, jIn, jv, 2, &jOut, 1, &lg));
        int best = 0;
        if (ok) {
            float* l = nullptr;
            ok = Ok(Api()->GetTensorMutableData(lg, reinterpret_cast<void**>(&l)));
            if (ok) for (int k = 1; k < a->vocab; ++k) if (l[k] > l[best]) best = k;
        }
        if (lg) Api()->ReleaseValue(lg);
        if (jv[0]) Api()->ReleaseValue(jv[0]);
        if (jv[1]) Api()->ReleaseValue(jv[1]);
        if (ok && best != 0) {
            a->hyp.push_back(best);
            ok = RunDecoder(a);
        }
    }
    Api()->ReleaseValue(eo);
    const int64_t t2 = NowNs();
    a->processed += a->chunkShift;
    a->chunks++;
    a->encNs += t1 - t0;
    a->decodeNs += t2 - t1;
    if (t2 - t0 > a->maxChunkNs) a->maxChunkNs = t2 - t0;
    return ok;
}

bool Pump(Asr* a) {
    const int64_t t0 = NowNs();
    const int n = static_cast<int>(a->wav.size());
    const int ready = Fbank::FramesReady(n, a->finished);
    if (ready > a->numFrames) {
        a->feats.resize(static_cast<size_t>(ready) * kMel);
        for (int i = a->numFrames; i < ready; ++i) a->fb.Frame(a->wav.data(), n, i, &a->feats[static_cast<size_t>(i) * kMel]);
        a->numFrames = ready;
    }
    a->featNs += NowNs() - t0;
    while (a->processed + a->T < a->numFrames) {
        if (!RunChunk(a)) return false;
    }
    return true;
}

void FreeAsr(Asr* a) {
    if (!a) return;
    ReleaseStates(a);
    if (a->enc) Api()->ReleaseSession(a->enc);
    if (a->dec) Api()->ReleaseSession(a->dec);
    if (a->joi) Api()->ReleaseSession(a->joi);
    if (a->mem) Api()->ReleaseMemoryInfo(a->mem);
    delete a;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_il_hakarian_lite_Native_asrLoad(JNIEnv* env, jclass, jstring jdir, jint threads) {
    g_asrError.clear();
    if (Api() == nullptr) { g_asrError = "ORT API version mismatch"; return 0; }
    const std::string dir = JStr(env, jdir);
    if (g_asrEnv == nullptr && !Ok(Api()->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "hakarian-asr", &g_asrEnv))) return 0;
    Asr* a = new Asr();
    bool ok = Ok(Api()->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &a->mem));
    if (ok) ok = (a->enc = OpenSession(dir + "/encoder.int8.onnx", threads)) != nullptr;
    if (ok) ok = (a->dec = OpenSession(dir + "/decoder.int8.onnx", 1)) != nullptr;
    if (ok) ok = (a->joi = OpenSession(dir + "/joiner.int8.onnx", 1)) != nullptr;
    if (ok) ok = ReadInputs(a->enc, a->encIn) && ReadOutputNames(a->enc, a->encOut);
    if (ok && (a->encIn.empty() || a->encIn[0].name != "x" || a->encOut.size() != a->encIn.size())) {
        g_asrError = "unexpected encoder inputs/outputs";
        ok = false;
    }
    if (ok) {
        const std::string t = Meta(a->enc, "T"), c = Meta(a->enc, "decode_chunk_len");
        const std::string v = Meta(a->dec, "vocab_size"), j = Meta(a->joi, "joiner_dim");
        if (!t.empty()) a->T = std::atoi(t.c_str());
        if (!c.empty()) a->chunkShift = std::atoi(c.c_str());
        if (!j.empty()) a->joinerDim = std::atoi(j.c_str());
        a->vocab = v.empty() ? 0 : std::atoi(v.c_str());
        if (a->vocab <= 0 || a->T <= 0 || a->chunkShift <= 0 || a->joinerDim <= 0) {
            g_asrError = "bad model metadata";
            ok = false;
        }
    }
    if (ok) ok = ResetStream(a);
    if (!ok) { FreeAsr(a); return 0; }
    LOGI("asr loaded: T=%d shift=%d vocab=%d states=%zu", a->T, a->chunkShift, a->vocab, a->states.size());
    return static_cast<jlong>(reinterpret_cast<intptr_t>(a));
}

JNIEXPORT jboolean JNICALL
Java_il_hakarian_lite_Native_asrReset(JNIEnv*, jclass, jlong h) {
    g_asrError.clear();
    Asr* a = FromHandle(h);
    return (a && ResetStream(a)) ? JNI_TRUE : JNI_FALSE;
}

/** מוסיף דגימות (16kHz, 16 ביט) ומעבד כל חלון שמוכן. finished=true מוסיף 1.5 שניות שקט ומסיים. */
JNIEXPORT jboolean JNICALL
Java_il_hakarian_lite_Native_asrAccept(JNIEnv* env, jclass, jlong h, jshortArray jpcm, jint n, jboolean fin) {
    g_asrError.clear();
    Asr* a = FromHandle(h);
    if (!a) { g_asrError = "no asr"; return JNI_FALSE; }
    if (a->finished) return JNI_TRUE;
    if (jpcm != nullptr && n > 0) {
        std::vector<jshort> buf(static_cast<size_t>(n));
        env->GetShortArrayRegion(jpcm, 0, n, buf.data());
        const size_t old = a->wav.size();
        a->wav.resize(old + static_cast<size_t>(n));
        for (int i = 0; i < n; ++i) a->wav[old + i] = buf[i] / 32768.0f;
    }
    if (fin) {
        a->wav.resize(a->wav.size() + static_cast<size_t>(kSr) * 3 / 2, 0.f);
        a->finished = true;
    }
    return Pump(a) ? JNI_TRUE : JNI_FALSE;
}

/** הטוקנים שזוהו עד עכשיו (בלי ה-blanks ההתחלתיים). */
JNIEXPORT jintArray JNICALL
Java_il_hakarian_lite_Native_asrTokens(JNIEnv* env, jclass, jlong h) {
    Asr* a = FromHandle(h);
    const jsize n = a ? static_cast<jsize>(a->hyp.size() - 2) : 0;
    jintArray out = env->NewIntArray(n);
    if (out && n > 0) {
        std::vector<jint> t(static_cast<size_t>(n));
        for (jsize i = 0; i < n; ++i) t[i] = static_cast<jint>(a->hyp[i + 2]);
        env->SetIntArrayRegion(out, 0, n, t.data());
    }
    return out;
}

/** {חלונות, ms encoder, ms פענוח, ms חלון מקסימלי, ms מאפיינים, דגימות} */
JNIEXPORT jlongArray JNICALL
Java_il_hakarian_lite_Native_asrStats(JNIEnv* env, jclass, jlong h) {
    Asr* a = FromHandle(h);
    jlong v[6] = {0, 0, 0, 0, 0, 0};
    if (a) {
        v[0] = a->chunks;
        v[1] = a->encNs / 1000000;
        v[2] = a->decodeNs / 1000000;
        v[3] = a->maxChunkNs / 1000000;
        v[4] = a->featNs / 1000000;
        v[5] = static_cast<jlong>(a->wav.size());
    }
    jlongArray out = env->NewLongArray(6);
    if (out) env->SetLongArrayRegion(out, 0, 6, v);
    return out;
}

JNIEXPORT jstring JNICALL
Java_il_hakarian_lite_Native_asrError(JNIEnv* env, jclass) {
    return env->NewStringUTF(g_asrError.c_str());
}

JNIEXPORT void JNICALL
Java_il_hakarian_lite_Native_asrFree(JNIEnv*, jclass, jlong h) {
    FreeAsr(FromHandle(h));
}

}  // extern "C"
