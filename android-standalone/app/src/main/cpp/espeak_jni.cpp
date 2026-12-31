// Thin JNI bridge to eSpeak NG: init + "text -> IPA phonemes" (same loop as the espeak CLI's -q --ipa).
#include <jni.h>
#include <string>
#include <android/log.h>
#include <espeak-ng/speak_lib.h>

#define TAG "EspeakJni"

extern "C" JNIEXPORT jint JNICALL
Java_com_example_hebrewttslocal_tts_Espeak_nativeInit(JNIEnv* env, jobject, jstring dataPath) {
    const char* path = env->GetStringUTFChars(dataPath, nullptr);
    int sampleRate = espeak_Initialize(AUDIO_OUTPUT_SYNCHRONOUS, 0, path, espeakINITIALIZE_DONT_EXIT);
    env->ReleaseStringUTFChars(dataPath, path);
    if (sampleRate < 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "espeak_Initialize failed");
        return sampleRate;
    }
    if (espeak_SetVoiceByName("en-us") != EE_OK) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "espeak_SetVoiceByName(en-us) failed");
        return -2;
    }
    return sampleRate > 0 ? sampleRate : 1;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_hebrewttslocal_tts_Espeak_nativePhonemize(JNIEnv* env, jobject, jstring text) {
    const char* utf = env->GetStringUTFChars(text, nullptr);
    std::string input(utf);
    env->ReleaseStringUTFChars(text, utf);

    std::string out;
    const void* p = input.c_str();
    bool first = true;
    while (p != nullptr) {
        const char* ph = espeak_TextToPhonemes(&p, espeakCHARS_UTF8, 0x02 /* IPA */);
        if (ph != nullptr && *ph != '\0') {
            if (!first) out += ' ';
            out += ph;
            first = false;
        }
    }
    out += ' ';   // phonemizer (used by the server) ends every line with a word separator
    return env->NewStringUTF(out.c_str());
}
