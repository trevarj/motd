#include "translation_engine.h"

#include <cstdint>
#include <filesystem>
#include <memory>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#include "Execution.hh"
#include "Frontend.hh"
#include "Model.hh"
#include "QMM.hh"
#include "Response.hh"

namespace motd::translate {
namespace {

constexpr std::uintmax_t mib = 1024 * 1024;
constexpr leanmt::Model::Config modelConfig{
    .encoder_layers = 6,
    .decoder_layers = 0, // Firefox packs include both two- and four-layer decoders.
    .feed_forward_depth = 2,
    .num_heads = 8,
    .threads = 2,
};
// A segment has up to 96 tokens; reserve 50% slack for the upstream batcher.
constexpr leanmt::Config frontendConfig{
    .max_words = 144,
    .cache_size = 0,
    .tgt_length_limit_factor = 1.5f,
    .wrap_length = 96,
};

struct Cache {
    std::shared_ptr<leanmt::Model> model;
    std::filesystem::path pack;
};
thread_local Cache cache;

std::string asset(const std::filesystem::path &pack, const char *name,
                  std::uintmax_t limit, bool optional = false) {
    const auto path = pack / name;
    if (optional && !std::filesystem::exists(path)) return {};
    if (!std::filesystem::is_regular_file(path)) {
        throw std::runtime_error(std::string("Missing translation pack asset: ") + name);
    }
    const auto size = std::filesystem::file_size(path);
    if (size == 0 || size > limit) {
        throw std::runtime_error(std::string("Invalid translation pack asset size: ") + name);
    }
    return path.native();
}

} // namespace

std::string translate(const std::filesystem::path &pack, std::string text,
                      CancelCheck cancel, void *context) {
    const leanmt::execution::WithCancellation cancellation(cancel, context);
    try {
        leanmt::execution::checkpoint();
        if (!cache.model || cache.pack != pack) {
            // Release old weights before opening a different direction, not after loading it.
            trim();
            leanmt::Package<std::string> files{
                .model = asset(pack, "model.bin", 48 * mib),
                .vocabulary = asset(pack, "vocab.spm", 2 * mib),
                .target_vocabulary = asset(pack, "target-vocab.spm", 2 * mib, true),
                .shortlist = asset(pack, "lex.bin", 12 * mib, true),
            };
            auto model = std::make_shared<leanmt::Model>(modelConfig, files);
            const auto &source = model->transformer().embedding();
            const auto &target = model->transformer().decoder_embedding();
            const bool splitEmbeddings = source.view().data != target.view().data;
            if (splitEmbeddings != !files.target_vocabulary.empty() ||
                model->vocabulary().size() > source.dim(0) ||
                model->target_vocabulary().size() > target.dim(0)) {
                throw std::runtime_error("Translation vocabulary does not match model embeddings");
            }
            cache.pack = pack;
            cache.model = std::move(model);
        }
        leanmt::execution::checkpoint();
        leanmt::Blocking frontend(frontendConfig);
        leanmt::Options options;
        options.max_beam_width = 1;
        std::vector<std::string> inputs;
        inputs.emplace_back(std::move(text));
        auto responses = frontend.translate(cache.model, std::move(inputs), options);
        leanmt::execution::checkpoint();
        return std::move(responses.front().target.text);
    } catch (const leanmt::execution::Cancelled &) {
        throw Cancelled{};
    }
}

void trim() {
    leanmt::qmm::release_thread_contexts();
    leanmt::execution::release_scratch();
    cache.model.reset();
    cache.pack.clear();
}

} // namespace motd::translate
