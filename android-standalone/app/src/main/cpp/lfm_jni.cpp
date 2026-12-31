// LFM3-Audio text-to-speech through llama.cpp. Follows tools/tts/tts.cpp, but streams each frame.
#include <jni.h>
#include <atomic>
#include <string>
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

namespace {
struct Lfm {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    mtmd_context *mm = nullptr;
    mtmd_helper_gen_audio *gen = nullptr;
    ~Lfm() {
        if (gen) mtmd_helper_gen_audio_free(gen);
        if (mm) mtmd_free(mm);
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};

void fail(JNIEnv *env, const char *msg) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), msg);
}

std::string utf8(JNIEnv *env, jbyteArray a) {       // byte[] because NewStringUTF is not real UTF-8
    std::string s(env->GetArrayLength(a), '\0');
    env->GetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<jbyte *>(&s[0]));
    return s;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_hebrewttslocal_tts_Lfm3Native_load(JNIEnv *env, jobject, jbyteArray modelPath,
                                                    jbyteArray mmprojPath, jint threads) {
    llama_backend_init();
    auto *l = new Lfm();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    l->model = llama_model_load_from_file(utf8(env, modelPath).c_str(), mp);
    if (l->model) {
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = 2048;
        cp.n_batch = 512;
        cp.n_ubatch = 512;
        cp.n_threads = threads;
        cp.n_threads_batch = threads;
        cp.embeddings = true;          // the audio decoder needs the hidden states
        l->ctx = llama_init_from_model(l->model, cp);
    }
    if (l->ctx) {
        mtmd_context_params p = mtmd_context_params_default();
        p.use_gpu = false;
        p.n_threads = threads;
        l->mm = mtmd_init_from_file(utf8(env, mmprojPath).c_str(), l->model, p);
    }
    if (l->mm && mtmd_gen_audio_get_info(l->mm).type == MTMD_GEN_AUDIO_TYPE_LFM3A) {
        l->gen = mtmd_helper_gen_audio_init(l->ctx, l->mm);
    }
    if (!l->gen) {
        delete l;
        fail(env, "Could not load LFM3 (damaged download or not enough memory)");
        return 0;
    }
    return reinterpret_cast<jlong>(l);
}

// sink.onAudio(float[] pcm24k) returns false to stop
extern "C" JNIEXPORT void JNICALL
Java_com_example_hebrewttslocal_tts_Lfm3Native_speak(JNIEnv *env, jobject, jlong handle, jbyteArray prompt,
                                                     jint maxFrames, jobject sink) {
    auto *l = reinterpret_cast<Lfm *>(handle);
    jmethodID onAudio = env->GetMethodID(env->GetObjectClass(sink), "onAudio", "([F)Z");
    if (!onAudio) return;

    llama_memory_clear(llama_get_memory(l->ctx), true);       // every utterance starts from position 0
    mtmd_helper_gen_audio_reset(l->gen);
    const std::string text = utf8(env, prompt);
    mtmd_helper_gen_audio_inp inp = mtmd_helper_gen_audio_inp_default();
    inp.stream = true;
    inp.seq_id = 0;
    inp.prompt = text.c_str();
    inp.prompt_len = text.size();
    inp.out_type = MTMD_HELPER_GEN_AUDIO_OUTTYPE_PCM;
    if (mtmd_helper_gen_audio_set_input(l->gen, &inp) != 0) return fail(env, "LFM3 rejected the text");

    int32_t left;
    while ((left = mtmd_helper_gen_audio_step_prompt(l->gen, 512)) > 0) {}
    if (left < 0) return fail(env, "LFM3 prompt processing failed");

    auto emit = [&]() -> bool {
        int32_t rate = 0;
        const char *data = nullptr;
        size_t bytes = 0;
        int64_t samples = 0;
        if (mtmd_helper_gen_audio_get_output(l->gen, &rate, &data, &bytes, &samples) != 0) return false;
        if (bytes == 0) return true;
        const jsize n = (jsize) (bytes / sizeof(float));
        jfloatArray a = env->NewFloatArray(n);
        if (!a) return false;
        env->SetFloatArrayRegion(a, 0, n, reinterpret_cast<const float *>(data));
        const bool more = env->CallBooleanMethod(sink, onAudio, a);
        env->DeleteLocalRef(a);
        return more && !env->ExceptionCheck();
    };

    const float *state = llama_get_embeddings_ith(l->ctx, -1);
    bool stop = false;
    for (int frame = 0; !stop && frame < maxFrames; frame++) {
        const float *next = nullptr;
        // TTS generates audio only, so there is no text token to sample
        if (mtmd_helper_gen_audio_step_gen(l->gen, LLAMA_TOKEN_NULL, state, &next, &stop) != 0) {
            return fail(env, "LFM3 generation failed");
        }
        if (!next) break;
        state = next;
        if (!emit()) return;
    }
    if (mtmd_helper_gen_audio_flush(l->gen) == 0) emit();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_hebrewttslocal_tts_Lfm3Native_free(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Lfm *>(handle);
}
