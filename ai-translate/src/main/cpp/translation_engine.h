#pragma once

#include <filesystem>
#include <string>

namespace motd::translate {

struct Cancelled {};
using CancelCheck = bool (*)(void *);

// Translate a verified, immutable pack. Trim the same worker's cache before replacing it.
std::string translate(const std::filesystem::path &pack, std::string text,
                      CancelCheck cancel = nullptr, void *context = nullptr);
void trim();

} // namespace motd::translate
