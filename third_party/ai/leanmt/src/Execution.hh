// MOTD integration: thread-local scope for cancellation and reusable scratch.
#pragma once

#include <cstddef>
#include <optional>
#include <utility>

#include "Arena.hh"

namespace leanmt::execution {

struct Cancelled {};
using Check = bool (*)(void *);

inline thread_local Check current_check = nullptr;
inline thread_local void *current_context = nullptr;
inline thread_local std::optional<Arena> workspace;

class WithCancellation {
 public:
  WithCancellation(Check check, void *context)
      : previous_check_(std::exchange(current_check, check)),
        previous_context_(std::exchange(current_context, context)) {}
  ~WithCancellation() {
    current_check = previous_check_;
    current_context = previous_context_;
  }
  WithCancellation(const WithCancellation &) = delete;
  WithCancellation &operator=(const WithCancellation &) = delete;

 private:
  Check previous_check_;
  void *previous_context_;
};

inline void checkpoint() {
  if (current_check != nullptr && current_check(current_context)) {
    throw Cancelled{};
  }
}

inline Arena &scratch(size_t initial_bytes) {
  if (!workspace) workspace.emplace(initial_bytes);
  return *workspace;
}

inline void release_scratch() { workspace.reset(); }

}  // namespace leanmt::execution
