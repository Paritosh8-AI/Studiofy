#include "studiochain_dsp.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <numeric>
#include <vector>

namespace studiochain {

namespace {

constexpr float kPi = 3.14159265358979323846f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float dbToLin(float db) {
    return std::pow(10.0f, db / 20.0f);
}

inline float linToDb(float lin) {
    return 20.0f * std::log10(std::max(lin, 1e-9f));
}

struct Biquad {
    double b0 = 1.0, b1 = 0.0, b2 = 0.0;
    double a1 = 0.0, a2 = 0.0;
    double z1[2] = {0.0, 0.0};
    double z2[2] = {0.0, 0.0};

    void setCoeffs(double b0_, double b1_, double b2_, double a0_, double a1_, double a2_) {
        b0 = b0_ / a0_; b1 = b1_ / a0_; b2 = b2_ / a0_;
        a1 = a1_ / a0_; a2 = a2_ / a0_;
    }

    void setHighpass(double fc, double sr, double q = 0.70710678) {
        double w0 = 2.0 * kPi * fc / sr;
        double cosW0 = std::cos(w0);
        double alpha = std::sin(w0) / (2.0 * q);
        setCoeffs((1.0 + cosW0) * 0.5, -(1.0 + cosW0), (1.0 + cosW0) * 0.5,
                  1.0 + alpha, -2.0 * cosW0, 1.0 - alpha);
    }

    void setPeak(double fc, double gainDb, double q, double sr) {
        double A = std::pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * kPi * fc / sr;
        double cosW0 = std::cos(w0);
        double alpha = std::sin(w0) / (2.0 * q);
        setCoeffs(1.0 + alpha * A, -2.0 * cosW0, 1.0 - alpha * A,
                  1.0 + alpha / A, -2.0 * cosW0, 1.0 - alpha / A);
    }

