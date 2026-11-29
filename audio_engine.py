"""
audio_engine.py — StudioChain Acoustic
All DSP logic: FFmpeg I/O, pedalboard chains, Demucs stem separation, loudness mastering.
"""

from __future__ import annotations

import os
import sys
import subprocess
import tempfile
import shutil
import threading
from pathlib import Path
from typing import Callable, Optional

if sys.stdout is None:
    sys.stdout = open(os.devnull, "w", encoding="utf-8")
if sys.stderr is None:
    sys.stderr = open(os.devnull, "w", encoding="utf-8")

import numpy as np
import soundfile as sf
import pyloudnorm as pyln

# ---------------------------------------------------------------------------
# Optional demucs import — only fail at runtime when stem mode is requested
# ---------------------------------------------------------------------------
try:
    import torch
    from demucs.apply import apply_model
    from demucs.pretrained import get_model
    DEMUCS_AVAILABLE = True
except ImportError:
    DEMUCS_AVAILABLE = False

# ---------------------------------------------------------------------------
# pedalboard
# ---------------------------------------------------------------------------
from pedalboard import (
    Pedalboard,
    HighpassFilter,
    LowpassFilter,
    PeakFilter,
    HighShelfFilter,
    LowShelfFilter,
    Compressor,
    Gain,
    Reverb,
    Limiter,
    Chorus,
)

SAMPLE_RATE = 48_000  # project sample rate


# ============================================================
# FFmpeg helpers
# ============================================================

def _ffmpeg_bin() -> str:
    """Return the ffmpeg executable, preferring imageio-ffmpeg if available."""
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        pass
    # fall back to PATH
    candidate = shutil.which("ffmpeg")
    if candidate:
        return candidate
    raise RuntimeError(
        "ffmpeg not found. Install imageio-ffmpeg (`pip install imageio-ffmpeg`) "
        "or put ffmpeg.exe on your PATH."
    )


def extract_audio(input_path: str, out_wav: str, log: Callable[[str], None] = print) -> None:
    """Extract 48 kHz stereo WAV from any video or audio file via ffmpeg."""
    ffmpeg = _ffmpeg_bin()
    cmd = [
        ffmpeg, "-y", "-i", input_path,
        "-vn",                    # no video
        "-ar", str(SAMPLE_RATE),  # 48 kHz
        "-ac", "2",               # stereo
        "-f", "wav",
        out_wav,
    ]
    log(f"[FFmpeg] Extracting audio → {Path(out_wav).name}")
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError(f"FFmpeg extraction failed:\n{result.stderr[-2000:]}")


def mux_audio_to_video(
    original_video: str,
    mastered_wav: str,
    output_video: str,
    log: Callable[[str], None] = print,
) -> None:
    """Replace audio track in original video with mastered WAV, copy video stream."""
    ffmpeg = _ffmpeg_bin()
    cmd = [
        ffmpeg, "-y",
        "-i", original_video,
        "-i", mastered_wav,
        "-c:v", "copy",           # no video re-encode
        "-c:a", "aac",
        "-b:a", "256k",
        "-map", "0:v:0",
        "-map", "1:a:0",
        "-shortest",
        output_video,
    ]
    log(f"[FFmpeg] Muxing mastered audio → {Path(output_video).name}")
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError(f"FFmpeg mux failed:\n{result.stderr[-2000:]}")


# ============================================================
# Pedalboard chain builders
# ============================================================

