package com.studiochain.acoustic

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class DecodedAudio(
    val pcmStereo48k: FloatArray,
    val sampleRate: Int = 48000,
    val hasVideoTrack: Boolean = false,
)

object MediaAudioProcessor {

    const val TARGET_SR = 48000

    fun getFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "recording"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "recording"
    }

    /**
     * Extract a lightweight scaled video thumbnail (~640x360) in ~30ms without bloating RAM.
     */
    fun loadVideoThumbnail(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(context, uri)
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                mmr.getScaledFrameAtTime(
                    500_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    640,
                    360,
                )
            } else {
                mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            mmr.release()
            bmp
        }.getOrNull()
    }

    /**
     * Decode audio from any video or audio Uri into 48 kHz stereo float32 PCM.
     * Optionally limits decoding to [maxSeconds] for fast 15s previews.
     */
    fun decodeToStereo48k(
        context: Context,
        uri: Uri,
        maxSeconds: Float? = null,
    ): DecodedAudio {
        val extractor = MediaExtractor()
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            extractor.setDataSource(pfd.fileDescriptor)
        } ?: error("Cannot open selected file.")

        var audioTrackIdx = -1
        var hasVideo = false
        var audioFormat: MediaFormat? = null

        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) hasVideo = true
            if (mime.startsWith("audio/") && audioTrackIdx == -1) {
                audioTrackIdx = i
                audioFormat = fmt
            }
        }
        require(audioTrackIdx >= 0 && audioFormat != null) { "No audio track found in file." }

        extractor.selectTrack(audioTrackIdx)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
        val srcSampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val srcChannels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(audioFormat, null, null, 0)
        codec.start()

        val rawFloats = ArrayList<Float>(srcSampleRate * 2 * 15)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var actualSr = srcSampleRate
        var actualCh = srcChannels
        var isFloatPcm = false
        val maxSrcSamples = maxSeconds?.let { (it * srcSampleRate * srcChannels).toInt() }

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            actualSr = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            actualCh = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            isFloatPcm = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val le = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)
                            if (isFloatPcm) {
                                val fb = le.asFloatBuffer()
                                while (fb.hasRemaining()) rawFloats.add(fb.get())
                            } else {
                                val sb = le.asShortBuffer()
                                while (sb.hasRemaining()) rawFloats.add(sb.get() / 32768.0f)
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                        if (maxSrcSamples != null && rawFloats.size >= maxSrcSamples) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop(); codec.release() }
            runCatching { extractor.release() }
        }

        // Convert to stereo
        val srcFrames = rawFloats.size / maxOf(1, actualCh)
        val stereoSrc = FloatArray(srcFrames * 2)
        if (actualCh == 1) {
            for (i in 0 until srcFrames) {
                val s = rawFloats[i]
                stereoSrc[i * 2] = s
                stereoSrc[i * 2 + 1] = s
            }
        } else {
            for (i in 0 until srcFrames) {
                stereoSrc[i * 2] = rawFloats[i * actualCh]
                stereoSrc[i * 2 + 1] = rawFloats[i * actualCh + 1]
            }
        }

        // Linear resample to 48,000 Hz if needed
        val finalStereo = if (actualSr == TARGET_SR) {
            stereoSrc
        } else {
            resampleStereo(stereoSrc, actualSr, TARGET_SR)
        }

        val capped = if (maxSeconds != null) {
            val maxSamples = (maxSeconds * TARGET_SR).toInt() * 2
            if (finalStereo.size > maxSamples) finalStereo.copyOf(maxSamples) else finalStereo
        } else {
            finalStereo
        }

        return DecodedAudio(capped, TARGET_SR, hasVideo)
    }

    private fun resampleStereo(src: FloatArray, srcSr: Int, dstSr: Int): FloatArray {
        val srcFrames = src.size / 2
        if (srcFrames < 2) return src
        val ratio = srcSr.toDouble() / dstSr.toDouble()
        val dstFrames = (srcFrames / ratio).roundToInt().coerceAtLeast(1)
        val dst = FloatArray(dstFrames * 2)
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcFrames - 1)
            val frac = (pos - idx0).toFloat()
            dst[i * 2]     = src[idx0 * 2] * (1f - frac) + src[idx1 * 2] * frac
            dst[i * 2 + 1] = src[idx0 * 2 + 1] * (1f - frac) + src[idx1 * 2 + 1] * frac
        }
        return dst
    }

    /**
     * Save mastered stereo PCM as a 16-bit 48 kHz WAV into Music/StudioChain Acoustic/.
     */
    fun exportWavToMediaStore(
        context: Context,
        pcmStereo: FloatArray,
        sampleRate: Int,
        baseName: String,
    ): Uri {
        val fileName = "${baseName}_mastered.wav"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Studiofy")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Failed to create MediaStore WAV entry.")

        resolver.openOutputStream(uri)?.use { os ->
            val dataBytes = pcmStereo.size * 2
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(36 + dataBytes)
                put("WAVE".toByteArray())
                put("fmt ".toByteArray())
                putInt(16)
                putShort(1) // PCM
                putShort(2) // Stereo
                putInt(sampleRate)
                putInt(sampleRate * 4)
                putShort(4)
                putShort(16)
                put("data".toByteArray())
                putInt(dataBytes)
            }.array()
            os.write(header)

            val chunkFrames = 8192
            val byteBuf = ByteBuffer.allocate(chunkFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < pcmStereo.size) {
                byteBuf.clear()
                val end = minOf(pcmStereo.size, idx + chunkFrames * 2)
                while (idx < end) {
                    val s = (pcmStereo[idx++].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    byteBuf.putShort(s)
                }
                os.write(byteBuf.array(), 0, byteBuf.position())
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    /**
     * Mux mastered stereo PCM (encoded as AAC 256 kbps) onto the original video stream
     * WITHOUT re-encoding the video track, and save to Movies/StudioChain Acoustic/.
     */
    fun exportVideoToMediaStore(
        context: Context,
        sourceVideoUri: Uri,
        masteredPcm: FloatArray,
        sampleRate: Int,
        baseName: String,
    ): Uri {
        val extractor = MediaExtractor()
        context.contentResolver.openFileDescriptor(sourceVideoUri, "r")?.use { pfd ->
            extractor.setDataSource(pfd.fileDescriptor)
        } ?: error("Cannot open source video.")

        var videoTrackIdx = -1
        var videoFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) {
                videoTrackIdx = i
                videoFormat = fmt
                break
            }
        }
        require(videoTrackIdx >= 0 && videoFormat != null) { "No video stream found." }

        // Preserve original video orientation (e.g. 90/180/270 for portrait phone recordings)
        var orientationDegrees = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
            videoFormat.getInteger(MediaFormat.KEY_ROTATION)
        } else {
            0
        }
        if (orientationDegrees == 0) {
            runCatching {
                val mmr = MediaMetadataRetriever()
                mmr.setDataSource(context, sourceVideoUri)
                val rotStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                mmr.release()
                if (rotStr != null) orientationDegrees = rotStr.toIntOrNull() ?: 0
            }
        }

        val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        // Write straight to MediaStore FileDescriptor (eliminates temp file + 200MB copy)
        val fileName = "${baseName}_mastered.mp4"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Studiofy")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val outUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Failed to create MediaStore MP4 entry.")

        val outPfd = resolver.openFileDescriptor(outUri, "rw")
            ?: error("Failed to open output MP4 descriptor.")

        val muxer = MediaMuxer(outPfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (orientationDegrees != 0) {
            muxer.setOrientationHint(orientationDegrees)
        }
        val outVideoTrack = muxer.addTrack(videoFormat)
        var outAudioTrack = -1
        var muxerStarted = false

        val encodedAudioPackets = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>(8192)
        val encInfo = MediaCodec.BufferInfo()
        val shortScratch = ShortArray(16384)
        var pcmOffset = 0
        var inputDone = false
        var outputDone = false

        try {
            // 1. Fast-drain AAC encoding loop (2ms timeout, drains all ready outputs per cycle)
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(2_000)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (pcmOffset >= masteredPcm.size) {
                            val ptsUs = (pcmOffset / 2) * 1_000_000L / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxShorts = minOf(inBuf.remaining() / 2, shortScratch.size)
                            val count = minOf(maxShorts, masteredPcm.size - pcmOffset)
                            val ptsUs = (pcmOffset / 2) * 1_000_000L / sampleRate
                            for (k in 0 until count) {
                                val v = masteredPcm[pcmOffset + k]
                                val clamped = if (v > 1f) 1f else if (v < -1f) -1f else v
                                shortScratch[k] = (clamped * 32767f).toInt().toShort()
                            }
                            inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shortScratch, 0, count)
                            pcmOffset += count
                            encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                        }
                    }
                }

                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (inputDone) 2_000 else 0)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            outAudioTrack = muxer.addTrack(encoder.outputFormat)
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                val bytes = ByteArray(encInfo.size)
                                outBuf.position(encInfo.offset)
                                outBuf.get(bytes)
                                val copyInfo = MediaCodec.BufferInfo().apply {
                                    set(0, encInfo.size, encInfo.presentationTimeUs, encInfo.flags)
                                }
                                encodedAudioPackets.add(bytes to copyInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                                break
                            }
                        }
                        else -> break
                    }
                }
            }

            if (outAudioTrack < 0) {
                outAudioTrack = muxer.addTrack(encoder.outputFormat)
            }

            muxer.start()
            muxerStarted = true

            // 2. Copy original video samples with 2MB direct ByteBuffer (zero-copy JNI)
            extractor.selectTrack(videoTrackIdx)
            val vBuf = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val vInfo = MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.readSampleData(vBuf, 0)
                if (sampleSize < 0) break
                vInfo.offset = 0
                vInfo.size = sampleSize
                vInfo.presentationTimeUs = extractor.sampleTime
                vInfo.flags = extractor.sampleFlags
                muxer.writeSampleData(outVideoTrack, vBuf, vInfo)
                extractor.advance()
            }

            // 3. Write AAC audio samples
            for ((bytes, aInfo) in encodedAudioPackets) {
                muxer.writeSampleData(outAudioTrack, ByteBuffer.wrap(bytes), aInfo)
            }
        } finally {
            runCatching { encoder.stop(); encoder.release() }
            runCatching { extractor.release() }
            runCatching { if (muxerStarted) muxer.stop(); muxer.release() }
            runCatching { outPfd.close() }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(outUri, values, null, null)
        }
        return outUri
    }
}
