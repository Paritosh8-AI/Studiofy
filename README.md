# Studiofy

**One-tap studio mastering for phone-recorded acoustic guitar & vocal covers.**  
100% on-device processing — zero cloud uploads, `-14.0 LUFS` streaming-ready output, and lossless video muxing.

---

## Highlights

- **Real-Time Adaptive C++17 DSP Engine (`android/app/src/main/cpp/`)**
  - **Deep Acoustic Analyzer (`analyzeAudio`)**: 4,096-point Radix-2 FFT 7-band spectral profiling, exact room boxiness peak detection (`220–440 Hz`), ITU-R BS.1770-4 gated loudness & crest factor measurement, 50 ms room-tail proxy, and transient density classification (*Percussive* vs *Smooth*).
  - **10-Stage Studio Mastering Chain (`processAudio`)**: Adaptive `-18 LUFS` pre-gain staging → Highpass (`80–125 Hz`) → Low-Shelf Warmth (`150 Hz`) → Targeted De-Box Cut → Dual-Stage Optical + Glue Compression → Vocal Presence → Adaptive De-Esser → High-Shelf Air (`6.8 kHz`) → Stereo Chorus/Width → 4-Comb/2-Allpass Schroeder Reverb → `-14.0 LUFS` Normalization → `-1.0 dBFS` Brick-Wall Limiter.
  - **16 KB Page-Aligned**: Built with `-Wl,-z,max-page-size=16384` for Android 15+ / Google Play compliance.
- **Seamless Full-Song A/B Preview (`PreviewPlayer.kt`)**
  - Dual-buffer `AudioTrack` streaming (`~21 ms` latency) with an 8 ms micro-crossfade for instant **RAW ↔ STUDIOFY** switching at the exact millisecond playing.
- **Zero-Reencode Video Export (`MediaAudioProcessor.kt`)**
  - Encodes mastered audio to `256 kbps` AAC and muxes it directly to `MediaStore` (`Movies/Studiofy/`) with original video frames and orientation intact.
- **Flagship Jetpack Compose UI (`MainActivity.kt` & `Theme.kt`)**
  - OLED `#09090B` + Electric Mint Dark Mode & automatic **Material You** Day Mode, 9:16 synced video player with smooth fullscreen modal, 2×2 Hardware Presets (`Natural`, `Warm`, `Crisp`, `Studio`), and live-audible `Fine-Tune Mix` sliders.

---

## Project Structure

```text
├── android/                  # Android app (Kotlin + Jetpack Compose + C++17 NDK)
│   ├── app/src/main/cpp/     # Portable C++17 DSP engine & JNI bridge
│   └── app/src/main/java/    # Compose UI, ViewModel, MediaCodec/Muxer, AudioTrack
├── main.py                   # Windows Desktop GUI (CustomTkinter)
├── audio_engine.py           # Windows DSP pipeline (Pedalboard, Demucs, pyloudnorm, FFmpeg)
└── playstore_release/        # Store graphics & privacy policy template
```

---

## Building the Android App

1. Open `android/` in **Android Studio** (or use Gradle CLI with `ANDROID_HOME` & `JAVA_HOME` set to JDK 21).
2. Ensure **NDK (Side by side)** and **CMake** are installed in SDK Manager.
3. Run:
   ```powershell
   cd android
   .\gradlew.bat installDebug
   ```

---

Made with ❤️ for music by **Paritosh Mukherjee**.
