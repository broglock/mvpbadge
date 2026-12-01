// Minimal JNI bridge to whisper.cpp for dev.badgeassistant.badge.audio.WhisperNative.
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <algorithm>
#include "whisper.h"

#define TAG "BadgeAssistant"

static float g_last_no_speech = 0.0f;

extern "C" JNIEXPORT jlong JNICALL
Java_dev_badgeassistant_badge_audio_WhisperNative_init(JNIEnv *env, jobject, jstring modelPath) {
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    __android_log_print(ANDROID_LOG_INFO, TAG, "whisper: init %s -> %p", path, ctx);
    env->ReleaseStringUTFChars(modelPath, path);
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_badgeassistant_badge_audio_WhisperNative_transcribe(JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint threads) {
    auto *ctx = reinterpret_cast<whisper_context *>(handle);
    if (ctx == nullptr) return nullptr;
    jsize n = env->GetArrayLength(samples);
    std::vector<float> pcm(n);
    env->GetFloatArrayRegion(samples, 0, n, pcm.data());

    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = threads;
    p.language = "en";
    p.translate = false;
    p.no_context = true;
    p.no_timestamps = true;
    p.single_segment = false;
    p.print_special = false;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_timestamps = false;
    p.suppress_blank = true;
    p.suppress_nst = true;

    if (whisper_full(ctx, p, pcm.data(), n) != 0) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "whisper: whisper_full failed");
        return nullptr;
    }
    std::string text;
    float noSpeech = 0.0f;
    const int segments = whisper_full_n_segments(ctx);
    for (int i = 0; i < segments; ++i) {
        text += whisper_full_get_segment_text(ctx, i);
        noSpeech = std::max(noSpeech, whisper_full_get_segment_no_speech_prob(ctx, i));
    }
    g_last_no_speech = segments > 0 ? noSpeech : 1.0f;
    return env->NewStringUTF(text.c_str());
}

extern "C" JNIEXPORT jfloat JNICALL
Java_dev_badgeassistant_badge_audio_WhisperNative_lastNoSpeechProb(JNIEnv *, jobject) {
    return g_last_no_speech;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_badgeassistant_badge_audio_WhisperNative_free(JNIEnv *, jobject, jlong handle) {
    auto *ctx = reinterpret_cast<whisper_context *>(handle);
    if (ctx != nullptr) whisper_free(ctx);
}
