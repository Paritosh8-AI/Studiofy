<div align="center">

<img src="playstore_release/playstore_feature_1024x500.png" alt="Studiofy Banner" width="100%" />

# Studiofy

**Turn raw phone-recorded acoustic guitar & vocal covers into studio-mastered videos in one tap.**  
*100% on-device · Zero cloud uploads · `-14.0 LUFS` streaming-ready · Lossless video pass-through*

<p>
  <a href="https://play.google.com/store/apps/details?id=com.paritosh.studiofy">
    <img src="https://img.shields.io/badge/Google%20Play-Live%20in%20Production%20%E2%80%A2%20Free-2EF2A8?style=for-the-badge&logo=google-play&logoColor=black" alt="Get it on Google Play" />
  </a>
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/C%2B%2B17-Android%20NDK-00599C?style=for-the-badge&logo=cplusplus&logoColor=white" alt="C++17 NDK" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Full--Canvas%20UI-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/100%25%20Offline-Zero%20Cloud-10B981?style=for-the-badge" alt="100% Offline" />
  <img src="https://img.shields.io/badge/Release%20AAB-4.0%20MB-18181B?style=for-the-badge" alt="4.0 MB AAB" />
</p>

**[Download Free on Google Play](https://play.google.com/store/apps/details?id=com.paritosh.studiofy)** · [Privacy Policy](https://paritosh8-ai.github.io/Studiofy/privacy.html) · [Android Source](android/) · [Windows Desktop App](main.py)

</div>

---

## Why I Built Studiofy (A Musician's Passion Project)

I'm a musician too, and I kept running into the same frustration every time I recorded an acoustic guitar & vocal cover on my phone: **the raw mic always sounded boxy, quiet, and uneven**, and no existing app solved it this **easily, fast, and free** without locking features behind subscriptions or uploading unreleased recordings to someone else's server.

So I built **Studiofy** to be the tool I wished existed—powered by a custom **C++17 audio mastering engine** running **100% offline on your phone** with **zero cloud uploads and 100% user privacy intact**. Pick your video, tap **Studiofy**, flip **RAW ↔ STUDIOFY** in real time, and export/share in seconds.

**Studiofy is live in Production on the Google Play Store and completely free to download for everyone:** [Get Studiofy on Google Play](https://play.google.com/store/apps/details?id=com.paritosh.studiofy).

---

## Key Features

| Feature | How It Works |
|---|---|
| **Real-Time Adaptive Analyzer** | Runs a **4,096-pt Radix-2 FFT** across 7 frequency bands + 50 ms transient classifier (*Percussive* vs *Smooth*) to pinpoint each room's exact boxiness frequency (`220–440 Hz`) and tailor the chain per video. |
| **Seamless Instant A/B** | Dual-buffer `AudioTrack` (`~21 ms` latency) with an **8 ms micro-crossfade** switches between `RAW` and `STUDIOFY` at the exact millisecond currently playing—zero gap, zero restart. |
| **4 Hardware-Style Presets** | `Natural`, `Warm`, `Crisp`, and `Studio` vibes layered on top of your track's acoustic profile. |
| **Live-Audible Fine-Tune Mix** | Adjust **Room De-Box**, **Vocal Compression**, **Air & Brightness**, and **Studio Reverb** and hear the updated mix live in ~40 ms without stopping playback. |
| **Reels-Ready Video Export** | Hardware-encodes `256 kbps` AAC, composites the subtle top-right *"Mix & Mastered using studiofy"* watermark via Media3 `Transformer`, and saves directly to `MediaStore` (`Movies/Studiofy/`). |
| **Full-Canvas Reels Studio UI** | Edge-to-edge video canvas with one-thumb frosted glass rail (`Studiofy`, `Mix`, `Save`, `Share`), orientation-adaptive landscape controls, and `#09090B` + `#2EF2A8` Electric Mint branding. |

---

## Under the Hood: Signal Pipeline

```mermaid
flowchart LR
    A["MP4 / MOV / WAV / M4A"] --> B["MediaExtractor + MediaCodec\n(48 kHz Stereo Float32)"]
    B --> C["C++17 Analyzer (JNI)\n4096-pt FFT + BS.1770-4 LUFS\n+ 50 ms Transient Classifier"]
    C --> D["10-Stage C++17 DSP Chain\n-14.0 LUFS Master + -1 dB Limiter"]
    D --> E["PreviewPlayer (AudioTrack)\n21 ms Dual-Buffer A/B + Synced Video"]
    D --> F["MediaMuxer (Direct FD)\n256 kbps AAC + Lossless Video Copy"]
```

### The 10-Stage C++17 Mastering Chain (`studiochain_dsp.cpp`)

1. **Adaptive Pre-Gain Staging** — Normalizes input to `-18.0 LUFS` so compressors always hit their sweet spot.
2. **Highpass Biquad (`80–125 Hz`)** — Strips handling thumps and sub-rumble.
3. **Low-Shelf Warmth (`150 Hz`)** — Balances thin phone mics or boomy guitar bodies (`-2.5` to `+3.5 dB`).
4. **Targeted De-Box Cut (`220–440 Hz`, `Q = 1.8`)** — Carves out the exact measured room resonance peak.
5. **Optical Leveling Compressor** — Adaptive attack (`10–28 ms`) & release (`85–175 ms`) based on detected strumming vs. fingerpicking.
6. **Transient Glue Compressor** — Adds punch and cohesion (`-16 dB`, `3.2:1`).
7. **Vocal Presence (`2.2–3.6 kHz`) & Adaptive De-Esser (`6.2 kHz`)** — Brings lyrics forward without harsh pick zing.
8. **High-Shelf Air (`6.8 kHz`)** — Restores vocal breath and string sparkle.
9. **Stereo Width + 4-Comb / 2-Allpass Schroeder Reverb** — Opens up mono phone mics into a tight studio booth.
10. **ITU-R BS.1770-4 `-14.0 LUFS` Normalization + `-1.0 dBFS` Brick-Wall Limiter** — Streaming-ready loudness with zero clipping.

---

## Project Structure

```text
├── android/
│   ├── app/src/main/cpp/
│   │   ├── studiochain_dsp.h         # DSP & analyzer interfaces
│   │   ├── studiochain_dsp.cpp       # 4096-pt FFT, biquads, compressors, reverb, BS.1770-4 LUFS
│   │   ├── jni_bridge.cpp            # Zero-overhead JNI bindings
│   │   └── CMakeLists.txt            # -O3 -ffast-math + 16 KB page alignment
│   └── app/src/main/java/com/studiochain/acoustic/
│       ├── MainActivity.kt           # Jetpack Compose UI, 9:16 synced player, startup intro
│       ├── MainViewModel.kt          # Coroutine pipeline & debounced live slider auditioning
│       ├── MediaAudioProcessor.kt    # MediaExtractor/MediaCodec + direct MediaStore MediaMuxer
│       ├── PreviewPlayer.kt          # Dual-buffer AudioTrack with 8 ms micro-crossfade A/B
│       ├── DspBridge.kt              # Kotlin ↔ C++ JNI wrapper
│       └── ui/theme/Theme.kt         # OLED Dark Mode + Material You Day Mode
├── main.py                           # Windows Desktop GUI (CustomTkinter)
├── audio_engine.py                   # Windows DSP pipeline (Pedalboard, Demucs, pyloudnorm, FFmpeg)
└── playstore_release/                # 512×512 icon, 1024×500 feature graphic, privacy policy
```

---

## Build & Run

### Android
1. Open `android/` in **Android Studio** (with **NDK** and **CMake** installed in SDK Manager).
2. Connect your phone via USB or Wireless Debugging and run:
   ```powershell
   cd android
   .\gradlew.bat installDebug
   ```

### Windows Desktop
Double-click [`run.bat`](run.bat) to auto-create `.venv`, install dependencies, and launch **Studiofy** (or run [`build_exe.bat`](build_exe.bat) to package `Studiofy.exe`).

---

<div align="center">
  <sub>Made with ❤️ for music by <strong>Paritosh Mukherjee</strong></sub>
</div>
