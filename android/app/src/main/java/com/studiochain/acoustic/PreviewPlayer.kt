package com.studiochain.acoustic

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs

class PreviewPlayer {
    private val playing = AtomicBoolean(false)
    private val masteredSelected = AtomicBoolean(true)
    private val frameIndex = AtomicInteger(0)
    private val seekRequestFrame = AtomicInteger(-1)

    private var playThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var rawBuf: FloatArray? = null

    @Volatile
    private var masteredBuf: FloatArray? = null

    val isPlaying: Boolean
        get() = playing.get()

    fun setMastered(mastered: Boolean) {
        masteredSelected.set(mastered)
    }

    fun updateMasteredBuffer(newMastered: FloatArray) {
        masteredBuf = newMastered
    }

    fun seekToFraction(fraction: Float, totalFrames: Int) {
        if (totalFrames <= 0) return
        val target = (fraction.coerceIn(0f, 1f) * totalFrames).toInt().coerceIn(0, totalFrames - 1)
        seekRequestFrame.set(target)
    }

    fun playDual(
        rawInterleaved: FloatArray,
        masteredInterleaved: FloatArray,
        sampleRate: Int,
        startMastered: Boolean,
        onProgress: (Float) -> Unit,
        onComplete: () -> Unit,
    ) {
        stop()
        val totalFrames = minOf(rawInterleaved.size, masteredInterleaved.size) / 2
        if (totalFrames <= 0) return

        masteredSelected.set(startMastered)
        rawBuf = rawInterleaved
        masteredBuf = masteredInterleaved
        frameIndex.set(0)
        seekRequestFrame.set(-1)
        playing.set(true)

        playThread = thread(start = true, name = "StudioChainDualPreview") {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT,
            ).coerceAtLeast(8192)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack = track
            val chunkFrames = 1024  // ~21 ms latency for instant seamless A/B switching
            val mixBuf = FloatArray(chunkFrames * 2)
            var lastUseMastered = masteredSelected.get()
            var progressCounter = 0

            try {
                track.play()
                while (playing.get()) {
                    val seekTarget = seekRequestFrame.getAndSet(-1)
                    if (seekTarget >= 0) {
                        frameIndex.set(seekTarget)
                    }

                    val curFrame = frameIndex.get()
                    if (curFrame >= totalFrames) break

                    val framesToWrite = minOf(chunkFrames, totalFrames - curFrame)
                    val useMastered = masteredSelected.get()
                    val curRaw = rawBuf ?: rawInterleaved
                    val curMas = masteredBuf ?: masteredInterleaved
                    val src = if (useMastered) curMas else curRaw
                    val startSample = curFrame * 2

                    if (useMastered == lastUseMastered) {
                        System.arraycopy(src, startSample, mixBuf, 0, framesToWrite * 2)
                    } else {
                        // 8 ms micro-crossfade on A/B toggle so there is zero click
                        val prevSrc = if (lastUseMastered) curMas else curRaw
                        val fadeFrames = minOf(framesToWrite, (sampleRate * 0.008f).toInt().coerceAtLeast(1))
                        for (f in 0 until framesToWrite) {
                            val sIdx = startSample + f * 2
                            if (f < fadeFrames) {
                                val alpha = f.toFloat() / fadeFrames
                                mixBuf[f * 2]     = prevSrc[sIdx] * (1f - alpha) + src[sIdx] * alpha
                                mixBuf[f * 2 + 1] = prevSrc[sIdx + 1] * (1f - alpha) + src[sIdx + 1] * alpha
                            } else {
                                mixBuf[f * 2]     = src[sIdx]
                                mixBuf[f * 2 + 1] = src[sIdx + 1]
                            }
                        }
                        lastUseMastered = useMastered
                    }

                    val written = track.write(mixBuf, 0, framesToWrite * 2, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) break
                    frameIndex.addAndGet(written / 2)

                    if (++progressCounter % 3 == 0) {
                        onProgress(frameIndex.get().toFloat() / totalFrames)
                    }
                }
            } finally {
                runCatching {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
                    track.release()
                }
                audioTrack = null
                if (playing.getAndSet(false)) {
                    onProgress(0f)
                    onComplete()
                }
            }
        }
    }

    fun stop() {
        playing.set(false)
        runCatching { audioTrack?.pause(); audioTrack?.flush() }
        playThread?.join(300)
        playThread = null
    }

    companion object {
        fun computeWaveformBars(pcmInterleaved: FloatArray, barCount: Int = 48): List<Float> {
            val totalFrames = pcmInterleaved.size / 2
            if (totalFrames <= 0 || barCount <= 0) return List(barCount) { 0.15f }
            val step = maxOf(1, totalFrames / barCount)
            val peaks = FloatArray(barCount)
            var maxPeak = 1e-4f
            for (b in 0 until barCount) {
                val start = b * step
                val end = minOf(totalFrames, start + step)
                var p = 0f
                var f = start
                while (f < end) {
                    val v = maxOf(abs(pcmInterleaved[f * 2]), abs(pcmInterleaved[f * 2 + 1]))
                    if (v > p) p = v
                    f += maxOf(1, (end - start) / 16)
                }
                peaks[b] = p
                if (p > maxPeak) maxPeak = p
            }
            return peaks.map { (it / maxPeak).coerceIn(0.10f, 1.0f) }
        }
    }
}
