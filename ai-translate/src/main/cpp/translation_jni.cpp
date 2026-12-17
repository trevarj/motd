#include <jni.h>

#include <exception>
#include <string>
#include <utility>

#include "translation_engine.h"

namespace {

struct JavaThread {
    JNIEnv *env;
    jobject thread;
    jmethodID is_interrupted;
};

bool interrupted(void *context) {
    const auto &thread = *static_cast<const JavaThread *>(context);
    return thread.env->CallBooleanMethod(thread.thread, thread.is_interrupted) ||
           thread.env->ExceptionCheck();
}

std::string bytes(JNIEnv *env, jbyteArray array) {
    const auto size = env->GetArrayLength(array);
    std::string value(size, '\0');
    env->GetByteArrayRegion(array, 0, size, reinterpret_cast<jbyte *>(value.data()));
    return value;
}

void raise(JNIEnv *env, const char *type, const char *message) {
    if (env->ExceptionCheck()) return;
    if (auto cls = env->FindClass(type)) env->ThrowNew(cls, message);
}

} // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_trevarj_motd_ai_translate_NativeTranslationRuntime_nativeTranslate(
    JNIEnv *env, jobject, jbyteArray pack_directory, jbyteArray input) {
    try {
        const auto cls = env->FindClass("java/lang/Thread");
        if (!cls) return nullptr;
        const auto current = env->GetStaticMethodID(cls, "currentThread", "()Ljava/lang/Thread;");
        if (!current) return nullptr;
        const auto is_interrupted = env->GetMethodID(cls, "isInterrupted", "()Z");
        if (!is_interrupted) return nullptr;
        const auto thread = env->CallStaticObjectMethod(cls, current);
        if (env->ExceptionCheck()) return nullptr;
        JavaThread state{env, thread, is_interrupted};
        const auto pack = bytes(env, pack_directory);
        if (env->ExceptionCheck()) return nullptr;
        auto text = bytes(env, input);
        if (env->ExceptionCheck()) return nullptr;
        const auto output = motd::translate::translate(pack, std::move(text), interrupted, &state);
        const auto size = static_cast<jsize>(output.size());
        const auto result = env->NewByteArray(size);
        if (result) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte *>(output.data()));
        return result;
    } catch (const motd::translate::Cancelled &) {
        raise(env, "java/lang/InterruptedException", "Translation cancelled");
    } catch (const std::exception &error) {
        raise(env, "java/io/IOException", error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_trevarj_motd_ai_translate_NativeTranslationRuntime_nativeTrim(JNIEnv *, jobject) {
    motd::translate::trim();
}
