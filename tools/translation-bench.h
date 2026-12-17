#pragma once
#include "ai-eval.h"
#include <charconv>
#include <fstream>
#include <iterator>
#include <string>
#include <string_view>

namespace motd::eval {
struct BenchResult {
    std::string text;
    std::string_view status;
};

template <class Translate>
void translation_bench(Clock::time_point load_start, const char* fixture,
                       std::string_view warm_count, Translate translate) {
    report("load", load_start);
    int warm = 0;
    const auto parsed = std::from_chars(warm_count.data(), warm_count.data() + warm_count.size(), warm);
    if (parsed.ec != std::errc{} || parsed.ptr != warm_count.end() || warm < 1 || warm > 100) {
        throw std::runtime_error("Expected 1–100 warm repetitions");
    }
    std::ifstream input(fixture, std::ios::binary);
    if (!input) throw std::runtime_error("Cannot open translation fixture");
    const std::string text{std::istreambuf_iterator<char>(input), {}};
    constexpr char hex[] = "0123456789abcdef";
    for (int i = 0; i <= warm; ++i) {
        const auto start = Clock::now();
        const auto result = translate(text);
        report(i == 0 ? "first_inference" : "warm_inference", start);
        // Hex keeps line breaks and arbitrary output bytes within one record.
        std::cout << "translation " << result.status << ' ';
        for (const unsigned char c : result.text) std::cout << hex[c >> 4] << hex[c & 15];
        std::cout << std::endl;
    }
}
}
