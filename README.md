# NetCruiser

NetCruiser is a privacy-focused Android web browser built with Kotlin and Jetpack Compose (`minSdk 24`).

## Implemented Features
- **Multi-Tab WebView Pool & Private Tab Protection**: Fast tab switching, isolated private/incognito sessions (`LOAD_NO_CACHE`, separate WebView profile cookies when supported, and dynamic `FLAG_SECURE` screenshot/recents blocking), Forward navigation controls, plus edge & omnibox-handle swipe gestures.
- **Startup Speed, Macrobenchmark & Baseline Profile**: Deferred post-first-frame warm-up (`ReportDrawn()`), precompiled on-disk uBlock binary index loaded off the main thread, 150 MB HTTP disk cache (`LOAD_DEFAULT`), single-candidate omnibox pre-warming, `@Immutable` state models, `profileinstaller`, and a `:benchmark` Macrobenchmark + Baseline Profile module (see [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md)).
- **Media Studio (Sniffer, Cinema Player with FFmpeg Audio & Multi-Stream WorkManager Downloader)**: Detects direct MP4/WebM/HLS/DASH streams in WebView pages, includes a unified multi-select **Open Device Media** picker, supports Media3 playback with Picture-in-Picture, hardware HEVC/AV1 video decode + `org.jellyfin.media3:media3-ffmpeg-decoder` audio decode (AC-3, E-AC-3, DTS, TrueHD, FLAC, ALAC), external `.srt`/`.ass`/`.vtt` subtitles with live font size & bottom-margin controls, and accelerates large direct downloads across up to 8 parallel HTTP `Range` segments via `WorkManager` (see [`docs/MEDIA_TEST_PLAN.md`](docs/MEDIA_TEST_PLAN.md)).
- **NetCruiser AdBlocker (Page + Service Worker Coverage)**: Single unified engine (`Off` / `Standard` / `Strict`, defaulting to `Strict`) wired across both `WebViewClient` and `ServiceWorkerControllerCompat`, with daily Wi-Fi WorkManager filter-list updates over HTTPS (ETag/`If-None-Match`, SHA-256 verification, atomic swap & rollback), `$removeparam` stripping, MIME-aware CORS surrogates, cosmetic hiding, and `##+js(...)` scriptlets.
- **Built-in WireGuard & Custom Proxy (Advanced)**:
  - WireGuard VPN via Cloudflare WARP or imported `.conf` profiles, with IPv6 `::/0` routing and browser-level Kill Switch (blocking WebView, WebRTC, WebSocket, and OkHttp clients).
  - User-supplied Custom HTTP/SOCKS5 proxy entry; optional **Public Scraped Proxies** are stripped from release builds behind `BuildConfig.ENABLE_PUBLIC_PROXIES = false` (debug-only opt-in).
- **Security, Opt-In Data Saver & Trace Hygiene**: **HTTPS-Only Mode** defaults **ON**, **Super Data Saver** is opt-in (**OFF** by default), downloads enforce single-use nonce validation for blob bridges and user confirmation for non-gesture downloads, `WebMessageListener` origins are scoped to the top-frame origin, `MediaSession` validates caller package/UID, and `NetCruiser` clears traces on **Exit & Erase**.

## Architecture & Documentation
- Product & Technical Spec: [PRD_TRD.md](PRD_TRD.md)
- Startup & Indexing Benchmarks: [docs/PERFORMANCE.md](docs/PERFORMANCE.md)
- Media Format Test Plan: [docs/MEDIA_TEST_PLAN.md](docs/MEDIA_TEST_PLAN.md)
- Play Store & Policy Checklist: [docs/PLAY_STORE_CHECKLIST.md](docs/PLAY_STORE_CHECKLIST.md)

## Build Steps
1. **Application ID**: Configured as `com.netcruiser.browser` (`namespace = "com.example"`).
2. **Release Signing**: Set environment variables `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` before running release packaging (`my-upload-key.jks` is not checked into source control).
3. Build from command line or Android Studio:
   ```bash
   ./gradlew assembleDebug
   ```
4. Run unit tests & lint:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintDebug
   ```

## License
[MIT License](LICENSE)
