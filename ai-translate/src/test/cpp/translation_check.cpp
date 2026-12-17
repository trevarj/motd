// Run with two verified packs for different directions, e.g.
// translation_check en-es 'Hello world!' 'mundo' en-ja 'Hello world!' '世界'
#include "translation_engine.h"

#include <exception>
#include <iostream>
#include <stdexcept>
#include <string>

int main(int argc, char **argv) {
    if (argc != 7) {
        std::cerr << "Usage: translation_check PACK TEXT EXPECTED_FRAGMENT PACK TEXT EXPECTED_FRAGMENT\n";
        return 2;
    }
    using motd::translate::translate;
    try {
        const auto first = translate(argv[1], argv[2]);
        if (first.find(argv[3]) == std::string::npos) throw std::runtime_error("Unexpected first translation: " + first);
        const auto second = translate(argv[4], argv[5]);
        if (second.find(argv[6]) == std::string::npos) throw std::runtime_error("Unexpected second translation: " + second);
        int checks = 0;
        try {
            translate(argv[4], "This sentence is long enough to reach the autoregressive decoder.", [](void *count) {
                return ++*static_cast<int *>(count) == 11;
            }, &checks);
            throw std::runtime_error("In-flight translation ignored cancellation");
        } catch (const motd::translate::Cancelled &) {
        }
        if (translate(argv[4], argv[5]) != second) {
            throw std::runtime_error("Cancellation changed the next result");
        }
        motd::translate::trim();
        if (translate(argv[1], argv[2]) != first) {
            throw std::runtime_error("Model switching and trim changed the translation");
        }
        std::cout << first << '\n' << second << '\n';
    } catch (const std::exception &error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
