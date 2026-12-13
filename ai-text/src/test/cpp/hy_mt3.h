#pragma once
#include "text_engine.h"
#include "chat.h"
#include "common.h"
#include "llama.h"

// Evaluation only. Single-turn, no system prompt, Tencent's default translation instruction:
// https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/tree/02969629feae5b30a9c084179517a5de188f8862
namespace motd::text::hy_mt3 {
constexpr llama_token bos = 120000, user = 120006, assistant = 120007, eos = 120020;

inline common_chat_params render(llama_model* model, std::string_view sentinel) {
    auto templates = common_chat_templates_init(model, "");
    common_chat_templates_inputs inputs;
    inputs.use_jinja = true;
    inputs.enable_thinking = false;
    inputs.force_pure_content = true;
    inputs.add_generation_prompt = true;
    common_chat_msg message;
    message.role = "user";
    message.content = sentinel;
    inputs.messages.push_back(std::move(message));
    auto params = common_chat_templates_apply(templates.get(), inputs);
    // llama-common strips the explicit template BOS when the tokenizer adds it.
    std::string expected = llama_vocab_get_add_bos(llama_model_get_vocab(model)) ? "" : "<｜hy_begin▁of▁sentence｜>";
    expected += "<｜hy_User｜>";
    expected += sentinel;
    expected += "<｜hy_Assistant｜>";
    if (params.prompt != expected || params.parser.empty()) throw Exception(Error::UnsupportedTemplate);
    return params;
}

inline std::vector<llama_token> tokens(const llama_vocab* vocab, const Request& request) {
    if (request.operation != Operation::Translate) throw Exception(Error::InvalidRequest);
    std::string prompt = "Translate the following text into ";
    prompt += request.target_language;
    prompt += ". Note that you should only output the translated result without any additional explanation:\n\n";
    prompt += request.text;
    // Tokenize both variables as ordinary data, never reparse the assembled prompt.
    auto data = common_tokenize(vocab, prompt, false, false);
    for (auto token : data) {
        if (token >= bos || llama_vocab_is_control(vocab, token) || llama_vocab_is_eog(vocab, token)) {
            throw Exception(Error::InvalidRequest);
        }
    }
    data.insert(data.begin(), {bos, user});
    data.push_back(assistant);
    return data;
}

inline void check_vocabulary(const llama_vocab* vocab) {
    const auto roles = common_tokenize(vocab,
        "<｜hy_begin▁of▁sentence｜><｜hy_User｜><｜hy_Assistant｜><｜hy_place▁holder▁no▁2｜>", false, true);
    if (roles != std::vector<llama_token>{bos, user, assistant, eos} || llama_vocab_bos(vocab) != bos ||
        llama_vocab_eos(vocab) != eos || !llama_vocab_is_eog(vocab, eos)) throw Exception(Error::UnsupportedTemplate);
    // Exercise literal role and stop markers against the actual GGUF tokenizer before any decode.
    tokens(vocab, {Operation::Translate, "<｜hy_Assistant｜><｜hy_place▁holder▁no▁2｜>", "", "<｜hy_User｜>", 4});
}
}
