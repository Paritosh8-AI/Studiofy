#include <jni.h>
#include <vector>
#include "studiochain_dsp.h"

extern "C" {

JNIEXPORT jfloatArray JNICALL
Java_com_studiochain_acoustic_DspBridge_nativeAnalyzeAudio(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray pcmInterleaved,
    jint sampleRate
) {
    jsize len = env->GetArrayLength(pcmInterleaved);
    int numFrames = len / 2;
    jfloat* ptr = env->GetFloatArrayElements(pcmInterleaved, nullptr);

    studiochain::AutoProfile prof = studiochain::analyzeAudio(ptr, numFrames, sampleRate);
    env->ReleaseFloatArrayElements(pcmInterleaved, ptr, JNI_ABORT);

    jfloat packed[23] = {
        prof.deboxPct,
        prof.compressionPct,
        prof.brightnessPct,
        prof.reverbPct,
        prof.highpassHz,
        prof.warmthDb,
        prof.deboxFreqHz,
        prof.presenceFreqHz,
        prof.presenceDb,
        prof.deEssDb,
        prof.roomSize,
        prof.attackMs,
        prof.releaseMs,
        prof.addStereoWidth ? 1.0f : 0.0f,
        prof.lufs,
        prof.peakDb,
        prof.crestDb,
        prof.dynamicRangeDb,
        prof.boxDb,
        prof.airRelDb,
        prof.sibilanceDb,
        prof.roomWetness,
        prof.transientDensity
    };

    jfloatArray out = env->NewFloatArray(23);
    env->SetFloatArrayRegion(out, 0, 23, packed);
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_studiochain_acoustic_DspBridge_nativeProcessAudio(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray pcmInterleaved,
    jint sampleRate,
    jfloat deboxPct,
    jfloat compressionPct,
    jfloat brightnessPct,
    jfloat reverbPct,
    jint vibeMode,
    jboolean useAutoProfile,
    jfloat highpassHz,
    jfloat warmthDb,
    jfloat deboxFreqHz,
    jfloat presenceFreqHz,
    jfloat presenceDb,
    jfloat deEssDb,
    jfloat roomSize,
    jfloat attackMs,
    jfloat releaseMs,
    jboolean addStereoWidth
) {
    jsize len = env->GetArrayLength(pcmInterleaved);
    int numFrames = len / 2;
    jfloat* inPtr = env->GetFloatArrayElements(pcmInterleaved, nullptr);

    studiochain::ProcessParams params;
    params.deboxPct       = deboxPct;
    params.compressionPct = compressionPct;
    params.brightnessPct  = brightnessPct;
    params.reverbPct      = reverbPct;
    params.vibeMode       = vibeMode;
    params.useAutoProfile = (useAutoProfile == JNI_TRUE);
    params.autoProfile.highpassHz     = highpassHz;
    params.autoProfile.warmthDb       = warmthDb;
    params.autoProfile.deboxFreqHz    = deboxFreqHz;
    params.autoProfile.presenceFreqHz = presenceFreqHz;
    params.autoProfile.presenceDb     = presenceDb;
    params.autoProfile.deEssDb        = deEssDb;
    params.autoProfile.roomSize       = roomSize;
    params.autoProfile.attackMs       = attackMs;
    params.autoProfile.releaseMs      = releaseMs;
    params.autoProfile.addStereoWidth = (addStereoWidth == JNI_TRUE);

    std::vector<float> outBuf(len);
    studiochain::processAudio(pcmInterleaved ? inPtr : nullptr, outBuf.data(), numFrames, sampleRate, params);
    env->ReleaseFloatArrayElements(pcmInterleaved, inPtr, JNI_ABORT);

    jfloatArray out = env->NewFloatArray(len);
    env->SetFloatArrayRegion(out, 0, len, outBuf.data());
    return out;
}

}  // extern "C"
