#include "speech_jni.h"

#include <tinyasr.h>

#include <algorithm>
#include <array>
#include <cerrno>
#include <cstring>
#include <fcntl.h>
#include <mutex>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

using namespace motd_speech;

namespace {
constexpr size_t ASR_BYTES = 38257705;
constexpr size_t VAD_BYTES = 2204103;
constexpr size_t MODEL_BYTES = ASR_BYTES + VAD_BYTES;
constexpr int MAX_THREADS = 4;
constexpr uint32_t BEAM = 4;
constexpr char ENGLISH[] = "en";

using Model = std::unique_ptr<tinyasr_models, decltype(&tinyasr_free)>;
using Transcription = std::unique_ptr<tinyasr_file, decltype(&tinyasr_file_free)>;
std::mutex model_mutex;
Model resident(nullptr, tinyasr_free);
jlong resident_owner = 0;
int resident_threads = 1;

// Rust owns its decoded weights, so release the input mapping after load.
class MappedModel final {
public:
    explicit MappedModel(const std::string & path) {
        const int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NONBLOCK);
        if (fd < 0) throw Failure(Kind::OPEN, "Unable to open TinyASR model");
        struct stat st{};
        if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
            close(fd);
            throw Failure(Kind::OPEN, "Unable to read TinyASR model");
        }
        if (st.st_size != static_cast<off_t>(MODEL_BYTES)) {
            close(fd);
            if (st.st_size < static_cast<off_t>(MODEL_BYTES)) throw Failure(Kind::TRUNCATED, "TinyASR model is truncated");
            throw Failure(Kind::UNSUPPORTED, "TinyASR model length is unsupported");
        }
        mapping = mmap(nullptr, MODEL_BYTES, PROT_READ, MAP_PRIVATE, fd, 0);
        const int map_error = mapping == MAP_FAILED ? errno : 0;
        close(fd);
        if (mapping == MAP_FAILED) {
            if (map_error == ENOMEM) throw Failure(Kind::OOM, "Unable to map TinyASR model into memory");
            throw Failure(Kind::OPEN, "Unable to map TinyASR model");
        }
    }
    ~MappedModel() { munmap(mapping, MODEL_BYTES); }
    MappedModel(const MappedModel &) = delete;
    MappedModel & operator=(const MappedModel &) = delete;
    const uint8_t * data() const { return static_cast<const uint8_t *>(mapping); }

private:
    void * mapping;
};

jmethodID callback_method(JNIEnv * env, jobject callback, const char * name, const char * signature) {
    jclass cls = env->GetObjectClass(callback);
    if (!cls) return nullptr;
    jmethodID method = env->GetMethodID(cls, name, signature);
    env->DeleteLocalRef(cls);
    return method;
}
} // namespace

void motd_speech::unload_tinyasr(jlong owner) {
    std::lock_guard<std::mutex> lock(model_mutex);
    if (owner == 0 || owner == resident_owner) {
        resident.reset();
        resident_owner = 0;
    }
}

extern "C" JNIEXPORT void JNICALL Java_io_github_trevarj_motd_ai_whisper_TinyAsrRuntime_nativeLoad(
        JNIEnv * env, jobject, jlong id, jbyteArray path_bytes, jobject verify) {
    guard_void(env, [&] {
        const auto flag = flag_for(id);
        const auto path = bytes(env, path_bytes, MAX_PATH, Kind::OPEN,
                                "TinyASR model path is empty", "TinyASR model path is too long");
        std::lock_guard<std::mutex> lock(model_mutex);
        cancelled(flag);
        const MappedModel model(path);
        if (std::memcmp(model.data(), "TZF3", 4) != 0) {
            throw Failure(Kind::MAGIC, "File is not the supported TinyASR model");
        }
        // Fingerprint the exact mapped bytes before any model-controlled parsing in Rust.
        const auto test = callback_method(env, verify, "test", "(Ljava/lang/Object;)Z");
        if (!test) return;
        jobject buffer = env->NewDirectByteBuffer(const_cast<uint8_t *>(model.data()), MODEL_BYTES);
        if (!buffer) throw Failure(Kind::OOM, "Unable to access the mapped TinyASR model");
        const auto matches = env->CallBooleanMethod(verify, test, buffer);
        env->DeleteLocalRef(buffer);
        if (env->ExceptionCheck()) return;
        cancelled(flag);
        if (!matches) throw Failure(Kind::CORRUPT, "TinyASR model does not match the pinned model checksum");

        resident.reset();
        resident_owner = 0;
        std::array<char, 256> error{};
        Model loaded(tinyasr_load(model.data(), ASR_BYTES, model.data() + ASR_BYTES, VAD_BYTES,
                                  error.data(), error.size()), tinyasr_free);
        cancelled(flag);
        if (!loaded) throw Failure(Kind::CORRUPT, error[0] ? error.data() : "TinyASR could not load this model");
        resident = std::move(loaded);
        resident_owner = id;
        resident_threads = 1;
    });
}

