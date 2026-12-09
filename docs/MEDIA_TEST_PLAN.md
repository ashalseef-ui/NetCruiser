# NetCruiser Media Playback & Codec Test Plan

## Decoder Architecture
- **Library**: `org.jellyfin.media3:media3-ffmpeg-decoder:1.6.1+2` (exact Media3 `1.6.1` match on Maven Central)
- **Renderer Factory**: `com.example.media.NetCruiserRenderersFactory`
  - **Audio**: `EXTENSION_RENDERER_MODE_PREFER` with `FfmpegAudioRenderer` + fallback `MediaCodecAudioRenderer`, supporting **AC-3, E-AC-3, DTS, TrueHD, FLAC, ALAC, Opus, Vorbis, AAC, MP3**.
  - **Video**: Platform `MediaCodecVideoRenderer` (`EXTENSION_RENDERER_MODE_OFF`) with `enableDecoderFallback = true`, keeping hardware decoding active for **HEVC (H.265), AV1, VP9, and H.264**.
- **MediaSession Security**: `NetCruiserMediaService` validates controller package/UID and trusted system/auto controllers on `onConnect()`.

## Device QA Matrix (Physical ARM64 Device)

| Case | Input / Format | Expected Outcome |
| --- | --- | --- |
| **1. AC-3 / E-AC-3 Audio** | `.mkv` or `.mp4` with `ac-3` / `ec-3` track | Audio plays cleanly via `FfmpegAudioRenderer`; audio track appears in Studio Sheet with channel count & bitrate. |
| **2. DTS / TrueHD / FLAC** | `.mkv` / `.mka` with `dts` or `flac` track | Plays smoothly without `MediaCodec` unsupported-format exception. |
| **3. HEVC & AV1 Video** | `H.265` (8-bit/10-bit) & `AV1` streams (`HLS`, `DASH`, `.mkv`, `.mp4`) | Smooth hardware-accelerated playback via `MediaCodecVideoRenderer`; zero frame drops on 1080p60/4K devices with HW decoder. |
| **4. Multi-Track Switching** | Container with multiple audio & embedded subtitle tracks | Switching audio or subtitle track in **Playback Studio Controls** updates active track immediately without losing position. |
| **5. External Subtitles (.srt/.vtt/.ass)** | Pick external `.srt`, `.vtt`, and `.ass`/`.ssa` via **Load External Subtitle** | Subtitles render overlaid cleanly; **Off** chip disables text track; position resumes cleanly. |
| **6. Subtitle Styling** | Adjust **Subtitle Size** (`12–32 sp`) & **Bottom Margin** (`2–28%`) + **Reset Style** | `PlayerView.subtitleView` reflects new text size & bottom vertical padding immediately in both portrait and landscape. |
| **7. Audio-Only & Background** | Open `.mp3`/`.flac`/`.eac3` or minimize video player (`Minimize` / Home) | Audio continues cleanly via foreground `NetCruiserMediaService` with lockscreen/shade media notification controls. |
| **8. Picture-in-Picture (PiP)** | Tap PiP button or press Home during active video playback | Window shrinks smoothly into 16:9 PiP with overlay controls hidden; restoring returns to fullscreen overlay. |
| **9. External App Handoff** | Open `.mkv` / `.ac3` / `.mp4` via Android `ACTION_VIEW` into NetCruiser | Classified via `ExternalMediaSupport`, played immediately in NetCruiser's player without breaking single-top activity state. |
