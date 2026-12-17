#include "translation-bench.h"
#include "src/Frontend.hh"
#include "src/Model.hh"
#include <memory>

namespace {
// Control for the synthetic corpus: every real sentence boundary is an
// ASCII terminator followed by a space; punctuation inside URLs is not.
std::vector<std::string> sentences(const std::string& text) {
    std::vector<std::string> pieces;
    size_t start = 0;
    for (size_t i = 1; i < text.size(); ++i) {
        if (text[i] == ' ' && (text[i - 1] == '.' || text[i - 1] == '?' || text[i - 1] == '!')) {
            pieces.emplace_back(text, start, i - start);
            start = i + 1;
        }
    }
    pieces.emplace_back(text, start, text.size() - start);
    return pieces;
}
}

int main(int argc, char** argv) {
    const bool split = argc == 7 && std::string_view(argv[6]) == "--sentence-control";
    if (argc != 6 && !split) {
        std::cerr << "Usage: motd_leanmt_eval MODEL VOCAB SHORTLIST FIXTURE WARM_REPEATS [--sentence-control]\n";
        return 2;
    }
    using namespace motd::eval;
    try {
        const auto start = Clock::now();
        const leanmt::Model::Config model_config{.decoder_layers = 4, .threads = 2};
        const leanmt::Package<std::string> package{argv[1], argv[2], {}, argv[3]};
        auto model = std::make_shared<leanmt::Model>(model_config, package);
        leanmt::Blocking service(leanmt::Config{.cache_size = 0});
        const leanmt::Options options{.max_beam_width = 1, .max_sequence_length = 256};
        translation_bench(start, argv[4], argv[5], [&](const std::string& text) {
            auto one = [&](std::string sentence) {
                std::vector<std::string> input;
                input.emplace_back(std::move(sentence));
                auto responses = service.translate(model, std::move(input), options);
                return std::move(responses.at(0).target.text);
            };
            // Leanmt's Response does not expose whether decoding hit a length cap.
            if (!split) return BenchResult{one(text), "returned"};
            std::string translated;
            for (auto& sentence : sentences(text)) {
                if (!translated.empty()) translated += ' ';
                translated += one(std::move(sentence));
            }
            return BenchResult{std::move(translated), "returned"};
        });
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
