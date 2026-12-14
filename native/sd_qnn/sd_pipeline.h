#pragma once

#include <cstdint>
#include <string>

#include "sd_common.h"
#include "sd_sched.h"

namespace sdq {

struct Args {
    std::string modelDir, tokenizerDir, runtimeDir, skelDir;
    std::string prompt, negativePrompt, output;
    int steps = 20;
    float cfg = 7.5f;
    int64_t seed = -1;
    SamplerKind sampler = SamplerKind::DpmppTwoM;
    // Model-family switches (additive; defaults keep SD1.5 behaviour). "auto" derives them from the
    // text encoder output width: 768 -> epsilon + EOS pad (SD1.x), 1024 -> v-prediction + "!" pad (SD2.x).
    enum class Prediction { Auto, Epsilon, V } prediction = Prediction::Auto;
    enum class Pad { Auto, Eos, Bang } pad = Pad::Auto;
    std::string htpArch = "v75";  // selects libQnnHtp<arch>Stub.so (v69, v73, v75, v79, v81)
    std::string stopAfter;  // "", "encode" or "denoise" (tests only)
};

// Parses argv per the runner contract. On failure fills err (exit code 2).
bool parseArgs(int argc, char** argv, Args* args, Error* err);

// Runs the whole pipeline; returns the process exit code.
int runPipeline(const Args& args);

}  // namespace sdq
