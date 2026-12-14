#include "sd_sched.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace sdq {

double NormalRng::next() {
    if (hasSpare_) {
        hasSpare_ = false;
        return spare_;
    }
    const double u1 = (static_cast<double>(eng_() >> 11) + 1.0) * (1.0 / 9007199254740992.0);
    const double u2 = static_cast<double>(eng_() >> 11) * (1.0 / 9007199254740992.0);
    const double r = std::sqrt(-2.0 * std::log(u1));
    const double a = 2.0 * M_PI * u2;
    spare_ = r * std::sin(a);
    hasSpare_ = true;
    return r * std::cos(a);
}

double alphaCumprod(int t) {
    const double a = std::sqrt(0.00085);
    const double b = std::sqrt(0.012);
    double prod = 1.0;
    for (int i = 0; i <= t; ++i) {
        const double s = a + (b - a) * (static_cast<double>(i) / 999.0);
        prod *= 1.0 - s * s;
    }
    return prod;
}

double sigmaAtTrainStep(int t) {
    const double ac = alphaCumprod(t);
    return std::sqrt((1.0 - ac) / ac);
}

Schedule makeSchedule(int steps) {
    std::vector<double> train(1000);
    for (int t = 0; t < 1000; ++t) train[t] = sigmaAtTrainStep(t);
    Schedule s;
    s.timesteps.resize(steps);
    s.sigmas.resize(steps + 1);
    for (int i = 0; i < steps; ++i) {
        const double t = steps == 1 ? 0.0 : 999.0 * static_cast<double>(steps - 1 - i) / (steps - 1);
        s.timesteps[i] = t;
        const int lo = static_cast<int>(std::floor(t));
        const int hi = std::min(lo + 1, 999);
        s.sigmas[i] = train[lo] + (train[hi] - train[lo]) * (t - lo);
    }
    s.sigmas[steps] = 0.0;
    s.initSigma = *std::max_element(s.sigmas.begin(), s.sigmas.end());
    return s;
}

void vPredToEps(double sigma, const float* x, const float* v, float* eps, size_t n) {
    const double a = 1.0 / std::sqrt(sigma * sigma + 1.0);
    const double s = sigma * a;
    for (size_t k = 0; k < n; ++k) eps[k] = static_cast<float>(s * (a * x[k]) + a * v[k]);
}

bool parseSamplerKind(const char* name, SamplerKind* out) {
    if (std::strcmp(name, "euler") == 0) *out = SamplerKind::Euler;
    else if (std::strcmp(name, "euler_a") == 0) *out = SamplerKind::EulerAncestral;
    else if (std::strcmp(name, "dpmpp_2m") == 0) *out = SamplerKind::DpmppTwoM;
    else return false;
    return true;
}

float Sampler::inputScale(int i) const {
    const double s = sched_.sigmas[i];
    return static_cast<float>(1.0 / std::sqrt(s * s + 1.0));
}

void Sampler::step(int i, std::vector<float>* xp, const std::vector<float>& eps, NormalRng* rng) {
    std::vector<float>& x = *xp;
    const size_t n = x.size();
    const double s = sched_.sigmas[i];
    const double sn = sched_.sigmas[i + 1];
    switch (kind_) {
        case SamplerKind::Euler: {
            const double dt = sn - s;
            for (size_t k = 0; k < n; ++k) x[k] = static_cast<float>(x[k] + eps[k] * dt);
            break;
        }
        case SamplerKind::EulerAncestral: {
            const double up = std::sqrt(std::max(0.0, sn * sn * (s * s - sn * sn) / (s * s)));
            const double down = std::sqrt(std::max(0.0, sn * sn - up * up));
            const double dt = down - s;
            for (size_t k = 0; k < n; ++k) {
                double v = x[k] + eps[k] * dt;
                if (up > 0.0) v += rng->next() * up;
                x[k] = static_cast<float>(v);
            }
            break;
        }
        case SamplerKind::DpmppTwoM: {
            // k-diffusion DPM++(2M): t = -ln(sigma), denoised = x - sigma * eps.
            if (sn == 0.0) {
                for (size_t k = 0; k < n; ++k) x[k] = static_cast<float>(x[k] - s * eps[k]);
                oldDenoised_.assign(n, 0.0f);
                haveOld_ = false;
                break;
            }
            const double t = -std::log(s);
            const double tn = -std::log(sn);
            const double h = tn - t;
            const double ratio = sn / s;
            const double em = std::expm1(-h);
            double r = 0.0;
            if (haveOld_) r = (t - (-std::log(sched_.sigmas[i - 1]))) / h;
            std::vector<float> den(n);
            for (size_t k = 0; k < n; ++k) {
                const double d = x[k] - s * eps[k];
                den[k] = static_cast<float>(d);
                double use = d;
                if (haveOld_) use = (1.0 + 1.0 / (2.0 * r)) * d - (1.0 / (2.0 * r)) * oldDenoised_[k];
                x[k] = static_cast<float>(ratio * x[k] - em * use);
            }
            oldDenoised_.swap(den);
            haveOld_ = true;
            break;
        }
    }
}

uint16_t quantizeU16(float x, const QParams& p) {
    const double q = std::nearbyint(static_cast<double>(x) / p.scale) - p.offset;
    return static_cast<uint16_t>(std::min(65535.0, std::max(0.0, q)));
}

float dequantizeU16(uint16_t q, const QParams& p) {
    return static_cast<float>((static_cast<double>(q) + p.offset) * p.scale);
}

}  // namespace sdq
