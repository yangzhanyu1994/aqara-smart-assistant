#include "../../main/cpp/stream_boundary.h"
#include <cassert>
#include <string>

int main() {
    using namespace stream_boundary;
    assert(ready("好") == 3);
    assert(ready("x < y") == 5);
    assert(ready("<|im_eX") == 7);
    assert(ready("你好<|end") == 6);
    for (auto marker : ends) {
        std::string input = "中🙂" + std::string(marker) + "discard";
        for (size_t step = 1; step <= input.size(); ++step) {
            std::string tail, out;
            for (size_t i = 0; i < input.size(); i += step) {
                tail += input.substr(i, step);
                auto end = stop(tail);
                if (end != std::string::npos) {
                    out += tail.substr(0, end);
                    break;
                }
                auto count = ready(tail);
                out += tail.substr(0, count);
                tail.erase(0, count);
            }
            assert(out == "中🙂");
        }
    }
}
