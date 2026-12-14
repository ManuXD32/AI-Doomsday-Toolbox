// Noise schedule, samplers, seeded RNG and quantization helpers for the SD1.5 runner.
#pragma once

#include <cstddef>
#include <cstdint>
#include <random>
#include <vector>

namespace sdq {

// Seeded standard-normal source: std::mt19937_64 feeds a Box-Muller transform.
// u1, u2 = (next64 >> 11) * 2^-53 (u1 shifted into (0,1]); z0 = sqrt(-2 ln u1) cos(2 pi u2) and
// z1 = sqrt(-2 ln u1) sin(2 pi u2) are returned in that order. Deterministic for a given seed.
class NormalRng {
public:
    explicit NormalRng(uint64_t seed) : eng_(seed) {}
    double next();

private:
    std::mt19937_64 eng_;
    double spare_ = 0.0;
    bool hasSpare_ = false;
};

// SD1.5 training schedule: 1000 steps, scaled_linear betas 0.00085..0.012, epsilon prediction.
double sigmaAtTrainStep(int t);  // sqrt((1 - abar_t) / abar_t), t in [0, 999]
double alphaCumprod(int t);

struct Schedule {
    std::vector<double> timesteps;  // N values, descending, diffusers "linspace" spacing
    std::vector<double> sigmas;     // N + 1 values; the last is 0
    double initSigma = 1.0;         // max sigma ("linspace" spacing, as diffusers)
};
Schedule makeSchedule(int steps);

// Converts a v-prediction model output to the epsilon the samplers consume. The latent x lives in
// the k-diffusion scaling (x = x0 + sigma * eps); with a = 1/sqrt(sigma^2+1), s = sigma * a the
// VP-space sample is x_vp = a * x and v = a * eps - s * x0, so eps = s * x_vp + a * v.
void vPredToEps(double sigma, const float* x, const float* v, float* eps, size_t n);

enum class SamplerKind { Euler, EulerAncestral, DpmppTwoM };
bool parseSamplerKind(const char* name, SamplerKind* out);

class Sampler {
public:
    Sampler(SamplerKind kind, const Schedule& schedule) : kind_(kind), sched_(schedule) {}
    // Scale applied to the latent before the UNet: 1 / sqrt(sigma^2 + 1).
    float inputScale(int i) const;
    // Advances x in place from sigma[i] to sigma[i+1] given the epsilon prediction.
    void step(int i, std::vector<float>* x, const std::vector<float>& eps, NormalRng* rng);

private:
    SamplerKind kind_;
    const Schedule& sched_;
    std::vector<float> oldDenoised_;
    bool haveOld_ = false;
};

struct QParams {
    float scale = 1.0f;
    int32_t offset = 0;  // QNN convention: real = (q + offset) * scale
};
uint16_t quantizeU16(float x, const QParams& p);
float dequantizeU16(uint16_t q, const QParams& p);

}  // namespace sdq
