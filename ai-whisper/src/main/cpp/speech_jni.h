#pragma once

#include <jni.h>

#include <atomic>
#include <cstddef>
#include <memory>
#include <stdexcept>
#include <string>
#include <string_view>
#include <vector>

namespace motd_speech {

constexpr size_t MAX_PATH = 16384, MAX_TEXT = 1048576;

enum class Kind { OPEN, MAGIC, TRUNCATED, CORRUPT, UNSUPPORTED, AUDIO, REQUEST, NO_MODEL, TRANSCRIBE, OOM, NATIVE, CANCELLED };
class Failure final : public std::runtime_error {
public:
    Failure(Kind kind, const char * message) : std::runtime_error(message), kind(kind) {}
    Kind kind;
};

void raise(JNIEnv * env, Kind kind, const char * message) noexcept;
template<class R, class F> R guard(JNIEnv * env, R fallback, F && body) noexcept {
    try { return body(); }
    catch (const Failure & e) { raise(env, e.kind, e.what()); }
    catch (const std::bad_alloc &) { raise(env, Kind::OOM, "Speech runtime could not allocate enough memory"); }
    catch (...) { raise(env, Kind::NATIVE, "Native speech operation failed"); }
    return fallback;
}
template<class F> void guard_void(JNIEnv * env, F && body) noexcept {
    guard<int>(env, 0, [&] { body(); return 0; });
}

std::shared_ptr<std::atomic_bool> flag_for(jlong id);
void cancelled(const std::shared_ptr<std::atomic_bool> & flag);
std::string bytes(JNIEnv * env, jbyteArray array, size_t maximum, Kind kind, const char * empty, const char * too_long);
std::vector<float> read_wav(const std::string & path, const std::shared_ptr<std::atomic_bool> & flag);
jbyteArray output(JNIEnv * env, std::string_view text);
void unload_tinyasr(jlong owner = 0);

} // namespace motd_speech
