# StudioChain Acoustic — Android (Play Store Edition)

Native Android port (`Kotlin + Jetpack Compose + C++17 NDK`) of **StudioChain Acoustic** designed for 100% on-device, zero-server-cost mastering of phone-recorded acoustic guitar + vocal covers.

## What's Included
- **Portable C++17 DSP Engine** (`app/src/main/cpp/studiochain_dsp.cpp`):
  - **Auto Mode Analyzer** (`analyzeAudio`): Radix-2 FFT multi-band spectrum, boxiness peak finder (`240–420 Hz`), dynamic range / crest factor, 50 ms room-tail proxy, stereo width check.
  - **StudioChain DSP**: Highpass → De-Box Peak Cut → 2-Stage Compressor → Makeup Gain → Vocal Presence → Optional De-Esser → High-Shelf Air → Optional Stereo Chorus → Stereo Schroeder Reverb → ITU-R BS.1770-4 `-14.0 LUFS` Normalization → `-1.0 dB` Brick-Wall Limiter.
- **Zero-Reencode Video Muxing** (`MediaAudioProcessor.kt`):
  - Decodes audio from `.mp4` / `.mov` / `.m4a` / `.wav` / `.mp3` to 48 kHz stereo PCM via `MediaExtractor` + `MediaCodec`.
  - Encodes mastered audio to 256 kbps AAC and muxes it back onto the original video stream via `MediaMuxer` without re-encoding video.
  - Saves exports directly to `Movies/StudioChain Acoustic/` and `Music/StudioChain Acoustic/` via Scoped Storage (`MediaStore`).
- **15s A/B Preview** (`PreviewPlayer.kt`): Instant Raw vs. Mastered playback via `AudioTrack`.

## How to Build & Run
1. Install **Android Studio** (Ladybug or newer) and ensure **NDK (Side by side)** and **CMake** are checked in **SDK Manager → SDK Tools**.
2. Open the `E:\VocalPr\android` folder in Android Studio.
3. Let Gradle sync, then click **Run** on an Android device (Android 8.0+ / API 26+).
4. To build for **Google Play Store**, click **Build → Generate Signed Bundle / APK → Android App Bundle (.aab)**.

## Next Step (Phase 2 — Monetization)
Add the `com.google.android.gms:play-services-ads` dependency to `app/build.gradle.kts` and trigger a **Rewarded Ad** inside `MainViewModel.masterAndExport()` before exporting.
