#include "ai-eval.h"
#include "whisper.h"
#include <algorithm>
#include <array>
#include <cctype>
#include <fstream>
#include <memory>
#include <string>
#include <string_view>
#include <thread>
#include <vector>

namespace {
constexpr int seconds = 11;
constexpr auto reference = "and so my fellow americans ask not what your country can do for you ask what you can do for your country";

// Only the SHA-256-pinned bindings/go/samples/jfk.wav: 78-byte RIFF header
// including LIST, followed by 11 s of mono 16 kHz PCM16LE. Not a WAV importer.
std::vector<float> fixture(const char* path) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    constexpr int samples = seconds * WHISPER_SAMPLE_RATE;
    if (input.tellg() != 78 + 2 * samples) throw std::runtime_error("Wrong speech fixture");
    input.seekg(78);
    std::array<int16_t, 4096> chunk;
    std::vector<float> pcm(samples);
    for (size_t offset = 0; offset < pcm.size(); offset += chunk.size()) {
        const auto count = std::min(pcm.size() - offset, chunk.size());
        if (!input.read(reinterpret_cast<char*>(chunk.data()), count * sizeof(int16_t))) {
            throw std::runtime_error("Truncated speech fixture");
        }
        for (size_t i = 0; i < count; ++i) pcm[offset + i] = chunk[i] / 32768.0f;
    }
    return pcm;
}

std::string words(const std::string& text) {
    std::string result;
    for (unsigned char c : text) {
        if (std::isspace(c)) {
            if (!result.empty() && result.back() != ' ') result += ' ';
        } else if (!std::ispunct(c)) result += static_cast<char>(std::tolower(c));
    }
    if (!result.empty() && result.back() == ' ') result.pop_back();
    return result;
}
void quiet(ggml_log_level, const char*, void*) {}
}

int main(int argc, char** argv) try {
    using namespace motd::eval;
    if (argc != 3 && !(argc == 4 && std::string_view(argv[3]) == "--quick")) return 2;
    auto pcm = fixture(argv[2]);
    const auto start = Clock::now();
    whisper_log_set(quiet, nullptr);
    ggml_log_set(quiet, nullptr);
    auto config = whisper_context_default_params();
    config.use_gpu = false;
    config.flash_attn = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> model(
        whisper_init_from_file_with_params(argv[1], config), whisper_free);
    auto* ctx = model.get();
    if (!ctx || !whisper_is_multilingual(ctx) || whisper_model_ftype(ctx) != GGML_FTYPE_MOSTLY_Q5_1 ||
        (whisper_model_n_audio_layer(ctx) != 6 && whisper_model_n_audio_layer(ctx) != 12)) {
        throw std::runtime_error("Expected a multilingual Base or Small q5_1 model");
    }
    report("load", start);
    // Match WhisperRuntime: CPU, greedy, no prior transcript or prompt, automatic language.
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::clamp(std::thread::hardware_concurrency(), 1u, 4u);
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = true;
    params.print_special = params.print_progress = params.print_realtime = params.print_timestamps = false;
    params.token_timestamps = false;
    params.language = "auto";
    params.detect_language = false;
    std::cout << "model=" << whisper_model_type_readable(ctx) << " threads=" << params.n_threads
              << " fixture=jfk.wav\nReference: " << reference << std::endl;
    for (int pass = 0; pass < (argc == 4 ? 1 : 2); ++pass) {
        const auto inference = Clock::now();
        if (whisper_full(ctx, params, pcm.data(), int(pcm.size()))) throw std::runtime_error("Transcription failed");
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(ctx); ++i) text += whisper_full_get_segment_text(ctx, i);
        report(pass == 0 ? "first_inference" : "warm_inference", inference, seconds * 1000);
        std::cout << "language=" << whisper_lang_str(whisper_full_lang_id(ctx))
                  << " normalized_words=" << (words(text) == reference ? "match" : "different")
                  << "\nTranscript: " << text << std::endl;
    }
    return 0;
} catch (const std::exception& failure) {
    std::cerr << failure.what() << '\n';
    return 1;
}