def build_fast_chain(
    debox_pct: float = 50.0,
    compression_pct: float = 50.0,
    brightness_pct: float = 50.0,
    reverb_pct: float = 50.0,
    auto_profile: Optional[dict] = None,
) -> Pedalboard:
    """
    Fast Single-Track Mode chain.
    Sliders (0–100 %) modulate key parameters at render time.
    Optional auto_profile supplies fine-tuned frequencies/cuts from analyze_audio().
    """
    # --- slider scaling ---
    debox_gain = -(debox_pct / 100.0) * 5.0          # 0 → 0 dB,  100 → -5 dB
    comp_ratio_1 = 2.5 * (0.5 + compression_pct / 100.0)  # 1.25 → 5.0
    comp_makeup  = 3.0 * (compression_pct / 100.0)        # 0 → 3 dB
    shelf_gain   = (brightness_pct / 100.0) * 4.0         # 0 → 4 dB
    wet_level    = (reverb_pct / 100.0) * 0.35            # 0 → 0.35

    hp_hz        = auto_profile.get("highpass_hz", 95.0)     if auto_profile else 95.0
    debox_hz     = auto_profile.get("debox_freq_hz", 340.0)  if auto_profile else 340.0
    presence_db  = auto_profile.get("presence_db", 1.2)      if auto_profile else 1.2
    de_ess_db    = auto_profile.get("de_ess_db", 0.0)        if auto_profile else 0.0
    room_size    = auto_profile.get("room_size", 0.28)       if auto_profile else 0.28
    add_width    = auto_profile.get("add_stereo_width", False) if auto_profile else False

    plugins = [
        # 1 — Room rumble & guitar body boom
        HighpassFilter(cutoff_frequency_hz=hp_hz),

        # 2 — Boxy phone-mic resonance (auto-targeted frequency when analyzed)
        PeakFilter(cutoff_frequency_hz=debox_hz, gain_db=max(debox_gain, -5.0), q=1.8),

        # 3 — Optical-style leveling (LA-2A emulation)
        Compressor(
            threshold_db=-20.0,
            ratio=max(1.5, min(comp_ratio_1, 6.0)),
            attack_ms=25.0,
            release_ms=150.0,
        ),

        # 4 — Transient glue & punch
        Compressor(
            threshold_db=-16.0,
            ratio=3.5,
            attack_ms=15.0,
            release_ms=90.0,
        ),

        # 5 — Makeup gain
        Gain(gain_db=3.0 + comp_makeup),

        # 6 — Vocal presence (not harsh pick zing)
        PeakFilter(cutoff_frequency_hz=2600.0, gain_db=presence_db, q=1.4),
    ]

    # Optional de-esser / harshness control when detected
    if de_ess_db < -0.2:
        plugins.append(PeakFilter(cutoff_frequency_hz=6200.0, gain_db=de_ess_db, q=2.0))

    # 7 — Silky air
    plugins.append(HighShelfFilter(cutoff_frequency_hz=8500.0, gain_db=max(0.0, shelf_gain)))

    # Optional subtle stereo widening for dual-mono phone recordings
    if add_width:
        plugins.append(Chorus(rate_hz=0.35, depth=0.10, mix=0.07, centre_delay_ms=6.5))

    plugins.extend([
        # 8 — Studio booth reverb
        Reverb(
            room_size=room_size,
            damping=0.45,
            wet_level=max(0.0, min(wet_level, 0.35)),
            dry_level=0.88,
            width=0.8,
        ),

        # 9 — Brick-wall limiter
        Limiter(threshold_db=-1.0, release_ms=50.0),
    ])

    return Pedalboard(plugins)


def build_vocal_chain(
    compression_pct: float = 50.0,
    brightness_pct: float = 50.0,
    reverb_pct: float = 50.0,
) -> Pedalboard:
    """Vocal stem processing for Split-Stem Studio Mode."""
    wet = (reverb_pct / 100.0) * 0.35
    air = (brightness_pct / 100.0) * 3.5

    return Pedalboard([
        HighpassFilter(cutoff_frequency_hz=100.0),
        PeakFilter(cutoff_frequency_hz=320.0,  gain_db=-2.5, q=1.6),   # boxiness
        PeakFilter(cutoff_frequency_hz=6200.0, gain_db=-2.0, q=2.0),   # de-ess
        Compressor(threshold_db=-20.0, ratio=3.0, attack_ms=20.0, release_ms=120.0),
        PeakFilter(cutoff_frequency_hz=3000.0, gain_db=2.0, q=1.4),    # presence
        HighShelfFilter(cutoff_frequency_hz=9000.0, gain_db=max(0.0, air)),  # air
        Reverb(room_size=0.32, damping=0.42, wet_level=max(0.0, min(wet, 0.35)),
               dry_level=0.85, width=0.85),
    ])


