#include <jni.h>
#include <string>
#include <vector>
#include <memory>
#include <android/log.h>

#define LOG_TAG "VaaniNmtJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#ifdef HAVE_CTRANSLATE2
#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>

struct NmtHandle {
    std::unique_ptr<ctranslate2::Translator> translator;
    sentencepiece::SentencePieceProcessor src_sp;
    sentencepiece::SentencePieceProcessor tgt_sp;
};
#else
struct NmtHandle {
    std::string model_dir;
};
#endif

extern "C" JNIEXPORT jlong JNICALL
Java_com_vaanilocal_app_ai_CTranslateNmtEngine_nativeInit(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jModelDir,
    jint intraThreads
) {
    const char* cModelDir = env->GetStringUTFChars(jModelDir, nullptr);
    std::string modelDir(cModelDir ? cModelDir : "");
    env->ReleaseStringUTFChars(jModelDir, cModelDir);

#ifdef HAVE_CTRANSLATE2
    try {
        auto handle = std::make_unique<NmtHandle>();
        ctranslate2::ReplicaPoolConfig poolConfig;
        poolConfig.num_threads_per_replica = intraThreads > 0 ? intraThreads : 2;
        handle->translator = std::make_unique<ctranslate2::Translator>(
            modelDir,
            ctranslate2::Device::CPU,
            ctranslate2::ComputeType::INT8,
            std::vector<int>{0},
            false,
            poolConfig
        );
        handle->src_sp.Load(modelDir + "/source.spm");
        handle->tgt_sp.Load(modelDir + "/target.spm");
        LOGI("Loaded CTranslate2 INT8 model from %s", modelDir.c_str());
        return reinterpret_cast<jlong>(handle.release());
    } catch (const std::exception& e) {
        LOGE("CTranslate2 init failed: %s", e.what());
        return 0L;
    }
#else
    auto handle = std::make_unique<NmtHandle>();
    handle->model_dir = modelDir;
    LOGI("Stub NMT initialized for %s (place prebuilt libctranslate2.so to enable)", modelDir.c_str());
    return reinterpret_cast<jlong>(handle.release());
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_vaanilocal_app_ai_CTranslateNmtEngine_nativeTranslate(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handlePtr,
    jstring jText,
    jint beamSize
) {
    if (handlePtr == 0L) {
        return env->NewStringUTF("");
    }
    const char* cText = env->GetStringUTFChars(jText, nullptr);
    std::string input(cText ? cText : "");
    env->ReleaseStringUTFChars(jText, cText);

    if (input.empty()) {
        return env->NewStringUTF("");
    }

#ifdef HAVE_CTRANSLATE2
    auto* handle = reinterpret_cast<NmtHandle*>(handlePtr);
    try {
        std::vector<std::string> tokens;
        handle->src_sp.Encode(input, &tokens);
        tokens.push_back("</s>");

        ctranslate2::TranslationOptions opts;
        opts.beam_size = beamSize > 0 ? beamSize : 1;
        opts.max_decoding_length = 96;

        auto results = handle->translator->translate_batch({tokens}, opts);
        if (results.empty() || results[0].output().empty()) {
            return env->NewStringUTF("");
        }
        std::string output;
        handle->tgt_sp.Decode(results[0].output(), &output);
        return env->NewStringUTF(output.c_str());
    } catch (const std::exception& e) {
        LOGE("Translation error: %s", e.what());
        return env->NewStringUTF("");
    }
#else
    // Stub echo fallback when prebuilt CTranslate2 libs are absent
    std::string stub = "[NMT-stub] " + input;
    return env->NewStringUTF(stub.c_str());
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_vaanilocal_app_ai_CTranslateNmtEngine_nativeRelease(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handlePtr
) {
    if (handlePtr != 0L) {
        auto* handle = reinterpret_cast<NmtHandle*>(handlePtr);
        delete handle;
    }
}
