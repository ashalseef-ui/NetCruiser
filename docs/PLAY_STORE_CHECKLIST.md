# NetCruiser Google Play Store Submission & Policy Checklist

This checklist verifies that `com.netcruiser.browser` meets Google Play Developer Program policies and target SDK requirements.

## 1. Identity & Signing
- **Application ID**: `com.netcruiser.browser` (`app/build.gradle.kts`)
- **App Name**: `NetCruiser` (`res/values/strings.xml`, 10 characters, no emojis or promotional words)
- **SDK Targets**: `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`
- **Release Minification**: `isMinifyEnabled = true` with targeted ProGuard rules in `app/proguard-rules.pro` (keeps entry points, `@JavascriptInterface`, Room, WorkManager, WireGuard GoBackend JNI, MediaSessionService, and Media3 FFmpeg decoder JNI without blanket keeps).
- **Release Signing**: Reads `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` from environment variables at build time (zero credentials committed to VCS).
- **Release Feature Gating**: `BuildConfig.ENABLE_PUBLIC_PROXIES = false` in `release` and `benchmark` build types, removing public scraped proxy lists, UI, and background scanning from store builds. Only Cloudflare WARP / user-imported WireGuard `.conf` and user-configured Custom Proxy remain in the **Advanced** section.

## 2. Permissions & Media Access Audit (`AndroidManifest.xml`)
| Permission | Justification | Declaration Type |
|---|---|---|
| `INTERNET` | Browser navigation, media playback, filter updates | Normal (install-time) |
| `ACCESS_NETWORK_STATE` | Offline/Wi-Fi constraint detection for downloads & filter sync | Normal (install-time) |
| `FOREGROUND_SERVICE` | Foreground media playback and large download WorkManager jobs | Normal (install-time) |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Declared for `NetCruiserMediaService` (`MediaSessionService`) | Play Console FGS declaration required |
| `FOREGROUND_SERVICE_DATA_SYNC` | Declared for `androidx.work.impl.foreground.SystemForegroundService` (`MediaDownloadWorker`) | Play Console FGS declaration required |
| `POST_NOTIFICATIONS` | Download progress & media notification controls (Android 13+) | Runtime prompt (`RequestPermission`) |
| `CAMERA` | Website WebRTC / camera prompts gated per host via `SitePermissionPromptDialog` | Runtime prompt (`CAMERA` feature optional) |
| `RECORD_AUDIO` | Website WebRTC / microphone prompts gated per host via `SitePermissionPromptDialog` | Runtime prompt (`MICROPHONE` feature optional) |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | Website geolocation prompts gated per host | Runtime prompt |

- **Storage Permissions**: **None declared** (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `MANAGE_EXTERNAL_STORAGE` are absent). Device media playback uses `ActivityResultContracts.PickVisualMedia` / SAF URIs, and downloads write to app-private files or user-selected `CreateDocument` / `MediaStore`.

## 3. Component Export & Transport Security
- **`MainActivity`**: `exported="true"` (Launcher, HTTP/HTTPS browser intent filter, `video/*`/`audio/*`/HLS/DASH `VIEW` & `SEND`).
- **`NetCruiserMediaService`**: `exported="true"` for Android SystemUI / Bluetooth / Assistant `MediaSessionService` binding; `onConnect` validates caller package/UID against own package (`android.os.Process.myUid()`) and `MediaSessionManager.isTrustedForMediaControl`.
- **`FileProvider`**: `exported="false"`, scoped via `res/xml/file_paths.xml`, authority `${applicationId}.fileprovider`.
- **Network Security (`res/xml/network_security_config.xml`)**: Uses only system trust anchors (`<certificates src="system" />`, no user-supplied MitM CAs) and enforces `cleartextTrafficPermitted="false"` on internal service domains. Browser **HTTPS-Only Mode** defaults to **ON**.
- **Backup (`allowBackup="false"`)**: Cloud backup and device transfer exclude `datastore`, `database`, `sharedpref`, and `app_webview` (`backup_rules.xml`, `data_extraction_rules.xml`).

## 4. Play Console Pre-Submission Actions
- [ ] Generate release `.aab` (`./gradlew bundleRelease`) with upload keystore env vars (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) set.
- [ ] Complete **Foreground Service** video declarations for `mediaPlayback` (cinema/background audio player) and `dataSync` (explicitly initiated multi-stream file downloads).
- [ ] Complete **App Access / Default Browser** metadata describing NetCruiser's privacy-first browsing, WireGuard/WARP advanced option, and on-device ad/tracker blocking.
- [ ] Complete **Data Safety Form**: browsing history is not stored, WireGuard configs/credentials stay local encrypted with AndroidKeyStore (`allowBackup="false"`), no analytics/ad SDKs bundled.
- [ ] Verify APK/AAB ABI splits & 64-bit native libraries (`libwg-go.so`, `libffmpegJNI.so` present for `arm64-v8a`).