def build_guitar_chain(
    debox_pct: float = 50.0,
    reverb_pct: float = 50.0,
) -> Pedalboard:
    """Guitar/other stem processing for Split-Stem Studio Mode."""
    mud_cut = -(debox_pct / 100.0) * 5.0
    wet = (reverb_pct / 100.0) * 0.25

    return Pedalboard([
        HighpassFilter(cutoff_frequency_hz=110.0),
        PeakFilter(cutoff_frequency_hz=280.0, gain_db=max(mud_cut, -5.0), q=1.5),  # mud
        Compressor(threshold_db=-18.0, ratio=2.5, attack_ms=20.0, release_ms=100.0),
        # subtle stereo width via chorus
        Chorus(rate_hz=0.4, depth=0.15, mix=0.10, centre_delay_ms=7.0),
        Reverb(room_size=0.25, damping=0.5, wet_level=max(0.0, min(wet, 0.30)),
               dry_level=0.90, width=0.7),
    ])


# ============================================================
# Loudness normalization
# ============================================================

def normalize_lufs(audio: np.ndarray, sr: int, target_lufs: float = -14.0) -> np.ndarray:
    """Normalize audio to target LUFS using pyloudnorm."""
    meter = pyln.Meter(sr)
    loudness = meter.integrated_loudness(audio)
    if not np.isfinite(loudness):
        return audio
    return pyln.normalize.loudness(audio, loudness, target_lufs)


def apply_final_limiter(audio: np.ndarray, sr: int, threshold_db: float = -1.0) -> np.ndarray:
    """Apply a final brick-wall limiter via pedalboard."""
    board = Pedalboard([Limiter(threshold_db=threshold_db, release_ms=50.0)])
    # pedalboard expects (channels, samples) float32
    audio_f32 = audio.astype(np.float32)
    if audio_f32.ndim == 1:
        processed = board(audio_f32[np.newaxis, :], sr)[0]
    else:
        processed = board(audio_f32.T, sr).T
    return processed


# ============================================================
# Demucs stem separation
# ============================================================

def separate_stems(
    audio: np.ndarray,
    sr: int,
    log: Callable[[str], None] = print,
) -> dict[str, np.ndarray]:
    """
    Separate audio into 'vocals' and 'other' (guitar) using htdemucs.
    Returns dict with keys 'vocals' and 'other', each (samples, 2) float32.
    """
    if not DEMUCS_AVAILABLE:
        raise RuntimeError(
            "demucs is not installed. Run: pip install demucs"
        )

    log("[Demucs] Loading htdemucs model (first run downloads ~100 MB)…")
    model = get_model("htdemucs")
    model.eval()
    device = "cpu"
    model.to(device)

    # demucs wants (1, channels, samples) float32 tensor at model's sample rate
    model_sr = model.samplerate  # usually 44100

    # resample if needed
    audio_f32 = audio.astype(np.float32)
    if audio_f32.ndim == 1:
        audio_f32 = np.stack([audio_f32, audio_f32], axis=1)

    # audio_f32: (samples, 2)  → (2, samples) for torch
    wav = torch.from_numpy(audio_f32.T).unsqueeze(0)  # (1, 2, samples)

    if sr != model_sr:
        import torchaudio.functional as F_audio
        wav = F_audio.resample(wav, sr, model_sr)

    log("[Demucs] Separating stems on CPU (this takes a few minutes)…")
    with torch.no_grad():
        sources = apply_model(model, wav, device=device, progress=False)
    # sources shape: (1, num_sources, 2, samples)
    source_names = model.sources  # e.g. ['drums', 'bass', 'other', 'vocals']

    result: dict[str, np.ndarray] = {}
    for i, name in enumerate(source_names):
        stem = sources[0, i].numpy().T  # (samples, 2)
        if sr != model_sr:
            # resample back
            stem_t = torch.from_numpy(stem.T).unsqueeze(0)
            stem_t = F_audio.resample(stem_t, model_sr, sr)
            stem = stem_t.squeeze(0).numpy().T
        result[name] = stem.astype(np.float32)

    # Merge non-vocal stems into 'other' if 4-stem model
    if 'other' not in result and len(source_names) > 2:
        others = [result[k] for k in source_names if k != 'vocals']
        min_len = min(a.shape[0] for a in others)
        result['other'] = sum(a[:min_len] for a in others)

    return result


