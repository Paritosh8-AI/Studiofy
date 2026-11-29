package com.studiochain.acoustic

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ProcessingMode { AUTO, FAST }
enum class AbMode { RAW, MASTERED }

enum class TonePreset(
    val vibeId: Int,
    val label: String,
    val subtitle: String,
    val debox: Float,
    val comp: Float,
    val brightness: Float,
    val reverb: Float,
) {
    NATURAL(1, "Natural", "Transparent mic cleanup", 35f, 28f, 20f, 15f),
    WARM(2, "Warm", "Rich acoustic body", 60f, 45f, 10f, 55f),
    CRISP(3, "Crisp", "Forward vocal air", 65f, 78f, 88f, 38f),
    STUDIO(4, "Studio", "Full radio polish", 55f, 65f, 65f, 75f),
}

data class StudioUiState(
    val selectedUri: Uri? = null,
    val fileName: String = "",
    val videoThumbnail: Bitmap? = null,
    val hasVideoTrack: Boolean = false,
    val isFullscreenVideo: Boolean = false,
    val mode: ProcessingMode = ProcessingMode.AUTO,
    val activePreset: TonePreset? = null,
    val fineTuneExpanded: Boolean = false,
    val deboxPct: Float = 50f,
    val compressionPct: Float = 50f,
    val brightnessPct: Float = 50f,
    val reverbPct: Float = 45f,
    val exportVideo: Boolean = true,
    val exportWav: Boolean = false,
    val abMode: AbMode = AbMode.MASTERED,
    val isAnalyzing: Boolean = false,
    val isRenderingPreview: Boolean = false,
    val isPlayingPreview: Boolean = false,
    val previewPlaybackProgress: Float = 0f,
    val songDurationMs: Int = 0,
    val seekVersion: Int = 0,
    val waveformBars: List<Float> = emptyList(),
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "Pick a cover video to Studiofy",
    val autoProfile: AutoProfile? = null,
    val hasPreviewReady: Boolean = false,
    val lastExportedVideoUri: Uri? = null,
    val lastExportedWavUri: Uri? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(StudioUiState())
    val ui: StateFlow<StudioUiState> = _ui.asStateFlow()

    private val previewPlayer = PreviewPlayer()
    private var rawPreviewPcm: FloatArray? = null
    private var masteredPreviewPcm: FloatArray? = null
    private var isMasteredUpToDate: Boolean = false
    private var liveTweakJob: Job? = null

    fun onFileSelected(uri: Uri) {
        val ctx = getApplication<Application>()
        val name = MediaAudioProcessor.getFileName(ctx, uri)
        previewPlayer.stop()
        liveTweakJob?.cancel()
        rawPreviewPcm = null
        masteredPreviewPcm = null
        isMasteredUpToDate = false

        _ui.update {
            it.copy(
                selectedUri = uri,
                fileName = name,
                videoThumbnail = null,
                hasVideoTrack = false,
                isFullscreenVideo = false,
                autoProfile = null,
                activePreset = null,
                hasPreviewReady = false,
                isPlayingPreview = false,
                previewPlaybackProgress = 0f,
                songDurationMs = 0,
                waveformBars = emptyList(),
                lastExportedVideoUri = null,
                lastExportedWavUri = null,
                progress = 0f,
                statusText = "Loaded: $name",
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            val thumb = MediaAudioProcessor.loadVideoThumbnail(ctx, uri)
            if (thumb != null) {
                _ui.update { it.copy(videoThumbnail = thumb, hasVideoTrack = true) }
            }
        }

        studiofyCover()
    }

    fun setFullscreenVideo(fullscreen: Boolean) {
        _ui.update {
            it.copy(
                isFullscreenVideo = fullscreen,
                seekVersion = it.seekVersion + 1,
            )
        }
    }

    fun toggleFineTune() {
        _ui.update { it.copy(fineTuneExpanded = !it.fineTuneExpanded) }
    }

    fun applyPreset(preset: TonePreset) {
        _ui.update {
            it.copy(
                activePreset = preset,
                deboxPct = preset.debox,
                compressionPct = preset.comp,
                brightnessPct = preset.brightness,
                reverbPct = preset.reverb,
                abMode = AbMode.MASTERED,
                statusText = "Vibe: ${preset.label}",
            )
        }
        if (_ui.value.selectedUri != null) {
            applyLiveMix(restartIfStopped = true)
        }
    }

    fun setDebox(v: Float) {
        isMasteredUpToDate = false
        _ui.update { it.copy(deboxPct = v, activePreset = null) }
        scheduleLiveTweak()
    }

    fun setCompression(v: Float) {
        isMasteredUpToDate = false
        _ui.update { it.copy(compressionPct = v, activePreset = null) }
        scheduleLiveTweak()
    }

    fun setBrightness(v: Float) {
        isMasteredUpToDate = false
        _ui.update { it.copy(brightnessPct = v, activePreset = null) }
        scheduleLiveTweak()
    }

    fun setReverb(v: Float) {
        isMasteredUpToDate = false
        _ui.update { it.copy(reverbPct = v, activePreset = null) }
        scheduleLiveTweak()
    }

    fun setExportVideo(v: Boolean) = _ui.update { it.copy(exportVideo = v) }
    fun setExportWav(v: Boolean)   = _ui.update { it.copy(exportWav = v) }

    private fun scheduleLiveTweak() {
        if (_ui.value.selectedUri == null || _ui.value.isAnalyzing || _ui.value.isExporting) return
        liveTweakJob?.cancel()
        liveTweakJob = viewModelScope.launch(Dispatchers.Default) {
            delay(180)
            applyLiveMixInternal(restartIfStopped = true)
        }
    }

    fun onToneTweakFinished() {
        if (_ui.value.selectedUri == null || _ui.value.isAnalyzing || _ui.value.isExporting) return
        liveTweakJob?.cancel()
        liveTweakJob = viewModelScope.launch(Dispatchers.Default) {
            applyLiveMixInternal(restartIfStopped = true)
        }
    }

    private fun applyLiveMix(restartIfStopped: Boolean) {
        liveTweakJob?.cancel()
        liveTweakJob = viewModelScope.launch(Dispatchers.Default) {
            applyLiveMixInternal(restartIfStopped = restartIfStopped)
        }
    }

    private suspend fun applyLiveMixInternal(restartIfStopped: Boolean) {
        val uri = _ui.value.selectedUri ?: return
        try {
            val ctx = getApplication<Application>()
            val rawFull = rawPreviewPcm ?: MediaAudioProcessor.decodeToStereo48k(ctx, uri, maxSeconds = null).pcmStereo48k
            val durMs = ((rawFull.size / 2) * 1000L / MediaAudioProcessor.TARGET_SR).toInt()
            val cur = _ui.value
            val mastered = DspBridge.processAudio(
                pcmInterleaved = rawFull,
                sampleRate = MediaAudioProcessor.TARGET_SR,
                deboxPct = cur.deboxPct,
                compressionPct = cur.compressionPct,
                brightnessPct = cur.brightnessPct,
                reverbPct = cur.reverbPct,
                vibeMode = cur.activePreset?.vibeId ?: 0,
                autoProfile = cur.autoProfile,
            )
            val bars = PreviewPlayer.computeWaveformBars(mastered, 56)
            rawPreviewPcm = rawFull
            masteredPreviewPcm = mastered
            isMasteredUpToDate = true

            _ui.update {
                it.copy(
                    hasPreviewReady = true,
                    songDurationMs = durMs,
                    abMode = AbMode.MASTERED,
                    waveformBars = bars,
                    statusText = if (it.activePreset != null) "Vibe: ${it.activePreset.label}" else "Live mix updated",
                )
            }

            if (previewPlayer.isPlaying) {
                previewPlayer.updateMasteredBuffer(mastered)
                previewPlayer.setMastered(true)
            } else if (restartIfStopped) {
                startDualPlayback()
            }
        } catch (_: Exception) {
        }
    }

    fun studiofyCover() {
        val uri = _ui.value.selectedUri ?: return
        if (_ui.value.isAnalyzing || _ui.value.isExporting) return

        previewPlayer.stop()
        liveTweakJob?.cancel()
        _ui.update {
            it.copy(
                mode = ProcessingMode.AUTO,
                activePreset = null,
                isAnalyzing = true,
                isPlayingPreview = false,
                statusText = "Analyzing full song acoustics…",
            )
        }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val ctx = getApplication<Application>()
                val decoded = rawPreviewPcm?.let {
                    DecodedAudio(it, MediaAudioProcessor.TARGET_SR, _ui.value.hasVideoTrack)
                } ?: MediaAudioProcessor.decodeToStereo48k(ctx, uri, maxSeconds = null)

                val prof = DspBridge.analyzeAudio(decoded.pcmStereo48k, decoded.sampleRate)
                val mastered = DspBridge.processAudio(
                    pcmInterleaved = decoded.pcmStereo48k,
                    sampleRate = decoded.sampleRate,
                    deboxPct = prof.deboxPct,
                    compressionPct = prof.compressionPct,
                    brightnessPct = prof.brightnessPct,
                    reverbPct = prof.reverbPct,
                    vibeMode = 0,
                    autoProfile = prof,
                )
                val bars = PreviewPlayer.computeWaveformBars(mastered, 56)
                val durMs = ((decoded.pcmStereo48k.size / 2) * 1000L / decoded.sampleRate).toInt()
                rawPreviewPcm = decoded.pcmStereo48k
                masteredPreviewPcm = mastered
                isMasteredUpToDate = true

                val styleTag = if (prof.transientDensity > 0.6f) "Percussive" else "Smooth"
                _ui.update {
                    it.copy(
                        isAnalyzing = false,
                        hasVideoTrack = decoded.hasVideoTrack || it.hasVideoTrack,
                        autoProfile = prof,
                        deboxPct = prof.deboxPct,
                        compressionPct = prof.compressionPct,
                        brightnessPct = prof.brightnessPct,
                        reverbPct = prof.reverbPct,
                        hasPreviewReady = true,
                        songDurationMs = durMs,
                        waveformBars = bars,
                        previewPlaybackProgress = 0f,
                        seekVersion = it.seekVersion + 1,
                        abMode = AbMode.MASTERED,
                        statusText = "Studiofied ($styleTag • ${prof.deboxFreqHz.toInt()} Hz)",
                    )
                }
                startDualPlayback()
            } catch (e: Exception) {
                _ui.update { it.copy(isAnalyzing = false, statusText = "Error: ${e.message}") }
            }
        }
    }

    fun renderAndPlayPreview() {
        val state = _ui.value
        if (state.selectedUri == null || state.isRenderingPreview || state.isAnalyzing || state.isExporting) return

        if (previewPlayer.isPlaying) {
            seekPreview(0f)
            return
        }
        if (rawPreviewPcm != null && masteredPreviewPcm != null) {
            _ui.update { it.copy(previewPlaybackProgress = 0f, seekVersion = it.seekVersion + 1) }
            startDualPlayback()
            return
        }

        _ui.update { it.copy(isRenderingPreview = true, statusText = "Preparing full-song preview…") }
        viewModelScope.launch(Dispatchers.Default) {
            applyLiveMixInternal(restartIfStopped = true)
            _ui.update { it.copy(isRenderingPreview = false) }
        }
    }

    fun setAbMode(ab: AbMode) {
        val wantMastered = (ab == AbMode.MASTERED)
        _ui.update { it.copy(abMode = ab) }

        if (previewPlayer.isPlaying) {
            previewPlayer.setMastered(wantMastered)
            _ui.update {
                it.copy(statusText = if (wantMastered) "Listening: Studiofy Master" else "Listening: Original Raw")
            }
        } else if (_ui.value.hasPreviewReady) {
            startDualPlayback()
        }
    }

    fun seekPreview(fraction: Float) {
        val raw = rawPreviewPcm ?: return
        previewPlayer.seekToFraction(fraction, raw.size / 2)
        _ui.update {
            it.copy(
                previewPlaybackProgress = fraction.coerceIn(0f, 1f),
                seekVersion = it.seekVersion + 1,
            )
        }
    }

    private fun startDualPlayback() {
        val raw = rawPreviewPcm ?: return
        val mastered = masteredPreviewPcm ?: return
        val startMastered = (_ui.value.abMode == AbMode.MASTERED)

        _ui.update {
            it.copy(
                isPlayingPreview = true,
                statusText = if (startMastered) {
                    val v = it.activePreset?.label
                    if (v != null) "Listening: $v Vibe" else "Listening: Studiofy Master"
                } else {
                    "Listening: Original Raw"
                },
            )
        }
        previewPlayer.playDual(
            rawInterleaved = raw,
            masteredInterleaved = mastered,
            sampleRate = MediaAudioProcessor.TARGET_SR,
            startMastered = startMastered,
            onProgress = { frac -> _ui.update { it.copy(previewPlaybackProgress = frac) } },
            onComplete = {
                _ui.update {
                    it.copy(
                        isPlayingPreview = false,
                        previewPlaybackProgress = 0f,
                        seekVersion = it.seekVersion + 1,
                        statusText = "Track finished — tap Play or Share",
                    )
                }
            },
        )
    }

    fun stopPreview() {
        previewPlayer.stop()
        _ui.update {
            it.copy(
                isPlayingPreview = false,
                previewPlaybackProgress = 0f,
                seekVersion = it.seekVersion + 1,
                statusText = "Playback stopped",
            )
        }
    }

    fun masterAndExport(onExportedForShare: ((Uri, String) -> Unit)? = null) {
        val state = _ui.value
        val uri = state.selectedUri ?: return
        if (state.isExporting) return

        previewPlayer.stop()
        liveTweakJob?.cancel()
        _ui.update {
            it.copy(
                isExporting = true,
                isPlayingPreview = false,
                progress = 0.08f,
                statusText = "Preparing master…",
            )
        }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val ctx = getApplication<Application>()
                val decoded = rawPreviewPcm?.let {
                    DecodedAudio(it, MediaAudioProcessor.TARGET_SR, _ui.value.hasVideoTrack)
                } ?: MediaAudioProcessor.decodeToStereo48k(ctx, uri, maxSeconds = null)

                _ui.update { it.copy(progress = 0.35f, hasVideoTrack = decoded.hasVideoTrack) }

                val cur = _ui.value
                val mastered = if (isMasteredUpToDate && masteredPreviewPcm != null) {
                    // Already mastered at exact current settings — skip redundant DSP pass!
                    masteredPreviewPcm!!
                } else {
                    val prof = cur.autoProfile ?: DspBridge.analyzeAudio(decoded.pcmStereo48k, decoded.sampleRate)
                    val vibeId = cur.activePreset?.vibeId ?: 0
                    _ui.update { it.copy(progress = 0.50f, statusText = "Mastering to -14 LUFS…") }
                    DspBridge.processAudio(
                        pcmInterleaved = decoded.pcmStereo48k,
                        sampleRate = decoded.sampleRate,
                        deboxPct = cur.deboxPct,
                        compressionPct = cur.compressionPct,
                        brightnessPct = cur.brightnessPct,
                        reverbPct = cur.reverbPct,
                        vibeMode = vibeId,
                        autoProfile = prof,
                    ).also {
                        masteredPreviewPcm = it
                        isMasteredUpToDate = true
                    }
                }
                _ui.update { it.copy(progress = 0.78f) }

                val baseName = cur.fileName.substringBeforeLast('.')
                var savedWav: Uri? = null
                var savedVideo: Uri? = null

                if (cur.exportWav || !decoded.hasVideoTrack) {
                    savedWav = MediaAudioProcessor.exportWavToMediaStore(ctx, mastered, decoded.sampleRate, baseName)
                }
                if (cur.exportVideo && decoded.hasVideoTrack) {
                    _ui.update { it.copy(progress = 0.88f, statusText = "Saving video (original aspect ratio)…") }
                    savedVideo = MediaAudioProcessor.exportVideoToMediaStore(ctx, uri, mastered, decoded.sampleRate, baseName)
                }

                _ui.update {
                    it.copy(
                        isExporting = false,
                        progress = 1.0f,
                        lastExportedVideoUri = savedVideo,
                        lastExportedWavUri = savedWav,
                        statusText = "Saved to Gallery / Studiofy!",
                    )
                }

                val shareTarget = savedVideo ?: savedWav
                if (shareTarget != null && onExportedForShare != null) {
                    val mime = if (savedVideo != null) "video/mp4" else "audio/wav"
                    onExportedForShare(shareTarget, mime)
                }
            } catch (e: Exception) {
                _ui.update { it.copy(isExporting = false, statusText = "Export failed: ${e.message}") }
            }
        }
    }

    override fun onCleared() {
        previewPlayer.stop()
        super.onCleared()
    }
}
