#pragma once

#include <cstdint>
#include <vector>

namespace studiochain {

struct AutoProfile {
    // 0..100 slider targets
    float deboxPct         = 50.0f;
    float compressionPct   = 50.0f;
    float brightnessPct    = 50.0f;
    float reverbPct        = 45.0f;

    // Adaptive tailor-made DSP parameters
    float highpassHz       = 95.0f;
    float warmthDb         = 0.0f;     // 150 Hz LowShelf (-2.5 .. +3.5 dB)
    float deboxFreqHz      = 340.0f;   // 220 .. 440 Hz resonant peak
    float presenceFreqHz   = 2600.0f;  // 2200 .. 3600 Hz
    float presenceDb       = 1.2f;     // -1.5 .. +3.5 dB
    float deEssDb          = 0.0f;     // -4.5 .. 0.0 dB
    float roomSize         = 0.28f;
    float attackMs         = 20.0f;    // adaptive to transient density
    float releaseMs        = 130.0f;   // adaptive to transient density
    bool  addStereoWidth   = false;

    // Measured acoustic features
    float lufs             = -24.0f;
    float peakDb           = -6.0f;
    float crestDb          = 12.0f;
    float dynamicRangeDb   = 10.0f;
    float boxDb            = 0.0f;
    float airRelDb         = -14.0f;
    float sibilanceDb      = -12.0f;
    float roomWetness      = 0.35f;
    float transientDensity = 0.5f;     // 0 = smooth ballad, 1 = percussive strum
};

struct ProcessParams {
    float deboxPct         = 50.0f;
    float compressionPct   = 50.0f;
    float brightnessPct    = 50.0f;
    float reverbPct        = 50.0f;

    // 0 = Auto/Standard, 1 = Natural, 2 = Warm, 3 = Crisp, 4 = Studio
    int   vibeMode         = 0;

    bool  useAutoProfile   = false;
    AutoProfile autoProfile;
};

AutoProfile analyzeAudio(const float* interleavedStereo, int numFrames, int sampleRate);

void processAudio(
    const float* inInterleaved,
    float* outInterleaved,
    int numFrames,
    int sampleRate,
    const ProcessParams& params
);

}  // namespace studiochain
