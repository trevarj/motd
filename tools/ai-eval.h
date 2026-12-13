#pragma once
#include <chrono>
#include <iomanip>
#include <iostream>
#include <stdexcept>
#include <sys/resource.h>

namespace motd::eval {
using Clock = std::chrono::steady_clock;

// Linux and Android report peak resident set in KiB, including mapped weights.
inline void report(const char* stage, Clock::time_point start, int audio_ms = 0) {
    const auto ms = std::chrono::duration<double, std::milli>(Clock::now() - start).count();
    rusage usage{};
    if (getrusage(RUSAGE_SELF, &usage)) throw std::runtime_error("getrusage failed");
    std::cout << stage << "_ms=" << std::fixed << std::setprecision(2) << ms
              << " process_peak_rss_kib=" << usage.ru_maxrss;
    if (audio_ms) std::cout << " audio_ms=" << audio_ms << " real_time_factor=" << ms / audio_ms;
    std::cout << std::endl;
}
}