# ============================================================
# Deep Acoustic Analyzer (Auto Mode)
# ============================================================

def _clamp(val: float, lo: float, hi: float) -> float:
    return float(max(lo, min(hi, val)))


def analyze_audio(
    audio: np.ndarray,
    sr: int,
    log: Callable[[str], None] = print,
) -> dict:
    """
    Deeply analyze raw audio (loudness, dynamics, multi-band spectrum,
    room reverberation, stereo width) and return tailored slider + DSP settings.
    """
    log("[Auto] Running deep acoustic analysis…")

    if audio.ndim == 1:
        stereo = np.stack([audio, audio], axis=1)
    else:
        stereo = audio

    mono = np.mean(stereo, axis=1).astype(np.float32)
    n_samples = mono.shape[0]
    if n_samples < sr // 4:
        return {
            "debox_pct": 50.0, "compression_pct": 50.0,
            "brightness_pct": 50.0, "reverb_pct": 45.0,
            "highpass_hz": 95.0, "debox_freq_hz": 340.0,
            "presence_db": 1.2, "de_ess_db": 0.0,
            "room_size": 0.28, "add_stereo_width": False,
            "recommended_engine": "fast",
            "metrics": {},
        }

    # ── 1. Loudness & Crest / Dynamic Range ─────────────────────────────────
    meter = pyln.Meter(sr)
    lufs = float(meter.integrated_loudness(stereo))
    if not np.isfinite(lufs):
        lufs = -30.0

    peak_db = float(20.0 * np.log10(np.max(np.abs(mono)) + 1e-9))
    rms_db  = float(20.0 * np.log10(np.sqrt(np.mean(mono ** 2)) + 1e-9))
    crest_db = peak_db - rms_db

    # 400ms frames (50% overlap) for dynamic range & noise floor
    win_400 = max(1, int(0.4 * sr))
    hop_200 = max(1, win_400 // 2)
    n_frames = max(1, (n_samples - win_400) // hop_200 + 1)
    frame_rms_db = np.empty(n_frames, dtype=np.float32)
    for i in range(n_frames):
        seg = mono[i * hop_200 : i * hop_200 + win_400]
        frame_rms_db[i] = 20.0 * np.log10(np.sqrt(np.mean(seg ** 2)) + 1e-9)

    noise_floor_db = float(np.percentile(frame_rms_db, 10))
    active_thresh  = max(-55.0, noise_floor_db + 6.0)
    active_frames  = frame_rms_db[frame_rms_db > active_thresh]
    if active_frames.size < 3:
        active_frames = frame_rms_db
    dynamic_range_db = float(np.percentile(active_frames, 95) - np.percentile(active_frames, 20))

    # ── 2. Multi-band Spectral Profile (active frames only) ─────────────────
    n_fft = 4096
    hop_fft = 2048
    hann = np.hanning(n_fft).astype(np.float32)
    freqs = np.fft.rfftfreq(n_fft, d=1.0 / sr)

    spec_accum = np.zeros(freqs.shape[0], dtype=np.float64)
    spec_count = 0
    # Sample up to 200 active windows evenly across the file for speed
    total_fft_frames = max(1, (n_samples - n_fft) // hop_fft + 1)
    step = max(1, total_fft_frames // 200)
    rms_lin_thresh = 10.0 ** (active_thresh / 20.0)

    for idx in range(0, total_fft_frames, step):
        start = idx * hop_fft
        seg = mono[start : start + n_fft]
        if seg.shape[0] < n_fft:
            break
        if np.sqrt(np.mean(seg ** 2)) < rms_lin_thresh and spec_count > 0:
            continue
        mag = np.abs(np.fft.rfft(seg * hann))
        spec_accum += mag ** 2
        spec_count += 1

    if spec_count == 0:
        spec_accum += 1e-12
        spec_count = 1

    power_spec = spec_accum / spec_count
    spec_db = 10.0 * np.log10(power_spec + 1e-12)

    def band_db(f_lo: float, f_hi: float) -> float:
        mask = (freqs >= f_lo) & (freqs <= f_hi)
        if not np.any(mask):
            return -60.0
        return float(10.0 * np.log10(np.mean(power_spec[mask]) + 1e-12))

    mid_ref_db   = band_db(500.0, 2000.0)
    sub_db       = band_db(20.0, 95.0)     - mid_ref_db
    box_db       = band_db(220.0, 450.0)   - mid_ref_db
    presence_rel = band_db(2200.0, 4200.0) - mid_ref_db
    sibilance_db = band_db(5500.0, 8000.0) - band_db(1500.0, 4000.0)
    air_rel      = band_db(8000.0, 16000.0) - mid_ref_db

    # Find exact resonant peak inside the boxy 240–420 Hz region
    box_mask = (freqs >= 240.0) & (freqs <= 420.0)
    if np.any(box_mask):
        box_freqs = freqs[box_mask]
        box_peak_hz = float(box_freqs[int(np.argmax(spec_db[box_mask]))])
    else:
        box_peak_hz = 340.0

    # ── 3. Room Reverberation / Dryness Proxy (50 ms envelope decay) ────────
    win_50 = max(1, int(0.05 * sr))
    n_50 = n_samples // win_50
    if n_50 >= 10:
        env = mono[: n_50 * win_50].reshape(n_50, win_50)
        env_db = 20.0 * np.log10(np.sqrt(np.mean(env ** 2, axis=1)) + 1e-9)
        drops = np.maximum(0.0, env_db[:-1] - env_db[1:])
        active_drops = drops[env_db[:-1] > active_thresh]
        p90_drop = float(np.percentile(active_drops, 90)) if active_drops.size >= 5 else 6.0
        # Sharp drops (> 8.5 dB/50ms) => very dry; gentle drops (< 3.5 dB/50ms) => echoey room
        room_wetness = _clamp((8.5 - p90_drop) / 5.0, 0.0, 1.0)
    else:
        room_wetness = 0.35

    # ── 4. Stereo Width ─────────────────────────────────────────────────────
    mid_sig  = 0.5 * (stereo[:, 0] + stereo[:, 1])
    side_sig = 0.5 * (stereo[:, 0] - stereo[:, 1])
    stereo_ratio = float(
        np.sqrt(np.mean(side_sig ** 2)) / (np.sqrt(np.mean(mid_sig ** 2)) + 1e-9)
    )
    add_stereo_width = stereo_ratio < 0.06

    # ── 5. Compute Intelligent Slider & DSP Overrides ───────────────────────
    # De-box: box_db typically ranges -3 dB (thin) to +6 dB (very boxy phone room)
    debox_pct = round(_clamp(35.0 + box_db * 9.0, 15.0, 95.0))

    # Highpass: more sub rumble -> higher cutoff (85 Hz to 120 Hz)
    highpass_hz = round(_clamp(95.0 + (sub_db - 2.0) * 3.0, 85.0, 120.0), 1)

    # Compression: wider dynamic range / crest -> more leveling
    comp_score = 35.0 + (dynamic_range_db - 8.0) * 3.5 + (crest_db - 12.0) * 1.8
    compression_pct = round(_clamp(comp_score, 20.0, 90.0))

    # Air & Brightness: phone mics often roll off steeply above 8 kHz (-12 to -26 dB)
    brightness_pct = round(_clamp(50.0 + (-14.0 - air_rel) * 3.2, 15.0, 90.0))

    # Presence: boost 2.6 kHz if recessed relative to midrange
    presence_db = round(_clamp(1.2 + (-8.0 - presence_rel) * 0.20, 0.3, 2.5), 2)

    # De-esser: tame harsh 6.2 kHz if sibilance_db > -7 dB
    de_ess_db = round(_clamp(-max(0.0, sibilance_db + 7.0) * 0.65, -3.5, 0.0), 2)

    # Reverb: dry recordings get studio space (45-60%); echoey rooms get minimal (10-22%)
    reverb_pct = round(_clamp(58.0 - room_wetness * 44.0, 10.0, 65.0))
    room_size  = round(_clamp(0.32 - room_wetness * 0.12, 0.18, 0.34), 2)

    # Engine choice: use Demucs Split-Stem if installed & track benefits from separation
    needs_stem = (box_db > 1.5 or dynamic_range_db > 14.0 or sibilance_db > -6.0)
    recommended_engine = "stem" if (DEMUCS_AVAILABLE and needs_stem) else "fast"

    profile = {
        "debox_pct": debox_pct,
        "compression_pct": compression_pct,
        "brightness_pct": brightness_pct,
        "reverb_pct": reverb_pct,
        "highpass_hz": highpass_hz,
        "debox_freq_hz": round(box_peak_hz, 1),
        "presence_db": presence_db,
        "de_ess_db": de_ess_db,
        "room_size": room_size,
        "add_stereo_width": add_stereo_width,
        "recommended_engine": recommended_engine,
        "metrics": {
            "lufs": round(lufs, 1),
            "peak_db": round(peak_db, 1),
            "crest_db": round(crest_db, 1),
            "dynamic_range_db": round(dynamic_range_db, 1),
            "noise_floor_db": round(noise_floor_db, 1),
            "sub_rumble_db": round(sub_db, 1),
            "box_db": round(box_db, 1),
            "box_peak_hz": round(box_peak_hz, 0),
            "presence_rel_db": round(presence_rel, 1),
            "sibilance_db": round(sibilance_db, 1),
            "air_rel_db": round(air_rel, 1),
            "room_wetness": round(room_wetness, 2),
            "stereo_ratio": round(stereo_ratio, 3),
        },
    }

    m = profile["metrics"]
    log(
        f"[Auto] Analysis complete:\n"
        f"       • Loudness: {m['lufs']} LUFS | Peak: {m['peak_db']} dBFS | Dyn Range: {m['dynamic_range_db']} dB\n"
        f"       • Room Boxiness: {m['box_db']:+.1f} dB @ {int(m['box_peak_hz'])} Hz → De-Box {debox_pct}% (HPF {highpass_hz} Hz)\n"
        f"       • Dynamics: Crest {m['crest_db']} dB → Compression {compression_pct}%\n"
        f"       • High-End Air: {m['air_rel_db']:+.1f} dB | Sibilance: {m['sibilance_db']:+.1f} dB → Air {brightness_pct}%, De-Ess {de_ess_db} dB\n"
        f"       • Room Reverb: {int(room_wetness * 100)}% natural tail → Studio Reverb {reverb_pct}%\n"
        f"       • Stereo Width: {'Mono-like → subtle widening ON' if add_stereo_width else 'Natural stereo'}\n"
        f"       • Selected Chain: {'Split-Stem (Demucs)' if recommended_engine == 'stem' else 'Fast Studio Chain'}"
    )
    return profile


def analyze_file(
    input_path: str,
    log: Callable[[str], None] = print,
) -> dict:
    """Extract audio to a temp WAV and run analyze_audio()."""
    with tempfile.TemporaryDirectory(prefix="scanalyze_") as tmp:
        raw_wav = os.path.join(tmp, "raw.wav")
        extract_audio(input_path, raw_wav, log)
        audio, sr = sf.read(raw_wav, dtype='float32', always_2d=True)
        if audio.shape[1] == 1:
            audio = np.hstack([audio, audio])
    return analyze_audio(audio, sr, log)


# ============================================================
# Main processing entry points
# ============================================================

def process_fast_mode(
    audio: np.ndarray,
    sr: int,
    debox_pct: float,
    compression_pct: float,
    brightness_pct: float,
    reverb_pct: float,
    log: Callable[[str], None] = print,
    auto_profile: Optional[dict] = None,
) -> np.ndarray:
    """Apply the fast single-track pedalboard chain and master to -14 LUFS."""
    log("[Chain] Building Fast Single-Track pedalboard…")
    board = build_fast_chain(
        debox_pct, compression_pct, brightness_pct, reverb_pct,
        auto_profile=auto_profile,
    )

    audio_f32 = audio.astype(np.float32)
    if audio_f32.ndim == 1:
        audio_f32 = np.stack([audio_f32, audio_f32], axis=1)

    log("[Chain] Applying Studio Chain…")
    processed = board(audio_f32.T, sr).T  # board wants (ch, samples)

    log("[Master] Normalizing to -14 LUFS…")
    mastered = normalize_lufs(processed, sr, -14.0)
    mastered = apply_final_limiter(mastered, sr, -1.0)
    return mastered


def process_stem_mode(
    audio: np.ndarray,
    sr: int,
    debox_pct: float,
    compression_pct: float,
    brightness_pct: float,
    reverb_pct: float,
    log: Callable[[str], None] = print,
) -> np.ndarray:
    """Separate stems, apply individual chains, sum & master to -14 LUFS."""
    stems = separate_stems(audio, sr, log)

    vocal_stem  = stems.get('vocals', np.zeros_like(audio))
    guitar_stem = stems.get('other',  np.zeros_like(audio))

    # --- vocal chain ---
    log("[Chain] Processing Vocal stem…")
    v_board = build_vocal_chain(compression_pct, brightness_pct, reverb_pct)
    v_f32   = vocal_stem.astype(np.float32)
    vocal_processed = v_board(v_f32.T, sr).T

    # --- guitar chain ---
    log("[Chain] Processing Guitar stem…")
    g_board = build_guitar_chain(debox_pct, reverb_pct)
    g_f32   = guitar_stem.astype(np.float32)
    guitar_processed = g_board(g_f32.T, sr).T

    # --- sum ---
    log("[Chain] Summing stems…")
    min_len = min(vocal_processed.shape[0], guitar_processed.shape[0])
    mixed = vocal_processed[:min_len] + guitar_processed[:min_len]

    log("[Master] Normalizing summed mix to -14 LUFS…")
    mastered = normalize_lufs(mixed, sr, -14.0)
    mastered = apply_final_limiter(mastered, sr, -1.0)
    return mastered


def run_pipeline(
    input_path: str,
    output_dir: str,
    mode: str,                   # "auto" | "fast" | "stem"
    debox_pct: float,
    compression_pct: float,
    brightness_pct: float,
    reverb_pct: float,
    export_video: bool,
    export_audio: bool,
    log: Callable[[str], None] = print,
    progress: Callable[[float], None] = lambda _: None,
    auto_profile: Optional[dict] = None,
) -> dict:
    """
    Full end-to-end pipeline.
    Returns {'wav': path_or_None, 'mp4': path_or_None}.
    """
    input_path = str(input_path)
    stem = Path(input_path).stem
    os.makedirs(output_dir, exist_ok=True)

    outputs: dict = {'wav': None, 'mp4': None}

    with tempfile.TemporaryDirectory(prefix="studiochain_") as tmp:
        # --- 1. Extract audio ---
        log("→ Extracting audio from source file…")
        progress(0.05)
        raw_wav = os.path.join(tmp, "raw.wav")
        extract_audio(input_path, raw_wav, log)

        audio, sr = sf.read(raw_wav, dtype='float32', always_2d=True)
        # ensure stereo
        if audio.shape[1] == 1:
            audio = np.hstack([audio, audio])
        progress(0.20)

        # --- 2. Resolve Auto Mode if selected ---
        effective_mode = mode
        if mode == "auto":
            if auto_profile is None:
                log("→ Auto Mode: analyzing audio…")
                auto_profile = analyze_audio(audio, sr, log)
                debox_pct       = auto_profile["debox_pct"]
                compression_pct = auto_profile["compression_pct"]
                brightness_pct  = auto_profile["brightness_pct"]
                reverb_pct      = auto_profile["reverb_pct"]
            effective_mode = auto_profile.get("recommended_engine", "fast")

        # --- 3. Process ---
        if effective_mode == "stem":
            log("→ Separating stems (Demucs htdemucs)…")
            progress(0.25)
            mastered = process_stem_mode(audio, sr, debox_pct, compression_pct,
                                         brightness_pct, reverb_pct, log)
        else:
            log("→ Applying Fast Single-Track Studio Chain…")
            progress(0.30)
            mastered = process_fast_mode(audio, sr, debox_pct, compression_pct,
                                         brightness_pct, reverb_pct, log,
                                         auto_profile=auto_profile)

        progress(0.80)

        # --- 3. Write mastered WAV ---
        mastered_wav = os.path.join(tmp, "mastered.wav")
        sf.write(mastered_wav, mastered, sr, subtype='PCM_24')
        log(f"[Write] Mastered WAV written ({mastered.shape[0]/sr:.1f}s).")
        progress(0.85)

        # --- 4. Export ---
        if export_audio:
            out_wav = os.path.join(output_dir, f"{stem}_mastered.wav")
            shutil.copy2(mastered_wav, out_wav)
            outputs['wav'] = out_wav
            log(f"[Export] WAV → {out_wav}")

        if export_video and Path(input_path).suffix.lower() in {'.mp4', '.mov', '.mkv', '.avi'}:
            out_mp4 = os.path.join(output_dir, f"{stem}_mastered.mp4")
            mux_audio_to_video(input_path, mastered_wav, out_mp4, log)
            outputs['mp4'] = out_mp4
            log(f"[Export] Video → {out_mp4}")

        progress(1.0)
        log("✓ Processing complete!")

    return outputs


def render_preview(
    input_path: str,
    mode: str,
    debox_pct: float,
    compression_pct: float,
    brightness_pct: float,
    reverb_pct: float,
    clip_seconds: float = 15.0,
    start_seconds: float = 0.0,
    log: Callable[[str], None] = print,
    auto_profile: Optional[dict] = None,
) -> tuple[np.ndarray, np.ndarray, int]:
    """
    Render a short preview clip.
    Returns (raw_clip, mastered_clip, sample_rate).
    """
    with tempfile.TemporaryDirectory(prefix="scpreview_") as tmp:
        raw_wav = os.path.join(tmp, "raw.wav")
        extract_audio(input_path, raw_wav, log)
        audio, sr = sf.read(raw_wav, dtype='float32', always_2d=True)

    # trim clip
    start_s = int(start_seconds * sr)
    end_s   = int((start_seconds + clip_seconds) * sr)
    raw_clip = audio[start_s:end_s]
    if raw_clip.shape[1] == 1:
        raw_clip = np.hstack([raw_clip, raw_clip])

    effective_mode = mode
    if mode == "auto":
        if auto_profile is None:
            auto_profile = analyze_audio(raw_clip, sr, log)
            debox_pct       = auto_profile["debox_pct"]
            compression_pct = auto_profile["compression_pct"]
            brightness_pct  = auto_profile["brightness_pct"]
            reverb_pct      = auto_profile["reverb_pct"]
        effective_mode = auto_profile.get("recommended_engine", "fast")

    if effective_mode == "stem":
        mastered_clip = process_stem_mode(raw_clip, sr, debox_pct, compression_pct,
                                          brightness_pct, reverb_pct, log)
    else:
        mastered_clip = process_fast_mode(raw_clip, sr, debox_pct, compression_pct,
                                          brightness_pct, reverb_pct, log,
                                          auto_profile=auto_profile)

    return raw_clip, mastered_clip, sr
