#include <jni.h>
#include <transcribe.h>
#include <transcribe/parakeet.h>

#include <cstdint>

namespace {
constexpr int max_packet = 5120;
constexpr uint64_t max_text = 1u << 20;

void fail(JNIEnv *env, const char *type, const char *message) {
    if (env->ExceptionCheck()) return;
    if (auto cls = env->FindClass(type)) env->ThrowNew(cls, message);
}

bool succeeded(JNIEnv *env, transcribe_status status) {
    if (status == TRANSCRIBE_OK) return true;
    const char *type;
    switch (status) {
        case TRANSCRIBE_ERR_ABORTED:
            type = "java/util/concurrent/CancellationException";
            break;
        case TRANSCRIBE_ERR_OOM:
            type = "io/github/trevarj/motd/ai/whisper/WhisperOutOfMemoryException";
            break;
        case TRANSCRIBE_ERR_FILE_NOT_FOUND:
            type = "io/github/trevarj/motd/ai/whisper/WhisperModelOpenException";
            break;
        case TRANSCRIBE_ERR_GGUF:
            type = "io/github/trevarj/motd/ai/whisper/WhisperCorruptModelException";
            break;
        case TRANSCRIBE_ERR_UNSUPPORTED_ARCH:
        case TRANSCRIBE_ERR_UNSUPPORTED_VARIANT:
            type = "io/github/trevarj/motd/ai/whisper/WhisperUnsupportedModelException";
            break;
        case TRANSCRIBE_ERR_INVALID_ARG:
        case TRANSCRIBE_ERR_UNSUPPORTED_LANGUAGE:
            type = "io/github/trevarj/motd/ai/whisper/WhisperInvalidRequestException";
            break;
        default:
            type = "io/github/trevarj/motd/ai/whisper/WhisperTranscriptionException";
    }
    fail(env, type, transcribe_status_string(status));
    return false;
}

// The runtime polls on the calling thread only. No local reference or JNIEnv
// survives an advance: a later packet may be dispatched on a different worker.
struct Cancellation {
    JNIEnv *env;
    jobject active;
    jmethodID get;
};

bool cancelled(void *data) {
    auto &check = *static_cast<Cancellation *>(data);
    return check.env->ExceptionCheck() || !check.env->CallBooleanMethod(check.active, check.get);
}

// Standard UTF-8 (not JNI modified UTF-8). Prefix length is in bytes, not
// UTF-16 chars. Only copy changed snapshots, while session-owned views live.
jbyteArray snapshot(JNIEnv *env, transcribe_session *session, bool final) {
    transcribe_stream_text text;
    transcribe_stream_text_init(&text);
    if (!succeeded(env, transcribe_stream_get_text(session, &text))) return nullptr;
    const auto committed = final ? text.full_text_bytes : text.committed_text_bytes;
    const auto partial = final ? 0 : text.tentative_text_bytes;
    if (committed > max_text || partial > max_text - committed) {
        fail(env, "io/github/trevarj/motd/ai/whisper/WhisperTranscriptionException", "Dictation exceeds text limit");
        return nullptr;
    }
    auto result = env->NewByteArray(static_cast<jsize>(4 + committed + partial));
    if (!result) return nullptr;
    const jbyte prefix[] = {static_cast<jbyte>(committed >> 24), static_cast<jbyte>(committed >> 16),
                            static_cast<jbyte>(committed >> 8), static_cast<jbyte>(committed)};
    env->SetByteArrayRegion(result, 0, 4, prefix);
    if (committed) env->SetByteArrayRegion(result, 4, static_cast<jsize>(committed),
        reinterpret_cast<const jbyte *>(final ? text.full_text : text.committed_text));
    if (partial) env->SetByteArrayRegion(result, static_cast<jsize>(4 + committed), static_cast<jsize>(partial),
        reinterpret_cast<const jbyte *>(text.tentative_text));
    return result;
}
} // namespace

#define JNI_METHOD(name) Java_io_github_trevarj_motd_ai_nemotron_NemotronRuntime_##name

