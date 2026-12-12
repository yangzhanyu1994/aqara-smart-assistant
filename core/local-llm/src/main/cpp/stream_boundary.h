#pragma once

#include <algorithm>
#include <string_view>

namespace stream_boundary {
constexpr std::string_view ends[] = {"<|im_end|>", "<|endoftext|>"};

inline size_t stop(std::string_view bytes) {
    return std::min(bytes.find(ends[0]), bytes.find(ends[1]));
}

// NativeLlamaEngine assembles UTF-8 code points. Only a possible stop
// sequence needs to wait for another token on this side of JNI.
inline size_t ready(std::string_view bytes) {
    const auto start = bytes.rfind('<');
    if (start == std::string_view::npos) return bytes.size();
    const auto suffix = bytes.substr(start);
    for (auto marker : ends) {
        if (marker.substr(0, suffix.size()) == suffix) return start;
    }
    return bytes.size();
}
}