extern "C" JNIEXPORT void JNICALL Java_io_github_trevarj_motd_ai_whisper_TinyAsrRuntime_nativeTranscribe(
        JNIEnv * env, jobject, jlong id, jbyteArray wav_path, jint threads, jobject progress, jobject piece) {
    guard_void(env, [&] {
        const auto flag = flag_for(id);
        const auto path = bytes(env, wav_path, MAX_PATH, Kind::AUDIO, "PCM WAV path is empty", "PCM WAV path is too long");
        if (threads < 1 || threads > MAX_THREADS) {
            throw Failure(Kind::REQUEST, "TinyASR thread count must be between 1 and 4");
        }
        const auto accept_progress = callback_method(env, progress, "accept", "(I)V");
        if (!accept_progress) return;
        const auto accept_piece = callback_method(env, piece, "accept", "(Ljava/lang/Object;)V");
        if (!accept_piece) return;

        std::lock_guard<std::mutex> lock(model_mutex);
        cancelled(flag);
        if (!resident) throw Failure(Kind::NO_MODEL, "No TinyASR model is loaded");
        env->CallVoidMethod(progress, accept_progress, jint(0));
        if (env->ExceptionCheck()) return;
        if (resident_threads != threads) {
            tinyasr_set_threads(resident.get(), threads);
            resident_threads = threads;
        }
        Transcription file(nullptr, tinyasr_file_free);
        {
            const auto pcm = read_wav(path, flag);
            cancelled(flag);
            // File mode uses TinyASR's own VAD and pause splitting; it copies the samples.
            file.reset(tinyasr_file_new(resident.get(), pcm.data(), pcm.size(), ENGLISH, BEAM));
        }
        cancelled(flag);
        const char * lang = tinyasr_file_lang(file.get());
        if (!lang || std::strcmp(lang, ENGLISH) != 0) {
            throw Failure(Kind::TRANSCRIBE, "TinyASR could not start English transcription");
        }

        int previous = 0;
        while (true) {
            const char * json = tinyasr_file_next(file.get());
            cancelled(flag);
            if (!json) break;
            const size_t size = strnlen(json, MAX_TEXT + 1);
            if (size > MAX_TEXT) throw Failure(Kind::TRANSCRIBE, "TinyASR transcript piece exceeds limit");
            jbyteArray data = output(env, std::string_view(json, size));
            env->CallVoidMethod(piece, accept_piece, data);
            env->DeleteLocalRef(data);
            if (env->ExceptionCheck()) return;
            const int percent = std::min(99, static_cast<int>(100 * tinyasr_file_progress(file.get())));
            if (percent > previous) {
                env->CallVoidMethod(progress, accept_progress, jint(percent));
                if (env->ExceptionCheck()) return;
                previous = percent;
            }
            cancelled(flag);
        }
        env->CallVoidMethod(progress, accept_progress, jint(100));
    });
}

extern "C" JNIEXPORT void JNICALL Java_io_github_trevarj_motd_ai_whisper_TinyAsrRuntime_nativeUnload(
        JNIEnv * env, jobject, jlong owner) {
    guard_void(env, [&] { unload_tinyasr(owner); });
}
