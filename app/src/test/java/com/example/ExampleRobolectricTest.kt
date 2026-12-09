package com.example

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.browser.DeviceTraceCleaner
import com.example.browser.FaviconCache
import com.example.browser.MediaSniffer
import com.example.browser.NetCruiserDataSaver
import com.example.browser.NetCruiserSpeedEngine
import com.example.browser.PlaylistResolver
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.AdBlockLevel
import com.example.browser.ublock.AdBlockSolution
import com.example.browser.ublock.UBlockEngine
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import com.example.data.NetCruiserPreferences
import com.example.data.SearchEngine
import com.example.data.SecureConfigCipher
import com.example.media.MediaDownloader
import com.example.vpn.PublicRelayManager
import java.io.File
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

  @Test
  fun `app name matches NetCruiser`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("NetCruiser", appName)
  }

  @Test
  fun `multi-solution adblocker defaults to Strict level supports Off Standard Strict and migrates legacy preferences`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    UBlockEngine.initialize(context)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = "")

    val settings = com.example.data.BrowserSettings()
    assertTrue(settings.ublockEnabled)
    assertEquals(AdBlockLevel.STRICT, settings.adBlockLevel)

    // Verify legacy preference migration preserves equivalent protection
    assertEquals(
      AdBlockLevel.STRICT,
      NetCruiserPreferences.migrateLegacyAdBlockLevel(
        ublockEnabled = true,
        uboEnabled = true,
        ghosteryEnabled = true,
        adblockEnabled = true,
      ),
    )
    assertEquals(
      AdBlockLevel.STANDARD,
      NetCruiserPreferences.migrateLegacyAdBlockLevel(
        ublockEnabled = true,
        uboEnabled = true,
        ghosteryEnabled = false,
        adblockEnabled = true,
      ),
    )
    assertEquals(
      AdBlockLevel.OFF,
      NetCruiserPreferences.migrateLegacyAdBlockLevel(
        ublockEnabled = false,
        uboEnabled = true,
        ghosteryEnabled = true,
        adblockEnabled = true,
      ),
    )

    val stats = UBlockEngine.getStats()
    assertEquals(AdBlockSolution.entries.toSet(), stats.activeSolutions)
    assertTrue(stats.ublockOriginRules > 40)
    assertTrue(stats.ghosteryRules > 60)
    assertTrue(stats.adblockRules > 80)
    assertTrue(stats.totalRules > 200)
    assertTrue(stats.networkRules > 140)
    assertTrue(stats.cosmeticRules > 35)
    assertTrue(stats.scriptletRules > 5)

    // 1. uBlock Origin filters: ads, video ad breaks, surrogates, $important, and ##+js scriptlets
    val uboDecision =
      UBlockEngine.shouldBlockRequest(
        Uri.parse("https://www.youtube.com/youtubei/v1/player/ad_break?key=1"),
        pageUrl = "https://www.youtube.com",
      )
    assertTrue(uboDecision.blocked)
    assertEquals(AdBlockSolution.UBLOCK_ORIGIN, uboDecision.solution)
    assertTrue(
      UBlockEngine.shouldBlock(
        Uri.parse("https://rr3---sn-abc.googlevideo.com/videoplayback?expire=123&adformat=15_2_1"),
        "https://www.youtube.com",
      )
    )

    // 2. Ghostery TrackerDB & Never-Consent CMP filters
    val ghosteryTracker =
      UBlockEngine.shouldBlockRequest(
        Uri.parse("https://fpjs.io/v3/script.js"),
        pageUrl = "https://news.example.com",
      )
    assertTrue(ghosteryTracker.blocked)
    assertEquals(AdBlockSolution.GHOSTERY, ghosteryTracker.solution)
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://static.hotjar.com/c/hotjar-123.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://consent.cookiebot.com/uc.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://analytics.tiktok.com/i18n/pixel/events.js"), "https://news.example.com"))

    // 3. Adblock EasyList display & native recommendation networks
    val adblockNative =
      UBlockEngine.shouldBlockRequest(
        Uri.parse("https://cdn.taboola.com/libtrc/loader.js"),
        pageUrl = "https://news.example.com",
      )
    assertTrue(adblockNative.blocked)
    assertEquals(AdBlockSolution.ADBLOCK, adblockNative.solution)
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://widgets.outbrain.com/outbrain.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://scripts.mediavine.com/tags/wrapper.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://go.ezoic.net/ezoic/ezoic.js"), "https://news.example.com"))

    // Standard level disables aggressive Ghostery tracker heuristics while preserving uBO + Adblock
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STANDARD, rawCustomRules = "")
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://fpjs.io/v3/script.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://cdn.taboola.com/libtrc/loader.js"), "https://news.example.com"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://www.youtube.com/youtubei/v1/player/ad_break?key=1"), "https://www.youtube.com"))
    val standardDocScript = UBlockEngine.documentStartScript(enabled = true, pageUrl = "https://news.example.com")
    assertNotNull(standardDocScript)
    assertFalse(standardDocScript!!.contains("globalPrivacyControl"))

    // Off level disables blocking & scripts
    UBlockEngine.updateProtectionLevel(AdBlockLevel.OFF, rawCustomRules = "")
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://cdn.taboola.com/libtrc/loader.js"), "https://news.example.com"))

    // Restore Strict level
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = "")

    // Disabled state turns off blocking & scripts
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"), enabled = false))
    assertNull(UBlockEngine.documentStartScript(enabled = false))
    assertNull(UBlockEngine.cosmeticFilterScript(enabled = false))

    // Safe allowlisted content & legitimate paths (no false positives on normal sites or YouTube playback)
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://en.wikipedia.org/wiki/Android"), "https://en.wikipedia.org"))
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://github.com/example/download/header_badge"), "https://github.com"))
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), "https://www.youtube.com"))
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://rr3---sn-abc.googlevideo.com/videoplayback?expire=123&itag=22"), "https://www.youtube.com"))

    // Popunder & redirect navigation blocking
    assertTrue(UBlockEngine.isNavigationAdBlocked(Uri.parse("https://serve.popads.net/c?id=1"), isMainFrame = true))
    assertFalse(UBlockEngine.isNavigationAdBlocked(Uri.parse("https://en.wikipedia.org/wiki/Kotlin"), isMainFrame = true))

    // Custom user rules: block + exception override + $important precedence
    UBlockEngine.updateCustomRules(
      listOf(
        "||custom-tracker.example.net^",
        "@@||allowed-partner.example.org^${'$'}document",
        "||forced-block.example.org^${'$'}important",
        "@@||forced-block.example.org^",
      ).joinToString("\n")
    )
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://custom-tracker.example.net/beacon.js"), "https://news.example.com"))
    assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://doubleclick.net/pixel"), "https://allowed-partner.example.org/home"))
    assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://forced-block.example.org/ad.js"), "https://news.example.com"))
    UBlockEngine.updateCustomRules("")

    // $removeparam tracking query stripping (uBO + Ghostery params)
    assertEquals(
      "https://article.example.com/post?id=42",
      UBlockEngine.stripTrackingParams("https://article.example.com/post?id=42&fbclid=xyz&utm_source=social&gbraid=abc&ttclid=99"),
    )

    // MIME-aware CORS surrogates
    val jsResp = UBlockEngine.blockedResponseForRequest(Uri.parse("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
    assertEquals("application/javascript", jsResp.mimeType)
    assertEquals("*", jsResp.responseHeaders["Access-Control-Allow-Origin"])
    val jsBody = jsResp.data.readBytes().decodeToString()
    assertTrue(jsBody.contains("adsbygoogle"))
    assertTrue(jsBody.contains("googletag"))

    val gifResp = UBlockEngine.blockedResponseForRequest(Uri.parse("https://pixel.facebook.com/tr?id=123"), mapOf("Accept" to "image/webp,*/*"))
    assertEquals("image/gif", gifResp.mimeType)

    val vastResp = UBlockEngine.blockedResponseForRequest(Uri.parse("https://ads.example.com/vast.xml"))
    assertEquals("application/xml", vastResp.mimeType)
    assertTrue(vastResp.data.readBytes().decodeToString().contains("<VAST"))

    // Document-start scriptlets & cosmetic rules generated properly
    val docScript = UBlockEngine.documentStartScript(enabled = true, pageUrl = "https://www.youtube.com/watch?v=1", pausedHosts = setOf("trusted.example.com"))
    assertNotNull(docScript)
    assertTrue(docScript!!.contains("trusted.example.com"))
    assertTrue(docScript.contains("globalPrivacyControl"))
    assertTrue(docScript.contains("__uboInstallJsonPrune"))
    val cosmeticScript = UBlockEngine.cosmeticFilterScript(enabled = true, pageUrl = "https://news.example.com")
    assertNotNull(cosmeticScript)
    assertTrue(cosmeticScript!!.contains(".ad-leaderboard"))
    assertNull(UBlockEngine.cosmeticFilterScript(enabled = true, pageUrl = "https://trusted.example.com/page", pausedHosts = setOf("trusted.example.com")))

    // Per-host AdBlocker pause registry
    WebViewTabPool.clearAdBlockPausedHosts()
    assertFalse(WebViewTabPool.isHostAdBlockPaused("https://news.example.com/article"))
    WebViewTabPool.setHostAdBlockPaused("https://www.news.example.com/article", true)
    assertTrue(WebViewTabPool.isHostAdBlockPaused("https://news.example.com/sports"))
    WebViewTabPool.clearAdBlockPausedHosts()
    assertFalse(WebViewTabPool.isHostAdBlockPaused("https://news.example.com/article"))
  }

  @Test
  fun `media sniffer detects mp4 hls dash and audio streams and filters ts chunks`() {
    val hls = MediaSniffer.classifyUrl("https://cdn.example.com/live/master.m3u8", "https://example.com", "Stream")
    assertNotNull(hls)
    assertEquals(MediaKind.STREAM_HLS, hls?.kind)

    val tsChunk = MediaSniffer.classifyUrl("https://cdn.example.com/live/seg_001.ts", "https://example.com", "Stream")
    assertNull(tsChunk)

    val mp4 = MediaSniffer.classifyUrl("https://cdn.example.com/video.mp4?token=123", "https://example.com", "Clip")
    assertNotNull(mp4)
    assertEquals(MediaKind.VIDEO, mp4?.kind)

    val queryMimeVideo = MediaSniffer.classifyUrl("https://cdn.example.com/stream?id=abc&mime=video%2Fmp4", "https://example.com", "CDN Clip")
    assertNotNull(queryMimeVideo)
    assertEquals(MediaKind.VIDEO, queryMimeVideo?.kind)

    val audio = MediaSniffer.classifyUrl("https://cdn.example.com/track.mp3", "https://example.com", "Track")
    assertNotNull(audio)
    assertEquals(MediaKind.AUDIO, audio?.kind)

    val html = MediaSniffer.classifyUrl("https://example.com/index.html", "https://example.com", "Page")
    assertNull(html)
  }

  @Test
  fun `speed engine normalizes domains and search queries`() {
    assertEquals(
      "https://wikipedia.org",
      NetCruiserSpeedEngine.normalizeInputToUrl("wikipedia.org", SearchEngine.DUCKDUCKGO),
    )
    assertEquals(
      "https://duckduckgo.com/?q=android+media3",
      NetCruiserSpeedEngine.normalizeInputToUrl("android media3", SearchEngine.DUCKDUCKGO),
    )
  }

  @Test
  fun `public relay manager parses plain proxy feeds and cloudflare trace responses`() {
    val rawList = """
      203.0.113.10:8080
      invalid-line
      198.51.100.42:1080
      99.99.99.99:99999
    """.trimIndent()
    val parsed = PublicRelayManager.parsePlainProxyLines(rawList, protocol = "SOCKS5", source = "ProxyScrape")
    assertEquals(2, parsed.size)
    assertEquals("203.0.113.10", parsed[0].ip)
    assertEquals(8080, parsed[0].port)
    assertEquals("SOCKS5", parsed[0].protocol)

    val traceBody = """
      fl=29f12
      ip=198.51.100.77
      loc=DE
      tls=TLSv1.3
    """.trimIndent()
    val trace = PublicRelayManager.parseCloudflareTrace(traceBody)
    assertNotNull(trace)
    assertEquals("198.51.100.77", trace!!.ip)
    assertEquals("DE", trace.countryCode)
    assertEquals("Germany", trace.country)
  }

  @Test
  fun `playlist resolver extracts m3u8 variants mpd dash baseurl m3u pls xspf and content range sizes`() {
    assertEquals(42_500_000L, MediaSniffer.parseTotalSizeFromContentRange("bytes 0-0/42500000"))
    assertNull(MediaSniffer.parseTotalSizeFromContentRange("bytes 0-0/*"))

    val parentHls =
      DetectedMediaItem(
        url = "https://cdn.example.com/videos/master.m3u8",
        title = "Demo Stream",
        kind = MediaKind.STREAM_HLS,
        mimeType = "application/x-mpegURL",
        sourcePageUrl = "https://example.com",
      )
    val hlsMaster = """
      #EXTM3U
      #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
      low/index.m3u8
      #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
      hd/index.m3u8
    """.trimIndent()
    val variants = PlaylistResolver.parseHlsMasterVariants(parentHls, hlsMaster)
    assertEquals(2, variants.size)
    assertEquals("1080p", variants[0].resolutionLabel)
    assertEquals("https://cdn.example.com/videos/hd/index.m3u8", variants[0].url)

    val mediaPlaylist = """
      #EXTM3U
      #EXTINF:6.0,
      seg1.ts
      #EXTINF:4.0,
      seg2.ts
    """.trimIndent()
    val stats = PlaylistResolver.parseHlsMediaPlaylistStats("https://cdn.example.com/videos/hd/index.m3u8", mediaPlaylist)
    assertEquals(2, stats.segmentUrls.size)
    assertEquals(10L, stats.totalDurationSeconds)

    val parentMpd = parentHls.copy(url = "https://cdn.example.com/dash/manifest.mpd", kind = MediaKind.STREAM_DASH)
    val mpdXml = """
      <MPD mediaPresentationDuration="PT1M40S">
        <Period>
          <AdaptationSet>
            <Representation id="1" bandwidth="2000000" height="720" mimeType="video/mp4">
              <BaseURL>video_720p.mp4</BaseURL>
            </Representation>
          </AdaptationSet>
        </Period>
      </MPD>
    """.trimIndent()
    val dashItems = PlaylistResolver.parseDashMpd(parentMpd, mpdXml)
    assertEquals(1, dashItems.size)
    assertEquals(MediaKind.VIDEO, dashItems[0].kind)
    assertEquals("https://cdn.example.com/dash/video_720p.mp4", dashItems[0].url)
    assertEquals(100L, dashItems[0].durationSeconds)
    assertEquals(25_000_000L, dashItems[0].contentSizeBytes)

    val parentPls = parentHls.copy(url = "https://cdn.example.com/list.pls", kind = MediaKind.PLAYLIST)
    val plsText = """
      [playlist]
      File1=https://cdn.example.com/clip1.mp4
      Title1=First Clip
      Length1=90
    """.trimIndent()
    val plsItems = PlaylistResolver.parsePlsPlaylist(parentPls, plsText)
    assertEquals(1, plsItems.size)
    assertEquals("First Clip", plsItems[0].title)
    assertEquals(90L, plsItems[0].durationSeconds)

    val m3uItems = PlaylistResolver.parseStandardM3u(
      parentPls.copy(url = "https://cdn.example.com/mix.m3u"),
      "#EXTM3U\n#EXTINF:120,Sample MP4\nmedia/sample.mp4",
    )
    assertEquals(1, m3uItems.size)
    assertEquals("https://cdn.example.com/media/sample.mp4", m3uItems[0].url)

    val xspfItems = PlaylistResolver.parseXspfPlaylist(
      parentPls.copy(url = "https://cdn.example.com/mix.xspf"),
      "<playlist><trackList><track><location>https://cdn.example.com/movie.webm</location><title>WebM Video</title><duration>45000</duration></track></trackList></playlist>",
    )
    assertEquals(1, xspfItems.size)
    assertEquals("WebM Video", xspfItems[0].title)
    assertEquals(45L, xspfItems[0].durationSeconds)
  }

  @Test
  fun `playlist resolver extracts mp4 links from byterange fmp4 hls and escaped json text`() {
    val byteRangeHls = """
      #EXTM3U
      #EXT-X-TARGETDURATION:10
      #EXT-X-MAP:URI="init.mp4"
      #EXTINF:10.0,
      #EXT-X-BYTERANGE:102400@0
      full_movie.mp4
      #EXTINF:10.0,
      #EXT-X-BYTERANGE:102400@102400
      full_movie.mp4
    """.trimIndent()
    val stats =
      PlaylistResolver.parseHlsMediaPlaylistStats(
        "https://cdn.example.com/vod/playlist.m3u8",
        byteRangeHls,
      )
    assertTrue(stats.hasByteRange)
    assertEquals("https://cdn.example.com/vod/init.mp4", stats.initMapUrl)
    assertEquals(listOf("https://cdn.example.com/vod/full_movie.mp4"), stats.directMp4Urls)

    val jsonHtmlSnippet = """
      {"hls":"https:\/\/cdn.example.com\/hls\/master.m3u8?t=1","mp4":"https:\/\/cdn.example.com\/files\/video_1080p.mp4?token=abc"}
    """.trimIndent()
    val extracted =
      PlaylistResolver.extractMediaLinksFromText(
        "https://example.com/watch",
        "Watch Demo",
        jsonHtmlSnippet,
      )
    assertEquals(2, extracted.size)
    // Direct .mp4 file should be prioritized first
    assertEquals(MediaKind.VIDEO, extracted[0].kind)
    assertEquals("https://cdn.example.com/files/video_1080p.mp4?token=abc", extracted[0].url)
    assertEquals(MediaKind.STREAM_HLS, extracted[1].kind)
  }

  @Test
  fun `media sniffer enforces 1MB minimum video threshold allows chunked unknown size and flags drm hls playlists`() {
    assertEquals(1_048_576L, MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES)
    assertTrue(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", 15_000_000L))
    assertTrue(MediaSniffer.isDownloadableVideoResponse(206, "application/octet-stream", 1_048_577L))
    assertTrue(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", 1_048_576L))
    assertTrue(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", null))
    assertFalse(MediaSniffer.isDownloadableVideoResponse(403, "video/mp4", 5_200_000L))
    assertFalse(MediaSniffer.isDownloadableVideoResponse(200, "text/html; charset=utf-8", 5_200_000L))
    assertFalse(MediaSniffer.isDownloadableVideoResponse(200, "audio/mpeg", 4_000_000L))
    assertFalse(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", 512L))
    assertFalse(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", 1_048_575L))
    // Segment probes explicitly pass minBytes = 0L to inspect sub-1MB TS chunks
    assertTrue(MediaSniffer.isDownloadableVideoResponse(200, "video/mp4", 512L, minBytes = 0L))

    val drmPlaylist = """
      #EXTM3U
      #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://fairplay.example.com/key"
      #EXTINF:6.0,
      seg1.ts
    """.trimIndent()
    val drmStats =
      PlaylistResolver.parseHlsMediaPlaylistStats(
        "https://cdn.example.com/drm/stream.m3u8",
        drmPlaylist,
      )
    assertTrue(drmStats.isDrmProtected)
  }

  @Test
  fun `playlist resolver extracts relative video tags json contentUrl and browser headers`() {
    val htmlWithJsonLdAndSource = """
      <html>
        <script type="application/ld+json">
          {"@type":"VideoObject","contentUrl":"https:\/\/cdn.example.com\/ld\/feature.mp4?a=1\u0026b=2"}
        </script>
        <video><source src="/assets/trailer_720p.mp4" type="video/mp4"></video>
      </html>
    """.trimIndent()
    val extracted =
      PlaylistResolver.extractMediaLinksFromText(
        "https://watch.example.com/player/42",
        "Watch Feature",
        htmlWithJsonLdAndSource,
      )
    val urls = extracted.map { it.url }
    assertTrue(urls.contains("https://cdn.example.com/ld/feature.mp4?a=1&b=2"))
    assertTrue(urls.contains("https://watch.example.com/assets/trailer_720p.mp4"))

    val req =
      MediaSniffer.buildBrowserRequestBuilder(
        url = "https://cdn.example.com/video.mp4",
        referer = "https://watch.example.com/player/42",
      ).build()
    assertEquals("https://watch.example.com/player/42", req.header("Referer"))
    assertEquals("https://watch.example.com", req.header("Origin"))
    assertEquals("*/*", req.header("Accept"))
  }

  @Test
  fun `device trace cleaner erases cache webview external downloads and leftover app files`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val cacheTrace = File(context.cacheDir, "http_cache_trace.tmp").apply { writeText("cached") }
    val codeCacheTrace = File(context.codeCacheDir, "shader_cache.bin").apply { writeText("shader") }
    val noBackupTrace = File(context.noBackupFilesDir, "nobackup_trace.dat").apply { writeText("trace") }
    val internalDownloadTrace =
      File(File(context.filesDir, "downloads").apply { mkdirs() }, "temp_video.mp4").apply {
        writeText("video")
      }
    val extDownloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    val extDownloadTrace = extDownloadsDir?.let { File(it, "staged.mp4").apply { writeText("ext") } }
    val appWebViewDir = File(context.dataDir, "app_webview").apply { mkdirs() }
    val webViewCookieFile = File(appWebViewDir, "Cookies").apply { writeText("cookie-data") }
    val sharedPrefsDir = File(context.dataDir, "shared_prefs").apply { mkdirs() }
    val prefsTrace = File(sharedPrefsDir, "ChromiumPrefs.xml").apply { writeText("<map/>") }
    val datastoreDir = File(context.filesDir, "datastore").apply { mkdirs() }
    val datastoreFile = File(datastoreDir, "netcruiser_browser_prefs.preferences_pb").apply { writeText("ds") }

    DeviceTraceCleaner.wipeFileSystemTraces(context)

    assertFalse(cacheTrace.exists())
    assertFalse(codeCacheTrace.exists())
    assertFalse(noBackupTrace.exists())
    assertFalse(internalDownloadTrace.exists())
    if (extDownloadTrace != null) {
      assertFalse(extDownloadTrace.exists())
    }
    assertFalse(webViewCookieFile.exists())
    assertFalse(appWebViewDir.exists())
    assertFalse(prefsTrace.exists())
    assertTrue(datastoreFile.exists())
  }

  @Test
  fun `data saver blocks heavy images webfonts prefetches and sourcemaps while allowing html pages svg icons and videos`() {
    assertTrue(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://cdn.example.com/hero.webp?w=1200")))
    assertTrue(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://cdn.example.com/favicon.ico")))
    assertTrue(NetCruiserDataSaver.isImageRequest(Uri.parse("https://cdn.example.com/favicon.ico")))
    assertTrue(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://fonts.example.com/inter.woff2")))
    assertTrue(
      NetCruiserDataSaver.shouldBlockForDataSaver(
        Uri.parse("https://example.com/next-page.html"),
        mapOf("Sec-Purpose" to "prefetch"),
      )
    )
    assertTrue(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://cdn.example.com/app.js.map")))
    assertFalse(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://cdn.example.com/icons/menu.svg")))
    assertFalse(NetCruiserDataSaver.shouldBlockForDataSaver(Uri.parse("https://cdn.example.com/clip.mp4")))
  }

  @Test
  fun `all search engines and theme modes resolve clean urls and states`() {
    assertEquals(2, com.example.data.AppThemeMode.entries.size)
    assertTrue(com.example.data.AppThemeMode.entries.contains(com.example.data.AppThemeMode.CYBER_OBSIDIAN))
    assertTrue(com.example.data.AppThemeMode.entries.contains(com.example.data.AppThemeMode.ZEN_LIGHT))
    assertTrue(com.example.data.SearchEngine.entries.size >= 12)
    com.example.data.SearchEngine.entries.forEach { engine ->
      val queryUrl = NetCruiserSpeedEngine.normalizeInputToUrl("privacy browser", engine)
      assertNotNull(queryUrl)
      assertTrue(queryUrl!!.startsWith("https://"))
    }
    assertEquals(
      "https://priv.au/search?q=privacy+browser",
      NetCruiserSpeedEngine.normalizeInputToUrl("privacy browser", SearchEngine.SEARXNG),
    )
    assertEquals(
      "https://search.marginalia.nu/search?query=privacy+browser",
      NetCruiserSpeedEngine.normalizeInputToUrl("privacy browser", SearchEngine.MARGINALIA),
    )
    assertEquals(
      "https://yacy.searchlab.eu/yacysearch.html?query=privacy+browser",
      NetCruiserSpeedEngine.normalizeInputToUrl("privacy browser", SearchEngine.YACY),
    )
  }

  @Test
  fun `custom proxy parser warp config and startup defaults stay strictly separate from adblocking`() {
    assertTrue(PublicRelayManager.isPublicRoutableIp("198.51.100.42"))
    assertFalse(PublicRelayManager.isPublicRoutableIp("127.0.0.1"))
    assertFalse(PublicRelayManager.isPublicRoutableIp("192.168.1.1"))
    assertFalse(PublicRelayManager.isPublicRoutableIp("10.0.0.5"))

    val custom = PublicRelayManager.parseSingleProxy("socks5://203.0.113.25:1080", "SOCKS5")
    assertNotNull(custom)
    assertEquals("203.0.113.25", custom!!.ip)
    assertEquals(1080, custom.port)
    assertEquals("SOCKS5", custom.protocol)
    assertNull(custom.username)

    val authUrlProxy = PublicRelayManager.parseSingleProxy("http://alice:s3cr3t@198.51.100.88:3128", "HTTP")
    assertNotNull(authUrlProxy)
    assertEquals("198.51.100.88", authUrlProxy!!.ip)
    assertEquals(3128, authUrlProxy.port)
    assertEquals("alice", authUrlProxy.username)
    assertEquals("s3cr3t", authUrlProxy.password)
    assertTrue(authUrlProxy.hasAuthentication)

    val authColonProxy = PublicRelayManager.parseSingleProxy("198.51.100.99:1080:bob:pass42", "SOCKS5")
    assertNotNull(authColonProxy)
    assertEquals("bob", authColonProxy!!.username)
    assertEquals("pass42", authColonProxy.password)

    assertNull(PublicRelayManager.parseSingleProxy("127.0.0.1:8080", "HTTP"))

    val defaultSettings = com.example.data.BrowserSettings()
    assertFalse(defaultSettings.autoWireGuardOnLaunchEnabled)
    assertFalse(defaultSettings.autoProxyOnLaunchEnabled)

    val warpConf =
      com.example.vpn.WireGuardManager.buildWarpConfigString(
        privateKeyBase64 = "cPrivKeyBase64Placeholder0000000000000000000=",
        peerPublicKeyBase64 = com.example.vpn.WireGuardManager.DEFAULT_WARP_PUBLIC_KEY,
        clientIpv4 = "172.16.0.2",
        endpoint = "162.159.192.1:2408",
      )
    assertTrue(com.example.vpn.WireGuardManager.hasValidWireGuardSections(warpConf))
    assertEquals("162.159.192.1:2408", com.example.vpn.WireGuardManager.parseEndpointFromConf(warpConf))
    assertTrue(warpConf.contains("Address = 172.16.0.2/32"))
    assertTrue(warpConf.contains("MTU = 1280"))

    val relays =
      listOf(
        com.example.vpn.PublicRelayNode("198.51.100.1", 8080, "United States", "US", "HTTP", "elite", latencyMs = 90L, isReachable = true),
        com.example.vpn.PublicRelayNode("198.51.100.2", 8080, "India", "IN", "HTTP", "elite", latencyMs = 240L, isReachable = true),
        com.example.vpn.PublicRelayNode("198.51.100.3", 1080, "Germany", "DE", "SOCKS5", "elite", latencyMs = 180L, isReachable = true),
        com.example.vpn.PublicRelayNode("198.51.100.4", 8080, "Germany", "DE", "HTTP", "elite", latencyMs = null, isReachable = false),
      ).sortedWith(PublicRelayManager.relayRankingComparator)
    assertEquals("DE", relays[0].countryCode)
    assertEquals("IN", relays[1].countryCode)
    assertEquals("US", relays[2].countryCode)
    assertFalse(relays[3].isReachable == true)
  }

  @Test
  fun `media downloader supports all file extensions dispositions mime resolution and data urls`() {
    assertEquals(
      "Q4 Report Final.pdf",
      com.example.media.MediaDownloader.parseDispositionFileName(
        "attachment; filename*=UTF-8''Q4%20Report%20Final.pdf"
      ),
    )
    assertEquals(
      "bundle-v2.zip",
      com.example.media.MediaDownloader.parseDispositionFileName(
        """attachment; filename="bundle-v2.zip""""
      ),
    )

    val longName =
      "very_long_download_filename_that_exceeds_eighty_characters_for_sure_without_losing_ext_final.apk"
    val sanitized = com.example.media.MediaDownloader.sanitizeFileNamePreservingExtension(longName)
    assertTrue(sanitized.endsWith(".apk"))
    assertTrue(sanitized.length <= 80)

    assertEquals(
      "application/pdf",
      com.example.media.MediaDownloader.resolveMimeType("manual.pdf", "application/octet-stream"),
    )
    assertEquals(
      "application/zip",
      com.example.media.MediaDownloader.resolveMimeType("archive.zip", null),
    )
    assertEquals(
      "application/vnd.android.package-archive",
      com.example.media.MediaDownloader.resolveMimeType("installer.apk", "application/octet-stream"),
    )
    assertEquals(
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      com.example.media.MediaDownloader.resolveMimeType("notes.docx", "application/octet-stream"),
    )

    val guessedPdf =
      com.example.media.MediaDownloader.guessDownloadFileName(
        url = "https://example.com/export?id=99",
        contentDisposition = "attachment; filename=\"invoice_99.pdf\"",
        mimeType = "application/octet-stream",
        isAdaptiveStream = false,
      )
    assertEquals("invoice_99.pdf", guessedPdf)

    val guessedZipFromMime =
      com.example.media.MediaDownloader.guessDownloadFileName(
        url = "https://example.com/archive/build",
        contentDisposition = null,
        mimeType = "application/zip",
        isAdaptiveStream = false,
      )
    assertEquals("build.zip", guessedZipFromMime)

    val decodedBase64 =
      com.example.media.MediaDownloader.parseDataUrl("data:text/plain;base64,SGVsbG8gTmV0Q3J1aXNlcg==")
    assertNotNull(decodedBase64)
    assertEquals("text/plain", decodedBase64!!.mimeType)
    assertEquals("Hello NetCruiser", String(decodedBase64.bytes))

    val decodedCsv =
      com.example.media.MediaDownloader.parseDataUrl("data:text/csv;charset=utf-8,col1%2Ccol2%0A1%2C2")
    assertNotNull(decodedCsv)
    assertEquals("text/csv", decodedCsv!!.mimeType)
    assertEquals("col1,col2\n1,2", String(decodedCsv.bytes))
  }

  @Test
  fun `compact data usage counter formats bytes kilobytes megabytes and gigabytes cleanly`() {
    assertEquals("0B", com.example.ui.components.formatCompactDataCounter(0L))
    assertEquals("512B", com.example.ui.components.formatCompactDataCounter(512L))
    assertEquals("42K", com.example.ui.components.formatCompactDataCounter(42 * 1024L))
    assertEquals("1.5M", com.example.ui.components.formatCompactDataCounter(1_572_864L))
    assertEquals("250M", com.example.ui.components.formatCompactDataCounter(250 * 1024L * 1024L))
    assertEquals("1.5G", com.example.ui.components.formatCompactDataCounter(1_610_612_736L))
  }

  @Test
  fun `long press context resolver handles links images media links video elements and plain text`() {
    val anchor =
      com.example.browser.WebViewTabPool.resolveContextTarget(
        pageUrl = "https://example.com",
        hitType = android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE,
        hitExtra = "https://example.com/article",
        domTarget = com.example.data.WebContextMenuTarget(linkText = "Read Article"),
      )
    assertNotNull(anchor)
    assertEquals("https://example.com/article", anchor!!.linkUrl)
    assertEquals("Read Article", anchor.linkText)
    assertNull(anchor.mediaUrl)

    val mediaLink =
      com.example.browser.WebViewTabPool.resolveContextTarget(
        pageUrl = "https://example.com/watch",
        hitType = android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE,
        hitExtra = "https://cdn.example.com/clip.mp4",
        domTarget = com.example.data.WebContextMenuTarget(linkText = "Download Video"),
      )
    assertNotNull(mediaLink)
    assertEquals("https://cdn.example.com/clip.mp4", mediaLink!!.mediaUrl)
    assertEquals(MediaKind.VIDEO, mediaLink.mediaKind)

    val videoDom =
      com.example.browser.WebViewTabPool.resolveContextTarget(
        pageUrl = "https://example.com/player",
        hitType = android.webkit.WebView.HitTestResult.UNKNOWN_TYPE,
        hitExtra = null,
        domTarget =
          com.example.data.WebContextMenuTarget(
            mediaUrl = "https://cdn.example.com/live/master.m3u8",
            mediaTitle = "Live Stream",
            imageUrl = "https://cdn.example.com/poster.jpg",
          ),
      )
    assertNotNull(videoDom)
    assertEquals("https://cdn.example.com/live/master.m3u8", videoDom!!.mediaUrl)
    assertEquals(MediaKind.STREAM_HLS, videoDom.mediaKind)
    assertEquals("https://cdn.example.com/poster.jpg", videoDom.imageUrl)

    val editField =
      com.example.browser.WebViewTabPool.resolveContextTarget(
        pageUrl = "https://example.com",
        hitType = android.webkit.WebView.HitTestResult.EDIT_TEXT_TYPE,
        hitExtra = null,
        domTarget = com.example.data.WebContextMenuTarget(linkUrl = "https://example.com"),
      )
    assertNull(editField)

    val plainText =
      com.example.browser.WebViewTabPool.resolveContextTarget(
        pageUrl = "https://example.com",
        hitType = android.webkit.WebView.HitTestResult.UNKNOWN_TYPE,
        hitExtra = null,
        domTarget = null,
      )
    assertNull(plainText)
  }

  @Test
  fun `webview tab pool only provides proxy credentials for exact matching proxy host`() {
    assertTrue(WebViewTabPool.shouldProvideProxyCredentials("203.0.113.10", "203.0.113.10"))
    assertTrue(WebViewTabPool.shouldProvideProxyCredentials("Proxy.Example.COM", "proxy.example.com"))
    assertFalse(WebViewTabPool.shouldProvideProxyCredentials("evil.example.com", "203.0.113.10"))
    assertFalse(WebViewTabPool.shouldProvideProxyCredentials("203.0.113.10", null))
    assertFalse(WebViewTabPool.shouldProvideProxyCredentials("", "203.0.113.10"))
  }

  @Test
  fun `secure config cipher encrypts decrypts handles empty and passes legacy plaintext`() {
    val keyGen = KeyGenerator.getInstance("AES")
    keyGen.init(256)
    val secretKey = keyGen.generateKey()

    val wgConf = "[Interface]\nPrivateKey = abc123==\n[Peer]\nEndpoint = 162.159.192.1:2408"
    val encrypted = SecureConfigCipher.encryptWithKey(wgConf, secretKey)
    assertTrue(encrypted.startsWith("enc:v1:"))
    assertFalse(encrypted.contains("abc123=="))
    assertEquals(wgConf, SecureConfigCipher.decryptWithKey(encrypted, secretKey))

    assertEquals(wgConf, SecureConfigCipher.decryptWithKey(wgConf, secretKey))
    assertEquals("", SecureConfigCipher.encrypt(""))
    assertEquals("", SecureConfigCipher.decrypt(""))
  }

  @Test
  fun `media downloader rejects oversized data urls`() {
    val overDecoded5Mb = "data:application/octet-stream;base64," + "A".repeat(7_000_000)
    assertNull(MediaDownloader.parseDataUrl(overDecoded5Mb))

    val overCharLimit = "data:text/plain;base64," + "A".repeat(7_500_005)
    assertNull(MediaDownloader.parseDataUrl(overCharLimit))
  }

  @Test
  fun `speed engine validates prewarm hosts strictly`() {
    assertTrue(NetCruiserSpeedEngine.isValidPrewarmHost("wikipedia.org"))
    assertTrue(NetCruiserSpeedEngine.isValidPrewarmHost("localhost"))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost(""))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost("invalid host.com"))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost(".leadingdot.com"))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost("trailingdot.com."))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost("singlelabel"))
    assertFalse(NetCruiserSpeedEngine.isValidPrewarmHost("user@host.com"))
  }

  @Test
  fun `search engine cycles seamlessly and normalizes queries and direct urls`() {
    val entries = SearchEngine.entries
    assertEquals(entries[1], entries.first().cycled(1))
    assertEquals(entries.last(), entries.first().cycled(-1))
    assertEquals(entries.first(), entries.last().cycled(1))

    assertEquals(
      "https://en.wikipedia.org/wiki/Special:Search?search=android+compose",
      NetCruiserSpeedEngine.normalizeInputToUrl("android compose", SearchEngine.WIKIPEDIA),
    )
    assertEquals(
      "https://priv.au/search?q=privacy",
      NetCruiserSpeedEngine.normalizeInputToUrl("privacy", SearchEngine.SEARXNG),
    )
    assertEquals(
      "https://wikipedia.org",
      NetCruiserSpeedEngine.normalizeInputToUrl("wikipedia.org", SearchEngine.DUCKDUCKGO),
    )
    assertEquals(
      "https://search.brave.com/search?q=compose+swipe",
      NetCruiserSpeedEngine.normalizeInputToUrl("compose swipe", SearchEngine.BRAVE),
    )
    assertNull(NetCruiserSpeedEngine.normalizeInputToUrl("compose swipe", SearchEngine.BRAVE, forceUrlOnly = true))
  }

  @Test
  fun `site media compat bypass host registry and playback header context work accurately`() {
    WebViewTabPool.clearMediaCompatBypassHosts()
    assertEquals("stream.example.com", WebViewTabPool.normalizeHostKey("https://www.Stream.Example.com/watch?v=1"))
    assertFalse(WebViewTabPool.isHostMediaCompatBypassed("https://stream.example.com/video/1"))

    WebViewTabPool.setHostMediaCompatBypass("https://www.stream.example.com/watch?v=1", true)
    assertTrue(WebViewTabPool.isHostMediaCompatBypassed("https://stream.example.com/embed/42"))

    WebViewTabPool.setHostMediaCompatBypass("stream.example.com", false)
    assertFalse(WebViewTabPool.isHostMediaCompatBypassed("https://stream.example.com/embed/42"))

    WebViewTabPool.setHostMediaCompatBypass("media.test.org", true)
    WebViewTabPool.clearMediaCompatBypassHosts()
    assertFalse(WebViewTabPool.isHostMediaCompatBypassed("https://media.test.org/live"))

    MediaSniffer.clearPlaybackContexts()
    val mediaUrl = "https://cdn.example.com/hls/master.m3u8?token=xyz"
    val refererUrl = "https://player.example.com/embed/99"
    MediaSniffer.registerPlaybackContext(mediaUrl, refererUrl, "NetCruiserUA/1.0")
    val ctx = MediaSniffer.getPlaybackContext(mediaUrl)
    assertNotNull(ctx)
    assertEquals(refererUrl, ctx!!.referer)
    assertEquals("https://player.example.com", ctx.origin)
    assertEquals("NetCruiserUA/1.0", ctx.userAgent)

    MediaSniffer.clearPlaybackContexts()
    assertNull(MediaSniffer.getPlaybackContext(mediaUrl))
  }

  @Test
  fun `segmented downloader plans contiguous chunks and reads checkpoint metadata`() {
    val segments = com.example.media.SegmentedDownloader.planSegments(totalBytes = 10_000_005L, maxSegments = 8)
    assertEquals(8, segments.size)
    assertEquals(0L, segments.first().startByte)
    assertEquals(10_000_004L, segments.last().endByte)
    for (i in 1 until segments.size) {
      assertEquals(segments[i - 1].endByte + 1L, segments[i].startByte)
    }
    assertEquals(10_000_005L, segments.sumOf { it.totalLength })

    val probeAcceptRange =
      com.example.media.SegmentedDownloader.ProbeResult(
        totalBytes = 5_000_000L,
        acceptRanges = true,
        etag = "\"abc\"",
        lastModified = null,
        contentDisposition = null,
        contentType = "video/mp4",
        finalUrl = "https://cdn.example.com/video.mp4",
      )
    val probeSmall = probeAcceptRange.copy(totalBytes = 256_000L)
    val probeNoRange = probeAcceptRange.copy(acceptRanges = false)
    val downloader = com.example.media.SegmentedDownloader(okhttp3.OkHttpClient())
    assertTrue(downloader.shouldUseSegmentedDownload(probeAcceptRange))
    assertFalse(downloader.shouldUseSegmentedDownload(probeSmall))
    assertFalse(downloader.shouldUseSegmentedDownload(probeNoRange))

    val context = ApplicationProvider.getApplicationContext<Context>()
    val targetFile = File(context.cacheDir, "seg_test_video.mp4")
    val metaFile = com.example.media.SegmentedDownloader.segMetaFileFor(targetFile)
    try {
      metaFile.writeText(
        """{"totalBytes":5000000,"segments":[{"index":0,"start":0,"end":2499999,"downloaded":1024},{"index":1,"start":2500000,"end":4999999,"downloaded":2048}]}"""
      )
      assertEquals(3072L, com.example.media.SegmentedDownloader.readSavedProgressBytes(targetFile))
      com.example.media.SegmentedDownloader.cleanupMetaFile(targetFile)
      assertFalse(metaFile.exists())
    } finally {
      metaFile.delete()
      targetFile.delete()
    }
  }

  @Test
  fun `external media support classifies inbound media intents subtitle mimes and leaves web urls for tabs`() {
    val contentVideoIntent =
      android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("content://media/external/video/media/42"), "video/mp4")
      }
    val classifiedVideo =
      com.example.media.ExternalMediaSupport.classifyExternalIntentMedia(
        intent = contentVideoIntent,
        resolveMimeType = { "video/mp4" },
        resolveDisplayName = { "vacation_clip.mp4" },
      )
    assertNotNull(classifiedVideo)
    assertEquals("vacation_clip.mp4", classifiedVideo!!.title)
    assertEquals(MediaKind.VIDEO, classifiedVideo.kind)
    assertEquals("video/mp4", classifiedVideo.mimeType)

    val contentAudioIntent =
      android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("content://media/external/audio/media/99"), "audio/mpeg")
      }
    val classifiedAudio =
      com.example.media.ExternalMediaSupport.classifyExternalIntentMedia(
        intent = contentAudioIntent,
        resolveMimeType = { "audio/mpeg" },
        resolveDisplayName = { "podcast_ep12.mp3" },
      )
    assertNotNull(classifiedAudio)
    assertEquals("podcast_ep12.mp3", classifiedAudio!!.title)
    assertEquals(MediaKind.AUDIO, classifiedAudio.kind)

    val hlsIntent =
      android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("https://cdn.example.com/live/master.m3u8"), "application/x-mpegURL")
      }
    val classifiedHls =
      com.example.media.ExternalMediaSupport.classifyExternalIntentMedia(
        intent = hlsIntent,
        resolveMimeType = { null },
        resolveDisplayName = { null },
      )
    assertNotNull(classifiedHls)
    assertEquals(MediaKind.STREAM_HLS, classifiedHls!!.kind)

    // Standard webpage links must continue opening in browser tabs instead of the media player
    val webPageIntent =
      android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://en.wikipedia.org/wiki/Android"))
    assertNull(
      com.example.media.ExternalMediaSupport.classifyExternalIntentMedia(
        intent = webPageIntent,
        resolveMimeType = { null },
        resolveDisplayName = { null },
      )
    )

    assertEquals(
      androidx.media3.common.MimeTypes.TEXT_VTT,
      com.example.media.ExternalMediaSupport.resolveSubtitleMimeType("movie_en.vtt"),
    )
    assertEquals(
      androidx.media3.common.MimeTypes.APPLICATION_SUBRIP,
      com.example.media.ExternalMediaSupport.resolveSubtitleMimeType("movie_en.srt"),
    )
    assertEquals(
      androidx.media3.common.MimeTypes.TEXT_SSA,
      com.example.media.ExternalMediaSupport.resolveSubtitleMimeType("anime.ass"),
    )
    assertEquals("Fit", com.example.media.ExternalMediaSupport.resizeModeLabel(0))
    assertEquals("Zoom", com.example.media.ExternalMediaSupport.resizeModeLabel(4))
    assertEquals("Fill", com.example.media.ExternalMediaSupport.resizeModeLabel(3))
  }

  @Test
  fun `media sniffer and playlist resolver filter ads thumbnails previews and sub-1mb videos while download transport identifies retryables`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    UBlockEngine.initialize(context)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = "")

    // Ads, thumbnails, hover previews, and sprites must be rejected cleanly
    assertNull(MediaSniffer.classifyUrl("https://cdn.example.com/thumbs/preview_360p.mp4", "https://example.com", "Preview"))
    assertNull(MediaSniffer.classifyUrl("https://cdn.example.com/media/hover_preview.mp4", "https://example.com", "Preview"))
    assertNull(MediaSniffer.classifyUrl("https://cdn.example.com/video.mp4?preview=1", "https://example.com", "Preview"))
    assertNull(MediaSniffer.classifyUrl("https://rr3---sn-abc.googlevideo.com/videoplayback?expire=123&adformat=15_2_1", "https://www.youtube.com", "Ad"))
    assertNull(MediaSniffer.classifyUrl("https://ads.example.com/preroll.mp4", "https://example.com", "Preroll"))
    assertNull(MediaSniffer.classifyUrl("https://cdn.example.com/thumb.jpg", "https://example.com", "Poster"))

    // Legitimate full video passes classification
    val valid = MediaSniffer.classifyUrl("https://cdn.example.com/movies/documentary_1080p.mp4", "https://example.com/watch", "Documentary")
    assertNotNull(valid)
    assertEquals(MediaKind.VIDEO, valid!!.kind)

    // PlaylistResolver filters out < 1 MB items, < 4s loops, and ad/thumbnail URLs
    val mixedCandidates =
      listOf(
        DetectedMediaItem(
          url = "https://cdn.example.com/tiny.mp4",
          title = "Tiny",
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = "https://example.com",
          contentSizeBytes = 600_000L,
          durationSeconds = 12L,
        ),
        DetectedMediaItem(
          url = "https://cdn.example.com/micro.mp4",
          title = "Micro",
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = "https://example.com",
          contentSizeBytes = 2_000_000L,
          durationSeconds = 2L,
        ),
        DetectedMediaItem(
          url = "https://cdn.example.com/thumbs/poster_clip.mp4",
          title = "Thumb",
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = "https://example.com",
          contentSizeBytes = 3_000_000L,
          durationSeconds = 15L,
        ),
        DetectedMediaItem(
          url = "https://cdn.example.com/feature_720p.mp4",
          title = "Feature",
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = "https://example.com",
          contentSizeBytes = 12_000_000L,
          durationSeconds = 120L,
        ),
      )
    val filtered = PlaylistResolver.filterDownloadableVideoCandidates(mixedCandidates)
    assertEquals(1, filtered.size)
    assertEquals("https://cdn.example.com/feature_720p.mp4", filtered.first().url)

    // Background engine transient retry classifier
    assertTrue(
      com.example.media.DownloadTransport.isRetryableFailure(
        com.example.media.DownloadTransport.RetryableDownloadException(503, "Service Unavailable")
      )
    )
    assertTrue(com.example.media.DownloadTransport.isRetryableFailure(java.net.SocketTimeoutException("timeout")))
    assertFalse(com.example.media.DownloadTransport.isRetryableFailure(IllegalArgumentException("bad arg")))
  }

  @Test
  fun `media sleep timer tracks selected duration and host permission reset isolates targets`() {
    assertEquals("Graphite Ember", com.example.data.AppThemeMode.CYBER_OBSIDIAN.displayName)
    assertEquals("Alabaster Paper", com.example.data.AppThemeMode.ZEN_LIGHT.displayName)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
    val manager = com.example.media.MediaPlaybackManager(context, testScope)
    manager.setSleepTimer(30)
    assertEquals(30, manager.uiState.value.sleepTimerSelectedMinutes)
    assertEquals(30 * 60_000L, manager.uiState.value.sleepTimerRemainingMs)
    manager.setSleepTimer(null)
    assertNull(manager.uiState.value.sleepTimerSelectedMinutes)
    assertNull(manager.uiState.value.sleepTimerRemainingMs)
    manager.release()

    val bridge = com.example.browser.webview.TabPermissionBridge()
    val noopCallbacks =
      object : com.example.browser.TabWebCallbacks {
        override fun onPageStarted(tabId: String, url: String) = Unit
        override fun onPageFinished(tabId: String, url: String, title: String, loadTimeMs: Long, canGoBack: Boolean, canGoForward: Boolean) = Unit
        override fun onProgressChanged(tabId: String, progress: Int) = Unit
        override fun onTitleReceived(tabId: String, title: String) = Unit
        override fun onTrackerBlocked(tabId: String, bytesSaved: Long) = Unit
        override fun onMediaDetected(tabId: String, items: List<DetectedMediaItem>) = Unit
        override fun onDownloadRequested(url: String, userAgent: String, contentDisposition: String, mimeType: String, hasUserGesture: Boolean, tabId: String, contentLengthBytes: Long) = Unit
        override fun onOpenNewTabRequested(url: String) = Unit
        override fun onCreatePopupTabRequested(isIncognito: Boolean): String? = null
        override fun onHttpsUpgradeFailed(tabId: String, failedHttpsUrl: String, fallbackHttpUrl: String, reason: String) = Unit
        override fun onPublicProxyHttpWarning(tabId: String, httpUrl: String) = Unit
        override fun onEnsureRuntimePermissions(types: Set<com.example.data.SitePermissionType>, onResult: (Boolean) -> Unit) = Unit
        override fun onSitePermissionRequested(tabId: String, origin: String, host: String, isIncognito: Boolean, requestedTypes: Set<com.example.data.SitePermissionType>, onDecision: (Boolean, Boolean) -> Unit) = Unit
        override fun onSitePermissionCanceled(tabId: String) = Unit
        override fun onPersistSitePermission(host: String, type: com.example.data.SitePermissionType, granted: Boolean) = Unit
        override fun onShowFullscreenView(view: android.view.View, callback: android.webkit.WebChromeClient.CustomViewCallback) = Unit
        override fun onHideFullscreenView() = Unit
        override fun onMainFrameNetworkError(tabId: String, errorCode: Int, description: String) = Unit
        override fun onContextMenuRequested(tabId: String, target: com.example.data.WebContextMenuTarget) = Unit
      }
    bridge.recordDecision("tab-1", "meet.example.com", setOf(com.example.data.SitePermissionType.CAMERA), granted = true, isIncognito = true, callbacks = noopCallbacks)
    bridge.recordDecision("tab-2", "meet.example.com", setOf(com.example.data.SitePermissionType.MICROPHONE), granted = true, isIncognito = true, callbacks = noopCallbacks)
    bridge.recordDecision("tab-1", "other.example.com", setOf(com.example.data.SitePermissionType.CAMERA), granted = true, isIncognito = true, callbacks = noopCallbacks)

    bridge.clearSessionPermissionsForHost("meet.example.com")
    assertNull(bridge.lookupDecision("tab-1", "meet.example.com", com.example.data.SitePermissionType.CAMERA, isIncognito = true))
    assertNull(bridge.lookupDecision("tab-2", "meet.example.com", com.example.data.SitePermissionType.MICROPHONE, isIncognito = true))
    assertEquals(true, bridge.lookupDecision("tab-1", "other.example.com", com.example.data.SitePermissionType.CAMERA, isIncognito = true))
  }

  @Test
  fun `session trace wipe clears caches and webview traces while preserving saved downloads`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cacheFile = File(context.cacheDir, "session_cache.tmp").apply { writeText("cache") }
    val internalDownload =
      File(File(context.filesDir, "downloads").apply { mkdirs() }, "saved_movie.mp4").apply {
        writeText("movie-bytes")
      }
    val extDownloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    val extSavedDownload =
      extDownloadsDir?.let { File(it, "kept_archive.zip").apply { writeText("zip-bytes") } }

    DeviceTraceCleaner.wipeFileSystemTraces(context, preserveSavedDownloads = true)

    assertFalse(cacheFile.exists())
    assertTrue(internalDownload.exists())
    if (extSavedDownload != null) {
      assertTrue(extSavedDownload.exists())
    }
    internalDownload.delete()
    extSavedDownload?.delete()
  }

  @Test
  fun `favicon cache saves reads fallback urls and player gesture hint defaults to unseen`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val defaults = com.example.data.BrowserSettings()
    assertFalse(defaults.hasSeenPlayerGestureHint)
    assertFalse(defaults.publicScrapedProxiesEnabled)

    assertEquals(
      "https://wikipedia.org/favicon.ico",
      FaviconCache.fallbackFaviconUrl("https://www.Wikipedia.org/wiki/Kotlin"),
    )
    assertNull(FaviconCache.fallbackFaviconUrl(""))
    assertNull(FaviconCache.cachedFaviconFile(context, "https://uncached.example.org"))

    val bmp = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
    try {
      val saved = FaviconCache.saveBitmapToDisk(context, "wikipedia.org", bmp)
      assertNotNull(saved)
      assertTrue(saved!!.exists())
      val cached = FaviconCache.cachedFaviconFile(context, "https://www.wikipedia.org/wiki/Android")
      assertNotNull(cached)
      assertEquals(saved.absolutePath, cached!!.absolutePath)
    } finally {
      bmp.recycle()
      File(context.cacheDir, "favicons").deleteRecursively()
    }
  }

  @Test
  fun `js media bridge enforces single-use nonces and tighter message limits for blob downloads`() {
    val received = mutableListOf<Triple<String, String, Boolean>>()
    val bridge =
      com.example.browser.NetCruiserMediaJsBridge(
        onDetected = {},
        currentPageUrlProvider = { "https://example.com/files" },
        onBlobDownloaded = { dataUrl, suggestedName, _, hasGesture ->
          received.add(Triple(dataUrl, suggestedName, hasGesture))
        },
      )

    val validDataUrl = "data:application/pdf;base64,JVBERi0xLjQ="
    // Unsolicited blobDownload without nonce must be rejected
    bridge.handleWebMessage(
      """{"type":"blobDownload","payload":{"dataUrl":"$validDataUrl","suggestedName":"driveby.pdf","mimeType":"application/pdf"}}"""
    )
    bridge.handleWebMessage(
      """{"type":"blobDownload","payload":{"dataUrl":"$validDataUrl","suggestedName":"driveby.pdf","mimeType":"application/pdf","nonce":"forged"}}"""
    )
    bridge.onBlobDownloadData(validDataUrl, "driveby.pdf", "application/pdf", "forged")
    assertTrue(received.isEmpty())

    // Oversized control message (>128 KB) without pending blob nonce must be rejected
    val hugeMediaMessage = """{"type":"mediaFound","payload":"""" + "x".repeat(140_000) + """"}"""
    bridge.handleWebMessage(hugeMediaMessage)
    assertTrue(received.isEmpty())

    // Valid issued nonce works once and records user gesture, then replay is rejected
    val nonce = bridge.issueBlobDownloadNonce(hasUserGesture = false, suggestedNameHint = "report.pdf", mimeTypeHint = "application/pdf")
    bridge.handleWebMessage(
      """{"type":"blobDownload","payload":{"dataUrl":"$validDataUrl","suggestedName":"report.pdf","mimeType":"application/pdf","nonce":"$nonce"}}"""
    )
    assertEquals(1, received.size)
    assertEquals(false, received.first().third)

    // Replay with same nonce must fail
    bridge.handleWebMessage(
      """{"type":"blobDownload","payload":{"dataUrl":"$validDataUrl","suggestedName":"report.pdf","mimeType":"application/pdf","nonce":"$nonce"}}"""
    )
    bridge.onBlobDownloadData(validDataUrl, "report.pdf", "application/pdf", nonce)
    assertEquals(1, received.size)
  }

  @Test
  fun `webview origin resolver restricts web messages to exact top-frame http origins`() {
    assertEquals("https://example.com", WebViewTabPool.resolveTopFrameOriginRule("https://Example.COM/path?a=1#h"))
    assertEquals("http://localhost:8080", WebViewTabPool.resolveTopFrameOriginRule("http://localhost:8080/app"))
    assertEquals("https://example.com", WebViewTabPool.resolveTopFrameOriginRule("https://example.com:443/"))
    assertEquals("http://example.com", WebViewTabPool.resolveTopFrameOriginRule("http://example.com:80/"))
    assertEquals("https://[::1]:8443", WebViewTabPool.resolveTopFrameOriginRule("https://[::1]:8443/test"))
    assertNull(WebViewTabPool.resolveTopFrameOriginRule("about:blank"))
    assertNull(WebViewTabPool.resolveTopFrameOriginRule("javascript:alert(1)"))
    assertNull(WebViewTabPool.resolveTopFrameOriginRule("file:///etc/passwd"))
    assertNull(WebViewTabPool.resolveTopFrameOriginRule("data:text/html,hi"))
    assertNull(WebViewTabPool.resolveTopFrameOriginRule(""))
  }

  @Test
  fun `kill switch blocks okhttp speed engine relay manager and generates webrtc websocket blockers while https-only defaults on`() =
    kotlinx.coroutines.runBlocking {
      val defaults = com.example.data.BrowserSettings()
      assertTrue(defaults.httpsOnlyEnabled)

      val context = ApplicationProvider.getApplicationContext<Context>()
      val speedEngine = NetCruiserSpeedEngine(context)
      speedEngine.updateKillSwitchBlocking(true)
      val err =
        kotlin.runCatching {
          speedEngine.okHttpClient.newCall(
            okhttp3.Request.Builder().url("https://example.com/test.bin").build()
          ).execute()
        }.exceptionOrNull()
      assertNotNull(err)
      assertTrue(err is java.io.IOException)
      assertTrue(err!!.message.orEmpty().contains("Kill Switch", ignoreCase = true))

      val relayManager = PublicRelayManager(isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking })
      assertNull(relayManager.fetchCurrentExitIp())
      val scan = relayManager.fetchAndProbePublicRelays()
      assertTrue(scan.relays.isEmpty())
      assertEquals(0, scan.totalCandidatesScanned)

      val killScript = UBlockEngine.killSwitchBlockScript()
      assertTrue(killScript.contains("WebSocket"))
      assertTrue(killScript.contains("RTCPeerConnection"))
      assertTrue(killScript.contains("webkitRTCPeerConnection"))
      assertTrue(killScript.contains("mozRTCPeerConnection"))
      assertTrue(killScript.contains("getUserMedia"))

      val wgManager = com.example.vpn.WireGuardManager(context, isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking })
      val warpResult = wgManager.registerCloudflareWarpConfig()
      assertTrue(warpResult.isFailure)
      assertTrue(warpResult.exceptionOrNull()?.message.orEmpty().contains("Kill Switch", ignoreCase = true))

      speedEngine.shutdown()
    }

  @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
  @Test
  fun `media service caller validation allows own app and system controllers while rejecting untrusted callers`() {
    val myPkg = "com.netcruiser.browser"
    val myUid = 10150

    val ownController =
      androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        myPkg,
        1234,
        myUid,
        1,
        1,
        false,
        android.os.Bundle.EMPTY,
      )
    assertTrue(
      com.example.media.NetCruiserMediaService.isAllowedMediaController(
        session = null,
        controller = ownController,
        expectedPackageName = myPkg,
        expectedUid = myUid,
      )
    )

    val spoofedPkgWrongUid =
      androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        myPkg,
        2222,
        10999,
        1,
        1,
        false,
        android.os.Bundle.EMPTY,
      )
    assertFalse(
      com.example.media.NetCruiserMediaService.isAllowedMediaController(
        session = null,
        controller = spoofedPkgWrongUid,
        expectedPackageName = myPkg,
        expectedUid = myUid,
      )
    )

    val thirdPartyUntrusted =
      androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "com.example.attacker",
        3333,
        10999,
        1,
        1,
        false,
        android.os.Bundle.EMPTY,
      )
    assertFalse(
      com.example.media.NetCruiserMediaService.isAllowedMediaController(
        session = null,
        controller = thirdPartyUntrusted,
        expectedPackageName = myPkg,
        expectedUid = myUid,
      )
    )

    val systemUiController =
      androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "com.android.systemui",
        999,
        android.os.Process.SYSTEM_UID,
        1,
        1,
        false,
        android.os.Bundle.EMPTY,
      )
    assertTrue(
      com.example.media.NetCruiserMediaService.isAllowedMediaController(
        session = null,
        controller = systemUiController,
        expectedPackageName = myPkg,
        expectedUid = myUid,
      )
    )

    val trustedController =
      androidx.media3.session.MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "com.android.bluetooth",
        1002,
        1002,
        1,
        1,
        true,
        android.os.Bundle.EMPTY,
      )
    assertTrue(
      com.example.media.NetCruiserMediaService.isAllowedMediaController(
        session = null,
        controller = trustedController,
        expectedPackageName = myPkg,
        expectedUid = myUid,
      )
    )
  }
}
