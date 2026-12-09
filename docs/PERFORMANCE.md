# NetCruiser Performance & Benchmarking Architecture

## Phase 3 Speed Optimizations Implemented

1. **Deferred Post-First-Frame Cold Startup**
   - `NetCruiserApp.onCreate()` triggers Chromium async startup (`speedEngine.warmUpChromiumAsync()`) only.
   - `BrowserViewModel.onFirstFrameRendered()` (fired via `ReportDrawn()` + `withFrameNanos` inside `NetCruiserScreen`) defers all non-essential initialization until after Frame 1 renders:
     - `UBlockEngine.warmUpAsync(app)` (background precompiled binary index load on `Dispatchers.IO`)
     - `FilterListUpdateWorker.schedulePeriodic(app)`
     - `FaviconCache.warmUpIndexAsync(app, viewModelScope)` (avoids synchronous main-thread `File.exists()` / `length()` `stat()` calls before Frame 1)
     - `MediaPlaybackManager.connect()` (lazy `MediaController` connection; on-demand connection remains intact if playback starts earlier)
     - Room session cleanup, WireGuard/relay startup initialization, `TrafficStats` polling, and system autofill detection
     - Single standby standard WebView pre-warming on `Looper.myQueue().addIdleHandler` (`WebViewTabPool.prewarmSingleStandbyWebView()`, strictly capped at 1 pre-created `WebView` and reused on first navigation)

2. **Off-Main-Thread Precompiled Ad-Block Index (`UBlockCompiledIndexStore`)**
   - Serializes compiled network filters, `@@` exception rules, `$removeparam` rules, scriptlets, and cosmetic selectors to a binary cache (`filesDir/ublock_index/compiled_index_v1.bin`) keyed on a SHA-256 fingerprint of active rules and app version.
   - Prevents parsing text filter lists on cold start.

3. **Omnibox Prefetch & HTTP Caching**
   - `BrowserViewModel.onOmniboxQueryChanged()` debounces input (`150 ms`) and pre-resolves DNS + TLS/HTTP2 socket (`NetCruiserSpeedEngine.prewarmOrigin`) for the **single highest-confidence next destination** only (direct URL/host -> matching Speed Dial/bookmark -> active search engine origin), respecting Kill Switch, proxy, and device Data Saver policies.
   - OkHttp HTTP cache cap raised to **150 MB** (`NetCruiserSpeedEngine.HTTP_CACHE_SIZE_BYTES = 150L * 1024L * 1024L`) alongside `WebSettings.LOAD_DEFAULT` caching for standard tabs.

4. **Compose Recomposition Hygiene & Baseline Profile**
   - Annotated UI models (`BrowserTabState`, `BrowserSettings`, `DetectedMediaItem`, `PublicRelayNode`, `VpnTunnelState`, `MediaPlayerUiState`, Room entities) with `@Immutable`.
   - Added explicit `key(...)` blocks on Speed Dial tiles/rows and player track/queue lists, memoized adjacent tab titles and tab category counts, and exposed `testTagsAsResourceId = true` at the Compose root.
   - Bundled starter ART profile at `app/src/main/baseline-prof.txt` with `androidx.profileinstaller:1.4.1` and `<profileable android:shell="true" />`.

---

## Verified Local JVM / Robolectric Benchmark Numbers

Measured via `Phase3SpeedTest` (5-iteration median after JIT warm-up via `./gradlew :app:testDebugUnitTest --tests com.example.Phase3SpeedTest`):

| Metric | Before (Text Parse/Compile) | After (Precompiled Binary Index) |
| --- | --- | --- |
| `UBlockEngine` cold load (`488` rules) | `14.651 ms` (median) | `7.066 ms` (median, **2.07x faster**, off main thread) |

---

## Running Macrobenchmarks & Regenerating the Baseline Profile on a Device

This build environment has no attached Android emulator or ADB. To collect hardware `StartupTimingMetric` / `FrameTimingMetric` numbers and regenerate `app/src/main/baseline-prof.txt` on a connected physical device (`arm64-v8a`, Android 10+):

1. Build & run the Macrobenchmark + Baseline Profile suite (`:benchmark` uses the `benchmark` non-debuggable build type):
   ```bash
   ./gradlew :benchmark:connectedBenchmarkAndroidTest
   ```
2. Individual benchmark suites in `benchmark/src/main/java/com/netcruiser/benchmark/StartupAndJourneyBenchmark.kt`:
   - `coldStartupWithoutCompilation` (`CompilationMode.None()`)
   - `coldStartupWithBaselineProfile` (`CompilationMode.Partial()`)
   - `startPageToFirstPageLoaded`
   - `tabSwitch`
   - `openMediaPlayer`
3. Copy the pulled baseline profile artifact (`*-baseline-prof.txt`) from `benchmark/build/outputs/connected_android_test_additional_output/` into `app/src/main/baseline-prof.txt` and commit.