    void setLowShelf(double fc, double gainDb, double sr, double slope = 1.0) {
        double A = std::pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * kPi * fc / sr;
        double cosW0 = std::cos(w0);
        double sinW0 = std::sin(w0);
        double alpha = sinW0 * 0.5 * std::sqrt((A + 1.0 / A) * (1.0 / slope - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

        double b0_ = A * ((A + 1.0) - (A - 1.0) * cosW0 + twoSqrtAAlpha);
        double b1_ = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW0);
        double b2_ = A * ((A + 1.0) - (A - 1.0) * cosW0 - twoSqrtAAlpha);
        double a0_ = (A + 1.0) + (A - 1.0) * cosW0 + twoSqrtAAlpha;
        double a1_ = -2.0 * ((A - 1.0) + (A + 1.0) * cosW0);
        double a2_ = (A + 1.0) + (A - 1.0) * cosW0 - twoSqrtAAlpha;
        setCoeffs(b0_, b1_, b2_, a0_, a1_, a2_);
    }

    void setHighShelf(double fc, double gainDb, double sr, double slope = 1.0) {
        double A = std::pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * kPi * fc / sr;
        double cosW0 = std::cos(w0);
        double sinW0 = std::sin(w0);
        double alpha = sinW0 * 0.5 * std::sqrt((A + 1.0 / A) * (1.0 / slope - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

        double b0_ = A * ((A + 1.0) + (A - 1.0) * cosW0 + twoSqrtAAlpha);
        double b1_ = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW0);
        double b2_ = A * ((A + 1.0) + (A - 1.0) * cosW0 - twoSqrtAAlpha);
        double a0_ = (A + 1.0) - (A - 1.0) * cosW0 + twoSqrtAAlpha;
        double a1_ = 2.0 * ((A - 1.0) - (A + 1.0) * cosW0);
        double a2_ = (A + 1.0) - (A - 1.0) * cosW0 - twoSqrtAAlpha;
        setCoeffs(b0_, b1_, b2_, a0_, a1_, a2_);
    }

    inline float processSample(float x, int ch) {
        double out = b0 * x + z1[ch];
        z1[ch] = b1 * x - a1 * out + z2[ch];
        z2[ch] = b2 * x - a2 * out;
        return static_cast<float>(out);
    }

    void processStereo(float* buf, int numFrames) {
        for (int i = 0; i < numFrames; ++i) {
            buf[i * 2]     = processSample(buf[i * 2], 0);
            buf[i * 2 + 1] = processSample(buf[i * 2 + 1], 1);
        }
    }
};

struct Compressor {
    float thresholdDb = -20.0f;
    float ratio       = 2.5f;
    float attackMs    = 25.0f;
    float releaseMs   = 150.0f;

    void processStereo(float* buf, int numFrames, int sr) const {
        float attCoeff = std::exp(-1.0f / (0.001f * attackMs * sr));
        float relCoeff = std::exp(-1.0f / (0.001f * releaseMs * sr));
        float env = 0.0f;
        float slope = 1.0f - (1.0f / std::max(1.0f, ratio));

        for (int i = 0; i < numFrames; ++i) {
            float l = buf[i * 2];
            float r = buf[i * 2 + 1];
            float level = std::max(std::fabs(l), std::fabs(r));

            if (level > env) {
                env = attCoeff * env + (1.0f - attCoeff) * level;
            } else {
                env = relCoeff * env + (1.0f - relCoeff) * level;
            }

            float envDb = linToDb(env);
            float gainDb = 0.0f;
            if (envDb > thresholdDb) {
                gainDb = -(envDb - thresholdDb) * slope;
            }
            float g = dbToLin(gainDb);
            buf[i * 2]     = l * g;
            buf[i * 2 + 1] = r * g;
        }
    }
};

struct Limiter {
    float thresholdDb = -1.0f;
    float releaseMs   = 50.0f;

    void processStereo(float* buf, int numFrames, int sr) const {
        float threshLin = dbToLin(thresholdDb);
        float relCoeff  = std::exp(-1.0f / (0.001f * releaseMs * sr));
        float gain = 1.0f;

        for (int i = 0; i < numFrames; ++i) {
            float l = buf[i * 2];
            float r = buf[i * 2 + 1];
            float peak = std::max(std::fabs(l), std::fabs(r));
            float targetGain = (peak > threshLin) ? (threshLin / peak) : 1.0f;

            if (targetGain < gain) {
                gain = targetGain;
            } else {
                gain = relCoeff * gain + (1.0f - relCoeff) * targetGain;
            }

            buf[i * 2]     = clampf(l * gain, -threshLin, threshLin);
            buf[i * 2 + 1] = clampf(r * gain, -threshLin, threshLin);
        }
    }
};

void applySubtleChorus(float* buf, int numFrames, int sr, float rateHz, float depth, float mix) {
    int maxDelay = static_cast<int>(0.03f * sr) + 4;
    std::vector<float> delayL(maxDelay, 0.0f), delayR(maxDelay, 0.0f);
    int writeIdx = 0;
    float baseDelay = 0.0065f * sr;
    float modDepth  = depth * 0.003f * sr;

    for (int i = 0; i < numFrames; ++i) {
        float l = buf[i * 2];
        float r = buf[i * 2 + 1];
        delayL[writeIdx] = l;
        delayR[writeIdx] = r;

        float phase = 2.0f * kPi * rateHz * (static_cast<float>(i) / sr);
        float dL = baseDelay + modDepth * std::sin(phase);
        float dR = baseDelay + modDepth * std::sin(phase + kPi * 0.5f);

        auto readInterp = [&](const std::vector<float>& dBuf, float dSamples) {
            float rPos = static_cast<float>(writeIdx) - dSamples;
            while (rPos < 0.0f) rPos += maxDelay;
            int idx0 = static_cast<int>(rPos) % maxDelay;
            int idx1 = (idx0 + 1) % maxDelay;
            float frac = rPos - std::floor(rPos);
            return dBuf[idx0] * (1.0f - frac) + dBuf[idx1] * frac;
        };

        float wetL = readInterp(delayL, dL);
        float wetR = readInterp(delayR, dR);

        buf[i * 2]     = l * (1.0f - mix) + wetL * mix;
        buf[i * 2 + 1] = r * (1.0f - mix) + wetR * mix;

        writeIdx = (writeIdx + 1) % maxDelay;
    }
}

void applyStereoReverb(
    float* buf,
    int numFrames,
    int sr,
    float roomSize,
    float damping,
    float wetLevel,
    float dryLevel
) {
    if (wetLevel <= 0.001f) {
        for (int i = 0; i < numFrames * 2; ++i) buf[i] *= dryLevel;
        return;
    }

    const double srScale = static_cast<double>(sr) / 44100.0;
    const int baseComb[4]    = {1116, 1188, 1277, 1356};
    const int baseAllpass[2] = {556, 441};
    const int stereoSpread   = 23;

    float feedback = clampf(0.55f + roomSize * 0.35f, 0.50f, 0.90f);
    float damp1    = clampf(damping * 0.6f, 0.05f, 0.65f);
    float damp2    = 1.0f - damp1;

    struct Comb {
        std::vector<float> buffer;
        int idx = 0;
        float filterStore = 0.0f;
        void init(int len) { buffer.assign(std::max(1, len), 0.0f); idx = 0; filterStore = 0.0f; }
        inline float process(float input, float fb, float d1, float d2) {
            float output = buffer[idx];
            filterStore = output * d2 + filterStore * d1;
            buffer[idx] = input + filterStore * fb;
            idx = (idx + 1) % static_cast<int>(buffer.size());
            return output;
        }
    };

    struct Allpass {
        std::vector<float> buffer;
        int idx = 0;
        void init(int len) { buffer.assign(std::max(1, len), 0.0f); idx = 0; }
        inline float process(float input) {
            float bufOut = buffer[idx];
            float output = -input + bufOut;
            buffer[idx] = input + bufOut * 0.5f;
            idx = (idx + 1) % static_cast<int>(buffer.size());
            return output;
        }
    };

    Comb combL[4], combR[4];
    Allpass apL[2], apR[2];
    for (int k = 0; k < 4; ++k) {
        combL[k].init(static_cast<int>(baseComb[k] * srScale));
        combR[k].init(static_cast<int>((baseComb[k] + stereoSpread) * srScale));
    }
    for (int k = 0; k < 2; ++k) {
        apL[k].init(static_cast<int>(baseAllpass[k] * srScale));
        apR[k].init(static_cast<int>((baseAllpass[k] + stereoSpread) * srScale));
    }

    for (int i = 0; i < numFrames; ++i) {
        float inL = buf[i * 2];
        float inR = buf[i * 2 + 1];
        float monoIn = (inL + inR) * 0.055f;

        float outL = 0.0f, outR = 0.0f;
        for (int k = 0; k < 4; ++k) {
            outL += combL[k].process(monoIn, feedback, damp1, damp2);
            outR += combR[k].process(monoIn, feedback, damp1, damp2);
        }
        for (int k = 0; k < 2; ++k) {
            outL = apL[k].process(outL);
            outR = apR[k].process(outR);
        }

        buf[i * 2]     = inL * dryLevel + outL * wetLevel;
        buf[i * 2 + 1] = inR * dryLevel + outR * wetLevel;
    }
}

float measureIntegratedLufs(const float* buf, int numFrames, int sr) {
    if (numFrames < sr / 10) return -24.0f;

    Biquad shelf, hp;
    shelf.setHighShelf(1681.97, 3.9998, sr, 1.0);
    hp.setHighpass(38.135, sr, 0.5003);

    int blockLen = std::max(1, static_cast<int>(0.400 * sr));
    int hopLen   = std::max(1, static_cast<int>(0.100 * sr));

    std::vector<float> kBuf(numFrames * 2);
    for (int i = 0; i < numFrames; ++i) {
        float l = hp.processSample(shelf.processSample(buf[i * 2], 0), 0);
        float r = hp.processSample(shelf.processSample(buf[i * 2 + 1], 1), 1);
        kBuf[i * 2]     = l * l;
        kBuf[i * 2 + 1] = r * r;
    }

    std::vector<double> blockPowers;
    for (int start = 0; start + blockLen <= numFrames; start += hopLen) {
        double sumL = 0.0, sumR = 0.0;
        for (int j = 0; j < blockLen; ++j) {
            sumL += kBuf[(start + j) * 2];
            sumR += kBuf[(start + j) * 2 + 1];
        }
        double meanPower = (sumL + sumR) / blockLen;
        double lufs = -0.691 + 10.0 * std::log10(std::max(meanPower, 1e-12));
        if (lufs > -70.0) blockPowers.push_back(meanPower);
    }

    if (blockPowers.empty()) return -30.0f;

    double avgPower = std::accumulate(blockPowers.begin(), blockPowers.end(), 0.0) / blockPowers.size();
    double relGateLufs = -0.691 + 10.0 * std::log10(std::max(avgPower, 1e-12)) - 10.0;

    double gatedSum = 0.0;
    int gatedCount = 0;
    for (double p : blockPowers) {
        double lufs = -0.691 + 10.0 * std::log10(std::max(p, 1e-12));
        if (lufs >= relGateLufs) {
            gatedSum += p;
            ++gatedCount;
        }
    }
    if (gatedCount == 0) return -30.0f;
    return static_cast<float>(-0.691 + 10.0 * std::log10(std::max(gatedSum / gatedCount, 1e-12)));
}

void fftRadix2(std::vector<std::complex<float>>& a) {
    const int n = static_cast<int>(a.size());
    for (int i = 1, j = 0; i < n; ++i) {
        int bit = n >> 1;
        for (; j & bit; bit >>= 1) j ^= bit;
        j ^= bit;
        if (i < j) std::swap(a[i], a[j]);
    }
    for (int len = 2; len <= n; len <<= 1) {
        float ang = -2.0f * kPi / len;
        std::complex<float> wlen(std::cos(ang), std::sin(ang));
        for (int i = 0; i < n; i += len) {
            std::complex<float> w(1.0f, 0.0f);
            for (int j = 0; j < len / 2; ++j) {
                std::complex<float> u = a[i + j];
                std::complex<float> v = a[i + j + len / 2] * w;
                a[i + j]           = u + v;
                a[i + j + len / 2] = u - v;
                w *= wlen;
            }
        }
    }
}

float percentile(std::vector<float> v, float p) {
    if (v.empty()) return 0.0f;
    std::sort(v.begin(), v.end());
    float idx = clampf(p * 0.01f * (v.size() - 1), 0.0f, static_cast<float>(v.size() - 1));
    int lo = static_cast<int>(idx);
    int hi = std::min(lo + 1, static_cast<int>(v.size() - 1));
    float frac = idx - lo;
    return v[lo] * (1.0f - frac) + v[hi] * frac;
}

}  // namespace

// ===========================================================================
// Real-Time Adaptive Acoustic Analyzer (Spectral Target Matching + Transient Classifier)
// ===========================================================================

AutoProfile analyzeAudio(const float* interleavedStereo, int numFrames, int sampleRate) {
    AutoProfile prof;
    if (!interleavedStereo || numFrames < sampleRate / 4) return prof;

    std::vector<float> mono(numFrames);
    double sumSq = 0.0, midSq = 0.0, sideSq = 0.0;
    float maxAbs = 0.0f;

    for (int i = 0; i < numFrames; ++i) {
        float l = interleavedStereo[i * 2];
        float r = interleavedStereo[i * 2 + 1];
        float m = 0.5f * (l + r);
        float s = 0.5f * (l - r);
        mono[i] = m;
        sumSq  += static_cast<double>(m) * m;
        midSq  += static_cast<double>(m) * m;
        sideSq += static_cast<double>(s) * s;
        maxAbs = std::max(maxAbs, std::fabs(m));
    }

    float lufs = measureIntegratedLufs(interleavedStereo, numFrames, sampleRate);
    float peakDb = linToDb(maxAbs);
    float rmsDb  = linToDb(static_cast<float>(std::sqrt(sumSq / numFrames)));
    float crestDb = peakDb - rmsDb;

    // 400ms frames for dynamic range & noise floor
    int win400 = std::max(1, static_cast<int>(0.4f * sampleRate));
    int hop200 = std::max(1, win400 / 2);
    std::vector<float> frameRmsDb;
    for (int start = 0; start + win400 <= numFrames; start += hop200) {
        double fSq = 0.0;
        for (int j = 0; j < win400; ++j) {
            float x = mono[start + j];
            fSq += static_cast<double>(x) * x;
        }
        frameRmsDb.push_back(linToDb(static_cast<float>(std::sqrt(fSq / win400))));
    }

    float noiseFloorDb = percentile(frameRmsDb, 10.0f);
    float activeThresh = std::max(-55.0f, noiseFloorDb + 6.0f);
    std::vector<float> activeFrames;
    for (float v : frameRmsDb) {
        if (v > activeThresh) activeFrames.push_back(v);
    }
    if (activeFrames.size() < 3) activeFrames = frameRmsDb;
    float dynamicRangeDb = percentile(activeFrames, 95.0f) - percentile(activeFrames, 20.0f);

    // 7-band FFT spectrum (4096-pt)
    const int nFft = 4096;
    const int hopFft = 2048;
    const int nBins = nFft / 2 + 1;
    std::vector<float> hann(nFft);
    for (int i = 0; i < nFft; ++i) {
        hann[i] = 0.5f * (1.0f - std::cos(2.0f * kPi * i / (nFft - 1)));
    }

    std::vector<double> powerSpec(nBins, 0.0);
    int specCount = 0;
    int totalFftFrames = std::max(1, (numFrames - nFft) / hopFft + 1);
    int step = std::max(1, totalFftFrames / 200);
    float rmsLinThresh = dbToLin(activeThresh);

    std::vector<std::complex<float>> fftBuf(nFft);
    for (int idx = 0; idx < totalFftFrames; idx += step) {
        int start = idx * hopFft;
        if (start + nFft > numFrames) break;
        double segSq = 0.0;
        for (int j = 0; j < nFft; ++j) {
            float x = mono[start + j];
            segSq += static_cast<double>(x) * x;
        }
        if (std::sqrt(segSq / nFft) < rmsLinThresh && specCount > 0) continue;

        for (int j = 0; j < nFft; ++j) {
            fftBuf[j] = std::complex<float>(mono[start + j] * hann[j], 0.0f);
        }
        fftRadix2(fftBuf);
        for (int b = 0; b < nBins; ++b) {
            powerSpec[b] += std::norm(fftBuf[b]);
        }
        ++specCount;
    }
    if (specCount == 0) specCount = 1;
    for (int b = 0; b < nBins; ++b) powerSpec[b] /= specCount;

    auto bandDb = [&](float fLo, float fHi) -> float {
        double sum = 0.0;
        int cnt = 0;
        for (int b = 0; b < nBins; ++b) {
            float f = static_cast<float>(b) * sampleRate / nFft;
            if (f >= fLo && f <= fHi) {
                sum += powerSpec[b];
                ++cnt;
            }
        }
        if (cnt == 0) return -60.0f;
        return static_cast<float>(10.0 * std::log10(std::max(sum / cnt, 1e-12)));
    };

    float midRefDb   = bandDb(500.0f, 1800.0f);
    float subDb      = bandDb(20.0f, 90.0f)      - midRefDb;
    float warmthDb   = bandDb(100.0f, 200.0f)    - midRefDb;
    float boxDb      = bandDb(220.0f, 450.0f)    - midRefDb;
    float presenceDb = bandDb(2200.0f, 4200.0f)  - midRefDb;
    float sibilDb    = bandDb(5500.0f, 8000.0f)  - bandDb(1500.0f, 4000.0f);
    float airRelDb   = bandDb(8000.0f, 16000.0f) - midRefDb;

    // Exact boxiness resonant peak (220-440 Hz) & optimal vocal presence peak (2200-3600 Hz)
    float boxPeakHz = 340.0f;
    double bestBoxP = -1.0;
    float presPeakHz = 2600.0f;
    double bestPresP = -1.0;
    for (int b = 0; b < nBins; ++b) {
        float f = static_cast<float>(b) * sampleRate / nFft;
        if (f >= 220.0f && f <= 440.0f && powerSpec[b] > bestBoxP) {
            bestBoxP = powerSpec[b];
            boxPeakHz = f;
        }
        if (f >= 2200.0f && f <= 3600.0f && powerSpec[b] > bestPresP) {
            bestPresP = powerSpec[b];
            presPeakHz = f;
        }
    }

    // 50ms transient density & room wetness classifier
    int win50 = std::max(1, static_cast<int>(0.05f * sampleRate));
    int n50 = numFrames / win50;
    float roomWetness = 0.35f;
    float transientDensity = 0.5f;
    if (n50 >= 10) {
        std::vector<float> envDb(n50);
        for (int k = 0; k < n50; ++k) {
            double s = 0.0;
            for (int j = 0; j < win50; ++j) {
                float x = mono[k * win50 + j];
                s += static_cast<double>(x) * x;
            }
            envDb[k] = linToDb(static_cast<float>(std::sqrt(s / win50)));
        }
        std::vector<float> activeDrops;
        int sharpAttacks = 0;
        int activeCount = 0;
        for (int k = 0; k < n50 - 1; ++k) {
            if (envDb[k] > activeThresh) {
                ++activeCount;
                activeDrops.push_back(std::max(0.0f, envDb[k] - envDb[k + 1]));
                if (envDb[k + 1] - envDb[k] > 4.5f) ++sharpAttacks;
            }
        }
        float p90Drop = activeDrops.size() >= 5 ? percentile(activeDrops, 90.0f) : 6.0f;
        roomWetness = clampf((8.5f - p90Drop) / 5.0f, 0.0f, 1.0f);
        transientDensity = activeCount > 0 ? clampf(static_cast<float>(sharpAttacks) / (activeCount * 0.28f), 0.0f, 1.0f) : 0.5f;
    }

    float stereoRatio = static_cast<float>(std::sqrt(sideSq / numFrames) /
                                           (std::sqrt(midSq / numFrames) + 1e-9));

    // Target-Curve Spectral Matching (Studio Acoustic + Vocal Reference):
    // Target warmth ~ +1.0 dB vs mid; box ~ -2.0 dB; presence ~ -5.5 dB; air ~ -11.0 dB
    float warmthCorrection = clampf((1.0f - warmthDb) * 0.55f, -2.5f, 3.5f);
    float boxExcess        = boxDb - (-1.5f);
    float deboxPct         = std::round(clampf(30.0f + boxExcess * 11.0f, 10.0f, 95.0f));
    float highpassHz       = clampf(90.0f + (subDb - 1.5f) * 3.5f, 80.0f, 125.0f);
    float compScore        = 30.0f + (dynamicRangeDb - 7.0f) * 3.8f + (crestDb - 11.0f) * 2.0f + transientDensity * 12.0f;
    float compressionPct   = std::round(clampf(compScore, 18.0f, 92.0f));
    float brightnessPct    = std::round(clampf(45.0f + (-12.5f - airRelDb) * 3.6f, 12.0f, 95.0f));
    float presenceCorr     = clampf((-6.5f - presenceDb) * 0.35f + 1.0f, -1.0f, 3.5f);
    float deEssDb          = clampf(-std::max(0.0f, sibilDb + 6.5f) * 0.70f, -4.5f, 0.0f);
    float reverbPct        = std::round(clampf(55.0f - roomWetness * 42.0f, 8.0f, 65.0f));
    float roomSize         = clampf(0.34f - roomWetness * 0.14f, 0.18f, 0.36f);

    // Adaptive compressor ballistics: fast for percussive strumming, smooth for fingerstyle/ballads
    float attackMs  = 28.0f - transientDensity * 18.0f;   // 28 ms .. 10 ms
    float releaseMs = 175.0f - transientDensity * 90.0f;  // 175 ms .. 85 ms

    prof.deboxPct         = deboxPct;
    prof.compressionPct   = compressionPct;
    prof.brightnessPct    = brightnessPct;
    prof.reverbPct        = reverbPct;
    prof.highpassHz       = highpassHz;
    prof.warmthDb         = warmthCorrection;
    prof.deboxFreqHz      = boxPeakHz;
    prof.presenceFreqHz   = presPeakHz;
    prof.presenceDb       = presenceCorr;
    prof.deEssDb          = deEssDb;
    prof.roomSize         = roomSize;
    prof.attackMs         = attackMs;
    prof.releaseMs        = releaseMs;
    prof.addStereoWidth   = stereoRatio < 0.06f;

    prof.lufs             = lufs;
    prof.peakDb           = peakDb;
    prof.crestDb          = crestDb;
    prof.dynamicRangeDb   = dynamicRangeDb;
    prof.boxDb            = boxDb;
    prof.airRelDb         = airRelDb;
    prof.sibilanceDb      = sibilDb;
    prof.roomWetness      = roomWetness;
    prof.transientDensity = transientDensity;
    return prof;
}

void processAudio(
    const float* inInterleaved,
    float* outInterleaved,
    int numFrames,
    int sampleRate,
    const ProcessParams& params
) {
    if (!inInterleaved || !outInterleaved || numFrames <= 0) return;

    std::copy(inInterleaved, inInterleaved + numFrames * 2, outInterleaved);

    // 0. Pre-chain adaptive gain staging to -18.0 LUFS so compressors always hit sweet spot
    float inputLufs = measureIntegratedLufs(outInterleaved, numFrames, sampleRate);
    if (std::isfinite(inputLufs) && inputLufs > -60.0f) {
        float preGain = dbToLin(clampf(-18.0f - inputLufs, -12.0f, 18.0f));
        for (int i = 0; i < numFrames * 2; ++i) outInterleaved[i] *= preGain;
    }

    // Base parameters (Auto profile or defaults)
    float hpHz       = params.useAutoProfile ? params.autoProfile.highpassHz     : 95.0f;
    float warmthDb   = params.useAutoProfile ? params.autoProfile.warmthDb       : 0.0f;
    float deboxHz    = params.useAutoProfile ? params.autoProfile.deboxFreqHz    : 340.0f;
    float presHz     = params.useAutoProfile ? params.autoProfile.presenceFreqHz : 2600.0f;
    float presenceDb = params.useAutoProfile ? params.autoProfile.presenceDb     : 1.2f;
    float deEssDb    = params.useAutoProfile ? params.autoProfile.deEssDb        : 0.0f;
    float roomSize   = params.useAutoProfile ? params.autoProfile.roomSize       : 0.28f;
    float attackMs   = params.useAutoProfile ? params.autoProfile.attackMs       : 22.0f;
    float releaseMs  = params.useAutoProfile ? params.autoProfile.releaseMs      : 135.0f;
    bool  addWidth   = params.useAutoProfile ? params.autoProfile.addStereoWidth : false;

    float deboxGain  = clampf(-(params.deboxPct / 100.0f) * 8.0f, -8.0f, 0.0f);
    float compRatio1 = clampf(1.3f + (params.compressionPct / 100.0f) * 4.7f, 1.3f, 6.0f);
    float compThresh = -15.0f - (params.compressionPct / 100.0f) * 10.0f; // -15 .. -25 dB
    float shelfGain  = clampf((params.brightnessPct / 100.0f) * 7.0f - 1.0f, -1.0f, 6.5f);
    float wetLevel   = clampf((params.reverbPct / 100.0f) * 0.55f, 0.0f, 0.55f);
    float damping    = 0.45f;
    float chorusMix  = addWidth ? 0.07f : 0.0f;

    // Distinct Vibe Modes (0=Auto, 1=Natural, 2=Warm, 3=Crisp, 4=Studio)
    switch (params.vibeMode) {
        case 1:  // Natural: ultra-transparent acoustic mic feel
            compRatio1 = 1.8f;
            compThresh = -17.0f;
            warmthDb   = clampf(warmthDb + 0.5f, -2.0f, 3.0f);
            presenceDb = 0.4f;
            shelfGain  = 0.8f;
            wetLevel   = 0.08f;
            roomSize   = 0.20f;
            damping    = 0.55f;
            chorusMix  = 0.0f;
            break;
        case 2:  // Warm: rich low-mid guitar body, tamed highs, lush dark room
            hpHz       = 80.0f;
            warmthDb   = clampf(warmthDb + 3.2f, 1.5f, 5.0f);
            presenceDb = -0.8f;
            shelfGain  = 0.0f;
            deEssDb    = std::min(deEssDb, -2.2f);
            compRatio1 = 2.6f;
            wetLevel   = 0.22f;
            roomSize   = 0.35f;
            damping    = 0.78f;
            chorusMix  = 0.04f;
            break;
        case 3:  // Crisp: tight low end, punchy vocal forward, airy top-end
            hpHz       = 118.0f;
            warmthDb   = -1.2f;
            deboxGain  = std::min(deboxGain, -3.5f);
            presenceDb = 3.2f;
            shelfGain  = 4.8f;
            compRatio1 = 4.2f;
            compThresh = -22.0f;
            attackMs   = 12.0f;
            wetLevel   = 0.16f;
            roomSize   = 0.24f;
            damping    = 0.25f;
            chorusMix  = 0.06f;
            break;
        case 4:  // Studio: wide stereo sheen, lush booth space, glued pop-acoustic polish
            warmthDb   = clampf(warmthDb + 1.2f, -1.0f, 3.0f);
            presenceDb = 2.2f;
            shelfGain  = 3.4f;
            compRatio1 = 3.5f;
            compThresh = -21.0f;
            wetLevel   = 0.28f;
            roomSize   = 0.42f;
            damping    = 0.38f;
            chorusMix  = 0.12f;
            break;
        default:
            break;
    }

    // 1. Highpass
    Biquad hp;
    hp.setHighpass(hpHz, sampleRate);
    hp.processStereo(outInterleaved, numFrames);

    // 2. Adaptive Low-Shelf Warmth (150 Hz)
    if (std::fabs(warmthDb) > 0.15f) {
        Biquad warmth;
        warmth.setLowShelf(150.0, warmthDb, sampleRate, 0.9);
        warmth.processStereo(outInterleaved, numFrames);
    }

    // 3. Targeted Room De-Box Peak Cut
    Biquad debox;
    debox.setPeak(deboxHz, deboxGain, 1.8, sampleRate);
    debox.processStereo(outInterleaved, numFrames);

    // 4. Adaptive Optical-style Compressor + Transient Glue
    Compressor comp1{compThresh, compRatio1, attackMs, releaseMs};
    comp1.processStereo(outInterleaved, numFrames, sampleRate);

    Compressor comp2{-16.0f, 3.2f, std::max(8.0f, attackMs * 0.65f), 90.0f};
    comp2.processStereo(outInterleaved, numFrames, sampleRate);

    // 5. Targeted Vocal Presence
    if (std::fabs(presenceDb) > 0.1f) {
        Biquad presence;
        presence.setPeak(presHz, presenceDb, 1.4, sampleRate);
        presence.processStereo(outInterleaved, numFrames);
    }

    // 6. Optional De-Esser (6200 Hz)
    if (deEssDb < -0.2f) {
        Biquad deEss;
        deEss.setPeak(6200.0, deEssDb, 2.0, sampleRate);
        deEss.processStereo(outInterleaved, numFrames);
    }

    // 7. High-Shelf Air (6800 Hz — clearly audible even on phone speakers)
    if (std::fabs(shelfGain) > 0.1f) {
        Biquad shelf;
        shelf.setHighShelf(6800.0, shelfGain, sampleRate, 0.9);
        shelf.processStereo(outInterleaved, numFrames);
    }

    // 8. Stereo Width / Chorus
    if (chorusMix > 0.01f) {
        applySubtleChorus(outInterleaved, numFrames, sampleRate, 0.38f, 0.12f, chorusMix);
    }

    // 9. Stereo Studio Reverb
    applyStereoReverb(outInterleaved, numFrames, sampleRate, roomSize, damping, wetLevel, 0.88f);

    // 10. Pre-master limiter + -14.0 LUFS normalization + final -1.0 dB brick-wall limiter
    Limiter preLim{-1.0f, 50.0f};
    preLim.processStereo(outInterleaved, numFrames, sampleRate);

    float currentLufs = measureIntegratedLufs(outInterleaved, numFrames, sampleRate);
    if (std::isfinite(currentLufs) && currentLufs > -65.0f) {
        float normGain = dbToLin(clampf(-14.0f - currentLufs, -18.0f, 24.0f));
        for (int i = 0; i < numFrames * 2; ++i) outInterleaved[i] *= normGain;
    }

    Limiter finalLim{-1.0f, 50.0f};
    finalLim.processStereo(outInterleaved, numFrames, sampleRate);
}

}  // namespace studiochain
