package com.studiochain.acoustic

data class AutoProfile(
    val deboxPct: Float = 50f,
    val compressionPct: Float = 50f,
    val brightnessPct: Float = 50f,
    val reverbPct: Float = 45f,
    val highpassHz: Float = 95f,
    val warmthDb: Float = 0f,
    val deboxFreqHz: Float = 340f,
    val presenceFreqHz: Float = 2600f,
    val presenceDb: Float = 1.2f,
    val deEssDb: Float = 0f,
    val roomSize: Float = 0.28f,
    val attackMs: Float = 20f,
    val releaseMs: Float = 130f,
    val addStereoWidth: Boolean = false,
    val lufs: Float = -24f,
    val peakDb: Float = -6f,
    val crestDb: Float = 12f,
    val dynamicRangeDb: Float = 10f,
    val boxDb: Float = 0f,
    val airRelDb: Float = -14f,
    val sibilanceDb: Float = -12f,
    val roomWetness: Float = 0.35f,
    val transientDensity: Float = 0.5f,
)

object DspBridge {
    init {
        System.loadLibrary("studiochain_dsp")
    }

    private external fun nativeAnalyzeAudio(
        pcmInterleaved: FloatArray,
        sampleRate: Int,
    ): FloatArray

    private external fun nativeProcessAudio(
        pcmInterleaved: FloatArray,
        sampleRate: Int,
        deboxPct: Float,
        compressionPct: Float,
        brightnessPct: Float,
        reverbPct: Float,
        vibeMode: Int,
        useAutoProfile: Boolean,
        highpassHz: Float,
        warmthDb: Float,
        deboxFreqHz: Float,
        presenceFreqHz: Float,
        presenceDb: Float,
        deEssDb: Float,
        roomSize: Float,
        attackMs: Float,
        releaseMs: Float,
        addStereoWidth: Boolean,
    ): FloatArray

    fun analyzeAudio(pcmInterleaved: FloatArray, sampleRate: Int): AutoProfile {
        val r = nativeAnalyzeAudio(pcmInterleaved, sampleRate)
        return AutoProfile(
            deboxPct = r[0],
            compressionPct = r[1],
            brightnessPct = r[2],
            reverbPct = r[3],
            highpassHz = r[4],
            warmthDb = r[5],
            deboxFreqHz = r[6],
            presenceFreqHz = r[7],
            presenceDb = r[8],
            deEssDb = r[9],
            roomSize = r[10],
            attackMs = r[11],
            releaseMs = r[12],
            addStereoWidth = r[13] > 0.5f,
            lufs = r[14],
            peakDb = r[15],
            crestDb = r[16],
            dynamicRangeDb = r[17],
            boxDb = r[18],
            airRelDb = r[19],
            sibilanceDb = r[20],
            roomWetness = r[21],
            transientDensity = r[22],
        )
    }

    fun processAudio(
        pcmInterleaved: FloatArray,
        sampleRate: Int,
        deboxPct: Float,
        compressionPct: Float,
        brightnessPct: Float,
        reverbPct: Float,
        vibeMode: Int,
        autoProfile: AutoProfile?,
    ): FloatArray {
        val prof = autoProfile ?: AutoProfile()
        return nativeProcessAudio(
            pcmInterleaved = pcmInterleaved,
            sampleRate = sampleRate,
            deboxPct = deboxPct,
            compressionPct = compressionPct,
            brightnessPct = brightnessPct,
            reverbPct = reverbPct,
            vibeMode = vibeMode,
            useAutoProfile = (autoProfile != null),
            highpassHz = prof.highpassHz,
            warmthDb = prof.warmthDb,
            deboxFreqHz = prof.deboxFreqHz,
            presenceFreqHz = prof.presenceFreqHz,
            presenceDb = prof.presenceDb,
            deEssDb = prof.deEssDb,
            roomSize = prof.roomSize,
            attackMs = prof.attackMs,
            releaseMs = prof.releaseMs,
            addStereoWidth = prof.addStereoWidth,
        )
    }
}
