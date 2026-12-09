# NetCruiser

NetCruiser is a privacy-focused Android web browser built with Kotlin and Jetpack Compose (`minSdk 24`).

## Implemented Features
- **Multi-Tab WebView Pool & Private Tab Protection**: Fast tab switching, isolated private/incognito sessions (`LOAD_NO_CACHE`, separate WebView profile cookies when supported, and dynamic `FLAG_SECURE` screenshot/recents blocking), Forward navigation controls, plus edge & omnibox-handle swipe gestures.
- **Media Studio (Sniffer, Cinema Player & Multi-Stream WorkManager Downloader)**: Detects direct MP4/WebM/HLS/DASH streams in WebView pages, includes a unified multi-select **Open Device Media** picker, supports Media3 playback with Picture-in-Picture, first-run & `?`-accessible gesture hints (brightness, volume, seek, 2x hold, lock), and accelerates large direct downloads across up to 8 parallel HTTP `Range` segments via a persistent `WorkManager` queue (with per-chunk `.segmeta` resume), `data:` URL decoding, and local adaptive stream `.mp4` remuxing.
- **Built-in WireGuard & Web Proxy**:
  - WireGuard VPN via Cloudflare WARP (experimental registration endpoint) or imported `.conf` profiles, with IPv6 `::/0` routing and browser-level drop detection Kill Switch.
  - Custom HTTP/SOCKS5 proxy entry as the primary proxy path, plus optional **Public Scraped Proxies** (OFF by default behind explicit opt-in and plain-HTTP safety warnings).
- **NetCruiser AdBlocker (Unified Levels, Enabled on Startup)**: Single unified engine (`Off` / `Standard` / `Strict`, defaulting to `Strict`) combining EasyList/EasyPrivacy/uBO/Ghostery-style network & exception rules, `$removeparam` tracking query stripping, MIME-aware CORS surrogates, cosmetic element hiding, `##+js(...)` scriptlets, per-site pause toggles, and a collapsed **Advanced** custom My Filters editor.
- **Data Saver & Media Compatibility**: Skips remote images (returning a `200 OK` 1x1 transparent GIF placeholder) and webfonts, paired in Settings with per-site Media Compatibility Mode and global/per-site Desktop Mode overrides.
- **Security, Autofill & Trace Hygiene**: AES-256-GCM credential encryption at rest via `AndroidKeyStore`, optional HTTPS-Only upgrade mode with fallback warnings, contextual **Fill login** chip & Menu action when login forms are detected, per-site Camera/Microphone/Location permission prompts, hardened `WebMessageListener` JS bridge, and one-tap **Exit & Erase** trace cleanup.
- **Graphite Ember & Alabaster Paper UI**: Dual dark/light Material 3 themes with a compact Start Page featuring cached favicons (`FaviconCache`), Pin Current Tab / From Bookmarks actions, a bottom Omnibox Dock on phones, a top omnibox + adaptive `NavigationRail` on tablets, and a split quick-actions Menu + dedicated Settings sheet.

## Architecture & Documentation
See [PRD_TRD.md](PRD_TRD.md) for the complete Product & Technical Requirements Specification.

## Build Steps
1. **Debug Keystore Requirement**: `app/build.gradle.kts` signs debug builds using `app/debug.keystore`. If `app/debug.keystore` is not present locally (e.g., on a fresh clone), decode the checked-in base64 keystore before building, or generate a local debug keystore:
   ```bash
   base64 -d app/debug.keystore.base64 > app/debug.keystore
   ```
   *(AI Studio build environments also provision `debug.keystore` automatically; do not commit raw secrets or `local.properties`.)*
2. **Application ID**: Before publishing your own build, update `applicationId` in `app/build.gradle.kts` to your own unique package name.
3. Build from command line or Android Studio:
   ```bash
   ./gradlew assembleDebug
   ```
4. Run unit tests & lint:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintDebug
   ```

## Privacy Notes
- Browsing history is not persisted across sessions; private tabs use `LOAD_NO_CACHE`, protect recents thumbnails via `FLAG_SECURE`, and isolate session permissions.
- Imported WireGuard configs and WARP keys are encrypted with AES-256-GCM backed by AndroidKeyStore; if the keystore cannot encrypt or decrypt, plaintext is not saved silently.
- True system-wide Always-on VPN lockdown must be enabled in Android system VPN settings.

## License
[MIT License](LICENSE)
