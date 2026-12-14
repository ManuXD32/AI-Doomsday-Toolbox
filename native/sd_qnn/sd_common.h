// Shared helpers for the sd_qnn runner. Original code, Apache-2.0 like the rest of the app.
#pragma once

#include <cstdint>
#include <cstdio>
#include <string>

namespace sdq {

// Exit codes from the runner contract (docs/snapdragon-npu-image-engine.md).
enum ExitCode {
    kExitOk = 0,
    kExitBadArgs = 2,
    kExitRuntime = 3,
    kExitModel = 4,
    kExitInference = 5,
    kExitOutput = 6,
};

// Error carrier: a runner failure maps to one contract exit code plus a message.
struct Error {
    int code = kExitOk;
    std::string message;
    bool failed() const { return code != kExitOk; }
    void set(int c, std::string m) {
        code = c;
        message = std::move(m);
    }
};

constexpr int kTokenCount = 77;
constexpr int kTokenBos = 49406;
constexpr int kTokenEos = 49407;
constexpr int kEmbedDim = 768;       // SD1.5 CLIP-L; SD2.x (OpenCLIP-H) is 1024, read from the model
constexpr int kEmbedDimSd21 = 1024;
constexpr int kTokenPadBang = 0;      // SD2.x pads with "!" (id 0) instead of EOS
constexpr int kLatentH = 64;
constexpr int kLatentW = 64;
constexpr int kLatentC = 4;
constexpr int kImageSide = 512;

}  // namespace sdq
