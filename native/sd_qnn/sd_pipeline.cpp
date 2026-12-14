#include "sd_pipeline.h"

#include <chrono>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <random>

#include "sd_clip.h"
#include "sd_png.h"
#include "sd_qnn_rt.h"

namespace sdq {
namespace {

using Clock = std::chrono::steady_clock;

long long elapsedMs(Clock::time_point since) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - since).count();
}

int fail(const Error& err) {
    std::fprintf(stderr, "ERROR %d %s\n", err.code, err.message.c_str());
    std::fflush(stderr);
    return err.code;
}

void progress(const char* phase, int done, int total, Clock::time_point since) {
    std::printf("PROGRESS %s %d %d %lld\n", phase, done, total, elapsedMs(since));
    std::fflush(stdout);
}

bool needValue(int i, int argc, Error* err, const char* flag) {
    if (i + 1 >= argc) {
        err->set(kExitBadArgs, std::string("missing value for ") + flag);
        return false;
    }
    return true;
}

bool checkShape(const TensorSpec* s, size_t elements, DType type, const char* what, Error* err) {
    if (s == nullptr || s->dtype != type || s->elements() != elements) {
        err->set(kExitModel, std::string("unexpected tensor layout: ") + what);
        return false;
    }
    return true;
}

// Text encoder: tokens (int32 [1,77]) -> text_embedding (u16 [1,77,768]) dequantized to float.
// The embedding width (768 SD1.x, 1024 SD2.x) is read from the encoder's output shape.
bool textEmbedDim(Model* enc, int* dim, Error* err) {
    const TensorSpec* tIn = enc->input("tokens");
    const TensorSpec* tOut = enc->output("text_embedding");
    if (!checkShape(tIn, kTokenCount, DType::I32, "text encoder tokens", err)) return false;
    if (tOut == nullptr || tOut->dtype != DType::U16 || tOut->elements() == 0 ||
        tOut->elements() % kTokenCount != 0) {
        err->set(kExitModel, "unexpected tensor layout: text encoder text_embedding");
        return false;
    }
    const size_t d = tOut->elements() / kTokenCount;
    if (d != kEmbedDim && d != kEmbedDimSd21) {
        err->set(kExitModel, "unsupported text embedding width " + std::to_string(d));
        return false;
    }
    *dim = static_cast<int>(d);
    return true;
}

bool encodeText(Model* enc, int dim, const std::vector<int32_t>& tokens, std::vector<float>* out,
                Error* err) {
    const size_t n = static_cast<size_t>(kTokenCount) * dim;
    const TensorSpec* tOut = enc->output("text_embedding");
    std::vector<uint16_t> raw(n);
    if (!enc->execute({tokens.data()}, {raw.data()}, err)) return false;
    out->resize(n);
    for (size_t i = 0; i < n; ++i) (*out)[i] = dequantizeU16(raw[i], tOut->quant);
    return true;
}

}  // namespace

bool parseArgs(int argc, char** argv, Args* a, Error* err) {
    for (int i = 1; i < argc; ++i) {
        const std::string f = argv[i];
        if (!needValue(i, argc, err, f.c_str())) return false;
        const char* v = argv[++i];
        char* end = nullptr;
        if (f == "--model-dir") a->modelDir = v;
        else if (f == "--tokenizer-dir") a->tokenizerDir = v;
        else if (f == "--runtime-dir") a->runtimeDir = v;
        else if (f == "--skel-dir") a->skelDir = v;
        else if (f == "--prompt") a->prompt = v;
        else if (f == "--negative-prompt") a->negativePrompt = v;
        else if (f == "--output") a->output = v;
        else if (f == "--steps") {
            a->steps = static_cast<int>(std::strtol(v, &end, 10));
            if (*end != '\0' || a->steps < 1 || a->steps > 50) {
                err->set(kExitBadArgs, "--steps must be 1..50");
                return false;
            }
        } else if (f == "--cfg") {
            a->cfg = std::strtof(v, &end);
            if (*end != '\0' || !(a->cfg >= 0.0f && a->cfg <= 50.0f)) {
                err->set(kExitBadArgs, "--cfg must be 0..50");
                return false;
            }
        } else if (f == "--seed") {
            a->seed = std::strtoll(v, &end, 10);
            if (*end != '\0') {
                err->set(kExitBadArgs, "--seed must be an integer");
                return false;
            }
        } else if (f == "--sampler") {
            if (!parseSamplerKind(v, &a->sampler)) {
                err->set(kExitBadArgs, "--sampler must be euler, euler_a or dpmpp_2m");
                return false;
            }
        } else if (f == "--prediction") {
            const std::string s = v;
            if (s == "auto") a->prediction = Args::Prediction::Auto;
            else if (s == "eps" || s == "epsilon") a->prediction = Args::Prediction::Epsilon;
            else if (s == "v") a->prediction = Args::Prediction::V;
            else {
                err->set(kExitBadArgs, "--prediction must be auto, eps or v");
                return false;
            }
        } else if (f == "--pad-token") {
            const std::string s = v;
            if (s == "auto") a->pad = Args::Pad::Auto;
            else if (s == "eos") a->pad = Args::Pad::Eos;
            else if (s == "bang") a->pad = Args::Pad::Bang;
            else {
                err->set(kExitBadArgs, "--pad-token must be auto, eos or bang");
                return false;
            }
        } else if (f == "--htp-arch") {
            a->htpArch = v;
            if (a->htpArch != "v69" && a->htpArch != "v73" && a->htpArch != "v75" &&
                a->htpArch != "v79" && a->htpArch != "v81") {
                err->set(kExitBadArgs, "--htp-arch must be v69, v73, v75, v79 or v81");
                return false;
            }
        } else if (f == "--stop-after") {
            a->stopAfter = v;
            if (a->stopAfter != "encode" && a->stopAfter != "denoise") {
                err->set(kExitBadArgs, "--stop-after must be encode or denoise");
                return false;
            }
        } else {
            err->set(kExitBadArgs, "unknown argument " + f);
            return false;
        }
    }
    const struct { const std::string* v; const char* name; } required[] = {
        {&a->modelDir, "--model-dir"}, {&a->tokenizerDir, "--tokenizer-dir"},
        {&a->runtimeDir, "--runtime-dir"}, {&a->skelDir, "--skel-dir"},
    };
    for (const auto& r : required) {
        if (r.v->empty()) {
            err->set(kExitBadArgs, std::string("missing ") + r.name);
            return false;
        }
    }
    if (a->output.empty() && a->stopAfter.empty()) {
        err->set(kExitBadArgs, "missing --output");
        return false;
    }
    return true;
}

