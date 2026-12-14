#include <cstdio>

#include "sd_pipeline.h"

int main(int argc, char** argv) {
    sdq::Args args;
    sdq::Error err;
    if (!sdq::parseArgs(argc, argv, &args, &err)) {
        std::fprintf(stderr, "ERROR %d %s\n", err.code, err.message.c_str());
        return err.code;
    }
    return sdq::runPipeline(args);
}
