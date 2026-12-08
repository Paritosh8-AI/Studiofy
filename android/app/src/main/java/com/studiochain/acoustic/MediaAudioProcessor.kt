package com.studiochain.acoustic

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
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
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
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

        val chunkSize = 65536
        val chunks = ArrayList<FloatArray>()
        var curChunk = FloatArray(chunkSize)
        var curPos = 0
        var totalSamples = 0
        val shortScratch = ShortArray(16384)
        val floatScratch = FloatArray(16384)

        fun appendFloat(v: Float) {
            if (curPos == chunkSize) {
                chunks.add(curChunk)
                curChunk = FloatArray(chunkSize)
                curPos = 0
            }
            curChunk[curPos++] = v
            totalSamples++
        }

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
                    val inIdx = codec.dequeueInputBuffer(2_000)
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

                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(info, if (inputDone) 2_000 else 0)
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
                                    while (fb.hasRemaining()) {
                                        val n = minOf(fb.remaining(), floatScratch.size)
                                        fb.get(floatScratch, 0, n)
                                        for (k in 0 until n) appendFloat(floatScratch[k])
                                    }
                                } else {
                                    val sb = le.asShortBuffer()
                                    while (sb.hasRemaining()) {
                                        val n = minOf(sb.remaining(), shortScratch.size)
                                        sb.get(shortScratch, 0, n)
                                        for (k in 0 until n) appendFloat(shortScratch[k] / 32768.0f)
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                                break
                            }
                            if (maxSrcSamples != null && totalSamples >= maxSrcSamples) {
                                outputDone = true
                                break
                            }
                        }
                        else -> break
                    }
                }
            }
        } finally {
            runCatching { codec.stop(); codec.release() }
            runCatching { extractor.release() }
        }

        if (curPos > 0) chunks.add(curChunk)

        // Convert primitive chunks directly to stereo & free chunks immediately
        fun readSrc(idx: Int): Float = chunks[idx / chunkSize][idx % chunkSize]

        val ch = maxOf(1, actualCh)
        val srcFrames = totalSamples / ch
        val stereoSrc = FloatArray(srcFrames * 2)
        if (ch == 1) {
            for (i in 0 until srcFrames) {
                val s = readSrc(i)
                stereoSrc[i * 2] = s
                stereoSrc[i * 2 + 1] = s
            }
        } else {
            for (i in 0 until srcFrames) {
                stereoSrc[i * 2] = readSrc(i * ch)
                stereoSrc[i * 2 + 1] = readSrc(i * ch + 1)
            }
        }
        chunks.clear()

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
     * Mux mastered stereo PCM (encoded as AAC 256 kbps) onto the original video stream,
     * composite the small bottom-right "Mix & Mastered using Studiofy" watermark,
     * and save to Movies/Studiofy/.
     */
    @OptIn(UnstableApi::class)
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

        val rawW = if (videoFormat.containsKey(MediaFormat.KEY_WIDTH)) videoFormat.getInteger(MediaFormat.KEY_WIDTH) else 1080
        val rawH = if (videoFormat.containsKey(MediaFormat.KEY_HEIGHT)) videoFormat.getInteger(MediaFormat.KEY_HEIGHT) else 1920
        val displayW = if (orientationDegrees == 90 || orientationDegrees == 270) rawH else rawW
        val displayH = if (orientationDegrees == 90 || orientationDegrees == 270) rawW else rawH
        val minDisplayDim = minOf(displayW, displayH).coerceAtLeast(360)

        val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val stamp = System.currentTimeMillis()
        val tempMuxFile = File(context.cacheDir, "studiofy_mux_$stamp.mp4")
        val tempWatermarkedFile = File(context.cacheDir, "studiofy_wm_$stamp.mp4")

        val muxer = MediaMuxer(tempMuxFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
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
            // 1. Fast-drain AAC encoding loop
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

            // 2. Copy original video samples into temp mux MP4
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

            // 3. Write mastered AAC audio samples
            for ((bytes, aInfo) in encodedAudioPackets) {
                muxer.writeSampleData(outAudioTrack, ByteBuffer.wrap(bytes), aInfo)
            }
        } finally {
            runCatching { encoder.stop(); encoder.release() }
            runCatching { extractor.release() }
            runCatching { if (muxerStarted) muxer.stop(); muxer.release() }
        }

        // 4. Burn subtle top-right watermark via Media3 Transformer (falls back to tempMuxFile on failure)
        var finalSourceFile = tempMuxFile
        val wmBitmap = createWatermarkBitmap(context, minDisplayDim)
        val watermarkedOk = runCatching {
            applyBottomRightWatermark(context, tempMuxFile, tempWatermarkedFile, wmBitmap)
        }.getOrDefault(false)
        wmBitmap.recycle()
        if (watermarkedOk && tempWatermarkedFile.exists() && tempWatermarkedFile.length() > 0L) {
            finalSourceFile = tempWatermarkedFile
        }

        // 5. Write final MP4 into MediaStore Movies/Studiofy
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

        try {
            resolver.openOutputStream(outUri)?.use { outStream ->
                FileInputStream(finalSourceFile).use { inStream ->
                    inStream.copyTo(outStream, bufferSize = 256 * 1024)
                }
            } ?: error("Failed to open output MP4 stream.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(outUri, values, null, null)
            }
        } finally {
            runCatching { tempMuxFile.delete() }
            runCatching { tempWatermarkedFile.delete() }
        }

        return outUri
    }

    private fun createWatermarkBitmap(context: Context, minDisplayDim: Int): Bitmap {
        val line1 = "Mix & Mastered using"
        val textSizePx = (minDisplayDim * 0.017f).coerceIn(13f, 26f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = textSizePx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            setShadowLayer(textSizePx * 0.14f, 0f, textSizePx * 0.05f, Color.argb(170, 0, 0, 0))
        }
        val textW = textPaint.measureText(line1)
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent

        val wmDrawable = ContextCompat.getDrawable(context, R.drawable.studiofy_wordmark)
        val wmH = textSizePx * 1.45f
        val wmW = wmH * (3982f / 1270f)

        val contentW = maxOf(textW, wmW)
        val gap = textSizePx * 0.20f
        val padH = textSizePx * 0.85f
        val padV = textSizePx * 0.50f

        val bmpW = (contentW + padH * 2f).roundToInt().coerceAtLeast(24)
        val bmpH = (textH + gap + wmH + padV * 2f).roundToInt().coerceAtLeast(24)
        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 10, 10, 14)
        }
        val radius = textSizePx * 0.85f
        canvas.drawRoundRect(RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), radius, radius, bgPaint)

        // Line 1: centered "Mix & Mastered using"
        val line1X = (bmpW - textW) * 0.5f
        canvas.drawText(line1, line1X, padV - fm.ascent, textPaint)

        // Line 2: centered custom "studiofy" vector wordmark
        val wmLeft = ((bmpW - wmW) * 0.5f).roundToInt()
        val wmTop = (padV + textH + gap).roundToInt()
        val wmRight = (wmLeft + wmW).roundToInt()
        val wmBottom = (wmTop + wmH).roundToInt()
        wmDrawable?.setBounds(wmLeft, wmTop, wmRight, wmBottom)
        wmDrawable?.draw(canvas)

        return bitmap
    }

    @OptIn(UnstableApi::class)
    private fun applyBottomRightWatermark(
        context: Context,
        inputFile: File,
        outputFile: File,
        watermarkBitmap: Bitmap,
    ): Boolean {
        val latch = CountDownLatch(1)
        var success = false

        Handler(Looper.getMainLooper()).post {
            try {
                val overlaySettings = OverlaySettings.Builder()
                    .setOverlayFrameAnchor(1f, 1f)
                    .setBackgroundFrameAnchor(0.95f, 0.95f)
                    .setAlphaScale(0.85f)
                    .build()
                val bitmapOverlay = BitmapOverlay.createStaticBitmapOverlay(watermarkBitmap, overlaySettings)
                val effects = Effects(emptyList(), listOf(OverlayEffect(listOf(bitmapOverlay))))
                val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
                    .setEffects(effects)
                    .build()

                val transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            success = true
                            latch.countDown()
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            success = false
                            latch.countDown()
                        }
                    })
                    .build()

                transformer.start(editedItem, outputFile.absolutePath)
            } catch (_: Throwable) {
                success = false
                latch.countDown()
            }
        }

        latch.await()
        return success
    }
}