extern "C" JNIEXPORT jlong JNICALL JNI_METHOD(nativeLoad)(JNIEnv *env, jobject, jstring path) {
    transcribe_model_load_params params;
    transcribe_model_load_params_init(&params);
    params.backend = TRANSCRIBE_BACKEND_CPU;
    transcribe_model *model = nullptr;
    const char *file = env->GetStringUTFChars(path, nullptr);
    if (!file) return 0;
    auto status = transcribe_model_load_file(file, &params, &model);
    env->ReleaseStringUTFChars(path, file);
    if (!succeeded(env, status)) return 0;
    if (!transcribe_model_accepts_ext_kind(model, TRANSCRIBE_EXT_SLOT_STREAM, TRANSCRIBE_EXT_KIND_PARAKEET_STREAM)) {
        transcribe_model_free(model);
        succeeded(env, TRANSCRIBE_ERR_UNSUPPORTED_VARIANT);
        return 0;
    }
    return reinterpret_cast<jlong>(model);
}

extern "C" JNIEXPORT jlong JNICALL JNI_METHOD(nativeStart)(JNIEnv *env, jobject, jlong model, jint threads, jstring language) {
    transcribe_session_params config;
    transcribe_session_params_init(&config);
    config.n_threads = threads;
    transcribe_session *session = nullptr;
    if (!succeeded(env, transcribe_session_init(reinterpret_cast<transcribe_model *>(model), &config, &session))) return 0;
    transcribe_run_params run;
    transcribe_run_params_init(&run);
    run.timestamps = TRANSCRIBE_TIMESTAMPS_NONE;
    run.keep_special_tags = false;
    transcribe_stream_params stream;
    transcribe_stream_params_init(&stream);
    transcribe_parakeet_stream_ext ext;
    transcribe_parakeet_stream_ext_init(&ext);
    ext.att_context_right = 6;
    stream.family = &ext.ext;
    run.language = env->GetStringUTFChars(language, nullptr);
    if (run.language) {
        auto status = transcribe_stream_begin(session, &run, &stream);
        env->ReleaseStringUTFChars(language, run.language);
        if (succeeded(env, status)) return reinterpret_cast<jlong>(session);
    }
    transcribe_session_free(session);
    return 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL JNI_METHOD(nativeAdvance)(JNIEnv *env, jobject, jlong handle, jshortArray packet, jobject active) {
    auto *session = reinterpret_cast<transcribe_session *>(handle);
    const bool final = packet == nullptr;
    int count = 0;
    float samples[max_packet];
    if (!final) {
        count = env->GetArrayLength(packet);
        if (count < 1 || count > max_packet) {
            succeeded(env, TRANSCRIBE_ERR_INVALID_ARG);
            return nullptr;
        }
        jshort pcm[max_packet];
        env->GetShortArrayRegion(packet, 0, count, pcm);
        if (env->ExceptionCheck()) return nullptr;
        for (int i = 0; i < count; ++i) samples[i] = pcm[i] * (1.0f / 32768.0f);
    }
    auto cls = env->GetObjectClass(active);
    if (!cls) return nullptr;
    Cancellation check{env, active, env->GetMethodID(cls, "getAsBoolean", "()Z")};
    if (!check.get) return nullptr;
    if (cancelled(&check)) {
        succeeded(env, TRANSCRIBE_ERR_ABORTED);
        return nullptr;
    }
    transcribe_stream_update update;
    transcribe_stream_update_init(&update);
    transcribe_set_abort_callback(session, cancelled, &check);
    auto status = final ? transcribe_stream_finalize(session, &update)
                        : transcribe_stream_feed(session, samples, count, &update);
    transcribe_set_abort_callback(session, nullptr, nullptr);
    if (!succeeded(env, status) || env->ExceptionCheck()) return nullptr;
    if (final && transcribe_was_truncated(session)) {
        succeeded(env, TRANSCRIBE_ERR_OUTPUT_TRUNCATED);
        return nullptr;
    }
    if (!final && !update.result_changed && !update.committed_changed && !update.tentative_changed) return nullptr;
    return snapshot(env, session, final);
}

extern "C" JNIEXPORT void JNICALL JNI_METHOD(nativeClose)(JNIEnv *, jobject, jlong session) {
    transcribe_session_free(reinterpret_cast<transcribe_session *>(session));
}

extern "C" JNIEXPORT void JNICALL JNI_METHOD(nativeUnload)(JNIEnv *, jobject, jlong model) {
    transcribe_model_free(reinterpret_cast<transcribe_model *>(model));
}