int runPipeline(const Args& a) {
    Error err;
    ClipTokenizer tok;
    if (!tok.load(a.tokenizerDir, &err)) return fail(err);
    const bool useCfg = a.cfg > 1.0f;

    int64_t seed = a.seed;
    if (seed < 0) {
        std::random_device rd;
        seed = static_cast<int64_t>(((static_cast<uint64_t>(rd()) << 32) | rd()) >> 1);
    }
    std::printf("SEED %lld\n", static_cast<long long>(seed));
    std::fflush(stdout);

    Runtime rt;
    if (!rt.init(a.runtimeDir, a.skelDir, a.htpArch, &err)) return fail(err);

    // 1. Text encoder (cond, plus uncond for CFG). Freed before the UNet loads to bound RAM.
    std::vector<float> condEmb, uncondEmb;
    bool vPred = false;
    {
        const auto t0 = Clock::now();
        Model enc;
        if (!enc.load(&rt, a.modelDir + "/text_encoder.bin", &err)) return fail(err);
        int dim = 0;
        if (!textEmbedDim(&enc, &dim, &err)) return fail(err);
        const bool sd2 = dim == kEmbedDimSd21;
        vPred = a.prediction == Args::Prediction::Auto ? sd2 : a.prediction == Args::Prediction::V;
        const bool bang = a.pad == Args::Pad::Auto ? sd2 : a.pad == Args::Pad::Bang;
        const int32_t padToken = bang ? kTokenPadBang : kTokenEos;
        std::printf("MODEL embed=%d prediction=%s pad=%s arch=%s\n", dim, vPred ? "v" : "eps",
                    bang ? "bang" : "eos", a.htpArch.c_str());
        std::fflush(stdout);
        const std::vector<int32_t> condTokens = tok.encode(a.prompt, padToken);
        const std::vector<int32_t> uncondTokens = tok.encode(a.negativePrompt, padToken);
        if (!encodeText(&enc, dim, condTokens, &condEmb, &err)) return fail(err);
        if (useCfg && !encodeText(&enc, dim, uncondTokens, &uncondEmb, &err)) return fail(err);
        progress("encode", 1, 1, t0);
    }
    if (a.stopAfter == "encode") {
        double sum = 0.0, mn = condEmb[0], mx = condEmb[0];
        for (float v : condEmb) {
            sum += v;
            mn = std::fmin(mn, v);
            mx = std::fmax(mx, v);
        }
        std::printf("ENCODED %zu mean=%.6f min=%.6f max=%.6f first=%.5f,%.5f,%.5f,%.5f\n",
                    condEmb.size(), sum / condEmb.size(), mn, mx, condEmb[0], condEmb[1],
                    condEmb[2], condEmb[3]);
        std::fflush(stdout);
        return kExitOk;
    }

    // 2. Denoise.
    const size_t latentN = static_cast<size_t>(kLatentH) * kLatentW * kLatentC;
    std::vector<float> latent(latentN);
    {
        Model unet;
        if (!unet.load(&rt, a.modelDir + "/unet.bin", &err)) return fail(err);
        const TensorSpec* tsIn = unet.input("timestep");
        const TensorSpec* latIn = unet.input("latent");
        const TensorSpec* embIn = unet.input("text_emb");
        const TensorSpec* outT = unet.output("output_latent");
        if (!checkShape(tsIn, 1, DType::U16, "unet timestep", &err) ||
            !checkShape(latIn, latentN, DType::U16, "unet latent", &err) ||
            !checkShape(embIn, condEmb.size(), DType::U16, "unet text_emb", &err) ||
            !checkShape(outT, latentN, DType::U16, "unet output_latent", &err)) {
            return fail(err);
        }
        // Requantize the encoder output to the UNet's text_emb encoding (the scales differ).
        std::vector<uint16_t> condQ(condEmb.size()), uncondQ;
        for (size_t i = 0; i < condEmb.size(); ++i) condQ[i] = quantizeU16(condEmb[i], embIn->quant);
        if (useCfg) {
            uncondQ.resize(uncondEmb.size());
            for (size_t i = 0; i < uncondEmb.size(); ++i)
                uncondQ[i] = quantizeU16(uncondEmb[i], embIn->quant);
        }
        const Schedule sched = makeSchedule(a.steps);
        Sampler sampler(a.sampler, sched);
        NormalRng rng(static_cast<uint64_t>(seed));
        for (size_t i = 0; i < latentN; ++i)
            latent[i] = static_cast<float>(rng.next() * sched.initSigma);

        const auto t0 = Clock::now();
        std::vector<uint16_t> latQ(latentN), outCond(latentN), outUncond(latentN);
        std::vector<float> eps(latentN);
        for (int i = 0; i < a.steps; ++i) {
            const float scale = sampler.inputScale(i);
            for (size_t k = 0; k < latentN; ++k) latQ[k] = quantizeU16(latent[k] * scale, latIn->quant);
            // The AI Hub reference feeds the raw timestep value (float t, 0..999) through the
            // input quantizer; its encoding tops out near 968, so larger values saturate.
            const uint16_t tsQ = quantizeU16(static_cast<float>(sched.timesteps[i]), tsIn->quant);
            if (!unet.execute({&tsQ, latQ.data(), condQ.data()}, {outCond.data()}, &err))
                return fail(err);
            if (useCfg) {
                if (!unet.execute({&tsQ, latQ.data(), uncondQ.data()}, {outUncond.data()}, &err))
                    return fail(err);
                for (size_t k = 0; k < latentN; ++k) {
                    const float c = dequantizeU16(outCond[k], outT->quant);
                    const float u = dequantizeU16(outUncond[k], outT->quant);
                    eps[k] = u + a.cfg * (c - u);
                }
            } else {
                for (size_t k = 0; k < latentN; ++k) eps[k] = dequantizeU16(outCond[k], outT->quant);
            }
            // Classifier-free guidance is applied to the raw model output (as diffusers does); a
            // v-prediction output is converted to epsilon afterwards for the samplers.
            if (vPred) {
                std::vector<float> v(eps);
                vPredToEps(sched.sigmas[i], latent.data(), v.data(), eps.data(), latentN);
            }
            sampler.step(i, &latent, eps, &rng);
            progress("denoise", i + 1, a.steps, t0);
        }
    }
    if (a.stopAfter == "denoise") {
        std::printf("DENOISED %zu\n", latent.size());
        std::fflush(stdout);
        return kExitOk;
    }

    // 3. VAE decode. The decoder divides by the 0.18215 scaling factor itself (AI Hub
    // VaeDecoderBase.adapt_torch_model), so the sampler latent is fed unscaled.
    std::vector<uint8_t> rgb(static_cast<size_t>(kImageSide) * kImageSide * 3);
    {
        const auto t0 = Clock::now();
        Model vae;
        if (!vae.load(&rt, a.modelDir + "/vae.bin", &err)) return fail(err);
        const TensorSpec* latIn = vae.input("latent");
        const TensorSpec* imgOut = vae.output("image");
        if (!checkShape(latIn, latentN, DType::U16, "vae latent", &err) ||
            !checkShape(imgOut, rgb.size(), DType::U16, "vae image", &err)) {
            return fail(err);
        }
        std::vector<uint16_t> latQ(latentN), img(rgb.size());
        for (size_t k = 0; k < latentN; ++k) latQ[k] = quantizeU16(latent[k], latIn->quant);
        if (!vae.execute({latQ.data()}, {img.data()}, &err)) return fail(err);
        for (size_t k = 0; k < rgb.size(); ++k) {
            const float v = dequantizeU16(img[k], imgOut->quant);  // already 0..1
            rgb[k] = static_cast<uint8_t>(std::fmin(255.0f, std::fmax(0.0f, std::nearbyint(v * 255.0f))));
        }
        progress("decode", 1, 1, t0);
    }
    if (!writePng(a.output.c_str(), kImageSide, kImageSide, rgb.data())) {
        err.set(kExitOutput, "cannot write " + a.output);
        return fail(err);
    }
    std::printf("DONE %s\n", a.output.c_str());
    std::fflush(stdout);
    return kExitOk;
}

}  // namespace sdq
