package com.example

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import com.example.browser.DeviceTraceCleaner
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.AdBlockLevel
import com.example.browser.ublock.AdBlockSolution
import com.example.browser.ublock.FilterListStorage
import com.example.browser.ublock.FilterListUpdater
import com.example.browser.ublock.FilterUpdateResult
import com.example.browser.ublock.UBlockEngine
import com.example.browser.webview.NetCruiserServiceWorkerController
import com.example.browser.webview.ServiceWorkerRuntimeAccess
import com.example.data.BrowserSettings
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdBlockStep1Test {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    WebViewTabPool.clearAdBlockPausedHosts()
    WebViewTabPool.clearMediaCompatBypassHosts()
    FilterListStorage.clearDownloadedLists(context)
    UBlockEngine.reloadDownloadedLists(context)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = "")
  }

  @After
  fun tearDown() {
    WebViewTabPool.clearAdBlockPausedHosts()
    WebViewTabPool.clearMediaCompatBypassHosts()
    FilterListStorage.clearDownloadedLists(context)
    UBlockEngine.reloadDownloadedLists(context)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = "")
  }

  @Test
  fun `service worker client intercepts ads trackers extensionless workers data saver and kill switch identically to page requests`() {
    var settings = BrowserSettings(adBlockLevel = AdBlockLevel.STRICT, liteModeEnabled = false)
    var killSwitch = false
    var activePage = "https://news.example.com/article"
    val blockedBytesEvents = mutableListOf<Long>()

    val client =
      NetCruiserServiceWorkerController.clientForTesting(
        object : ServiceWorkerRuntimeAccess {
          override fun currentSettings(): BrowserSettings = settings
          override fun isKillSwitchBlocking(): Boolean = killSwitch
          override fun activePageUrl(): String = activePage
          override fun onServiceWorkerTrackerBlocked(bytesSaved: Long) {
            blockedBytesEvents.add(bytesSaved)
          }
        }
      )

    // 1. Blocks known tracker/ad fetched from Service Worker using UBlockEngine rules
    val adSwReq =
      fakeWebRequest(
        url = "https://cdn.taboola.com/libtrc/loader.js",
        headers = mapOf("Referer" to "https://news.example.com/sw.js", "Sec-Fetch-Dest" to "script"),
      )
    val adResp = client.shouldInterceptRequest(adSwReq)
    assertNotNull(adResp)
    assertEquals("application/javascript", adResp!!.mimeType)
    assertEquals("*", adResp.responseHeaders["Access-Control-Allow-Origin"])
    assertEquals(1, blockedBytesEvents.size)

    // 2. Blocks extensionless service worker script registration via Sec-Fetch-Dest: serviceworker
    val extlessSwReq =
      fakeWebRequest(
        url = "https://doubleclick.net/register-worker?v=9",
        headers = mapOf("Referer" to "https://news.example.com/", "Sec-Fetch-Dest" to "serviceworker"),
      )
    val swScriptResp = client.shouldInterceptRequest(extlessSwReq)
    assertNotNull(swScriptResp)
    assertEquals("application/javascript", swScriptResp!!.mimeType)
    assertEquals(2, blockedBytesEvents.size)

    // 3. Allows clean first-party JSON/API fetch inside Service Worker
    val cleanReq =
      fakeWebRequest(
        url = "https://news.example.com/api/feed.json",
        headers = mapOf("Referer" to "https://news.example.com/sw.js"),
      )
    assertNull(client.shouldInterceptRequest(cleanReq))

    // 4. Respects per-site AdBlock pause resolved from Referer/Origin
    WebViewTabPool.setHostAdBlockPaused("https://news.example.com", true)
    assertNull(client.shouldInterceptRequest(adSwReq))
    WebViewTabPool.setHostAdBlockPaused("https://news.example.com", false)

    // 5. Respects global AdBlock OFF level
    settings = settings.copy(adBlockLevel = AdBlockLevel.OFF)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.OFF, "")
    assertNull(client.shouldInterceptRequest(adSwReq))
    settings = settings.copy(adBlockLevel = AdBlockLevel.STRICT)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, "")

    // 6. Respects Data Saver (Lite Mode) in Service Worker background fetches
    settings = settings.copy(liteModeEnabled = true)
    val heavyImageReq =
      fakeWebRequest(
        url = "https://news.example.com/hero-banner.webp",
        headers = mapOf("Referer" to "https://news.example.com/sw.js"),
      )
    val saverResp = client.shouldInterceptRequest(heavyImageReq)
    assertNotNull(saverResp)
    assertEquals("image/gif", saverResp!!.mimeType)
    assertEquals(0L, blockedBytesEvents.last())

    // 7. Enforces VPN Kill Switch (503) inside Service Worker requests
    killSwitch = true
    val ksResp = client.shouldInterceptRequest(cleanReq)
    assertNotNull(ksResp)
    assertEquals(503, ksResp!!.statusCode)
  }

  @Test
  fun `filter list updater downloads verifies sha256 manifest reloads engine live and rejects checksum mismatch`() =
    runBlocking {
      val targetAdUrl = Uri.parse("https://ota-ad-network.example.net/ads/banner.js")
      assertFalse(UBlockEngine.shouldBlock(targetAdUrl, "https://example.org"))

      val updatedUboContent =
        """
        ! Title: NetCruiser uBO OTA
        ! Version: 2026.12.99
        ||doubleclick.net^
        ||ota-ad-network.example.net^
        """.trimIndent()
      val updatedSha = FilterListStorage.sha256Hex(updatedUboContent.toByteArray())

      val manifestUrl = "https://filters.example.com/manifest.json"
      val listUrl = "https://filters.example.com/ublock_core.txt"
      val validManifestJson =
        """
        {
          "version": "2026.12.99",
          "lists": [
            {
              "solutionId": "ublock_origin",
              "url": "$listUrl",
              "sha256": "$updatedSha",
              "version": "2026.12.99"
            }
          ]
        }
        """.trimIndent()

      var serveTamperedList = false
      var listFetchCount = 0
      val testClient =
        OkHttpClient.Builder()
          .addInterceptor(
            Interceptor { chain ->
              val req = chain.request()
              val reqUrl = req.url.toString()
              val bodyText =
                when (reqUrl) {
                  manifestUrl -> validManifestJson
                  listUrl -> {
                    listFetchCount++
                    if (serveTamperedList) {
                      "! Tampered list\n||tampered-evil.example.org^"
                    } else {
                      updatedUboContent
                    }
                  }
                  else -> return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
                }
              Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bodyText.toResponseBody("text/plain".toMediaType()))
                .build()
            }
          )
          .build()

      // Rejects tampered payload when SHA-256 doesn't match and keeps bundled state clean
      serveTamperedList = true
      val failedResult = FilterListUpdater.checkAndUpdateFromManifest(context, testClient, manifestUrl)
      assertTrue(failedResult is FilterUpdateResult.Failed)
      assertTrue((failedResult as FilterUpdateResult.Failed).reason.contains("SHA-256", ignoreCase = true))
      assertFalse(UBlockEngine.shouldBlock(Uri.parse("https://tampered-evil.example.org/x.js"), "https://example.org"))

      // Accepts valid SHA-256 payload and updates UBlockEngine live without restart
      serveTamperedList = false
      listFetchCount = 0
      val successResult = FilterListUpdater.checkAndUpdateFromManifest(context, testClient, manifestUrl)
      assertTrue(successResult is FilterUpdateResult.Updated)
      val updated = successResult as FilterUpdateResult.Updated
      assertEquals("2026.12.99", updated.version)
      assertTrue(AdBlockSolution.UBLOCK_ORIGIN in updated.updatedSolutions)
      assertEquals(1, listFetchCount)
      assertTrue(UBlockEngine.shouldBlock(targetAdUrl, "https://example.org"))

      // ServiceWorkerClient immediately uses newly downloaded OTA rules
      val swClient =
        NetCruiserServiceWorkerController.clientForTesting(
          object : ServiceWorkerRuntimeAccess {
            override fun currentSettings(): BrowserSettings = BrowserSettings()
            override fun isKillSwitchBlocking(): Boolean = false
            override fun activePageUrl(): String = "https://example.org"
            override fun onServiceWorkerTrackerBlocked(bytesSaved: Long) = Unit
          }
        )
      assertNotNull(
        swClient.shouldInterceptRequest(
          fakeWebRequest(
            url = "https://ota-ad-network.example.net/ads/banner.js",
            headers = mapOf("Referer" to "https://example.org/sw.js"),
          )
        )
      )

      // Re-running with unchanged SHA-256 skips list download (data saving)
      val upToDateResult = FilterListUpdater.checkAndUpdateFromManifest(context, testClient, manifestUrl)
      assertTrue(upToDateResult is FilterUpdateResult.AlreadyUpToDate)
      assertEquals(1, listFetchCount)

      // Session trace wipe preserves downloaded filter lists; full wipe clears them
      DeviceTraceCleaner.wipeFileSystemTraces(context, preserveSavedDownloads = true)
      assertNotNull(FilterListStorage.readVerifiedOverrideLines(context, AdBlockSolution.UBLOCK_ORIGIN))

      // If stored file on disk is tampered with, integrity check rejects it cleanly
      val storedFile = FilterListStorage.overrideFileFor(context, AdBlockSolution.UBLOCK_ORIGIN)
      storedFile.writeText("! corrupted\n||corrupted.example.com^")
      assertNull(FilterListStorage.readVerifiedOverrideLines(context, AdBlockSolution.UBLOCK_ORIGIN))

      // Rejects plaintext HTTP non-loopback manifest URLs
      val insecureResult =
        FilterListUpdater.checkAndUpdateFromManifest(
          context,
          testClient,
          "http://filters.example.com/manifest.json",
        )
      assertTrue(insecureResult is FilterUpdateResult.Failed)
    }

  @Test
  fun `ublock engine handles blocking exceptions third-party removeparam and precompiled binary index`() {
    com.example.browser.ublock.UBlockCompiledIndexStore.invalidate(context)
    UBlockEngine.resetInMemoryForTesting()

    val customRules =
      """
      ||ad-beacon.example.net^${'$'}third-party
      @@||allowed-beacon.example.net^
      ||trusted-override.example.net^
      ||trusted-override.example.net^${'$'}important
      @@||trusted-override.example.net^
      *${'$'}removeparam=fbclid
      """.trimIndent()

    UBlockEngine.initialize(context)
    assertEquals(UBlockEngine.LoadSource.TEXT_COMPILED, UBlockEngine.lastLoadSource)
    UBlockEngine.updateProtectionLevel(AdBlockLevel.STRICT, rawCustomRules = customRules)

    val indexFile = com.example.browser.ublock.UBlockCompiledIndexStore.indexFile(context)
    assertTrue(indexFile.isFile)
    assertTrue(indexFile.length() > 100L)

    // Verify cold start loads from precompiled binary index instead of reparsing text
    UBlockEngine.resetInMemoryForTesting()
    UBlockEngine.initialize(context)
    assertEquals(UBlockEngine.LoadSource.PRECOMPILED_INDEX, UBlockEngine.lastLoadSource)

    // Third-party rule blocks cross-site beacon, allows first-party request
    assertTrue(
      UBlockEngine.shouldBlock(
        Uri.parse("https://ad-beacon.example.net/pixel.js"),
        pageUrl = "https://publisher.org/news",
      )
    )
    assertFalse(
      UBlockEngine.shouldBlock(
        Uri.parse("https://ad-beacon.example.net/pixel.js"),
        pageUrl = "https://ad-beacon.example.net/app",
      )
    )

    // Exception rule unblocks even after reload from binary index
    assertFalse(
      UBlockEngine.shouldBlock(
        Uri.parse("https://allowed-beacon.example.net/track.js"),
        pageUrl = "https://publisher.org/news",
      )
    )

    // $important beats @@ exception
    assertTrue(
      UBlockEngine.shouldBlock(
        Uri.parse("https://trusted-override.example.net/ad.js"),
        pageUrl = "https://publisher.org/news",
      )
    )

    // $removeparam strips tracking query parameter while keeping clean query params
    val stripped =
      UBlockEngine.stripTrackingParams(
        "https://shop.example.org/item?id=42&fbclid=IwAR12345&sort=asc"
      )
    assertEquals("https://shop.example.org/item?id=42&sort=asc", stripped)
  }

  @Test
  fun `filter list updater supports etag 304 and keeps last good rules when update fails`() =
    runBlocking {
      val manifestUrl = "https://filters.example.com/etag_manifest.json"
      val listUrl = "https://filters.example.com/etag_list.txt"
      val checksumUrl = "https://filters.example.com/etag_list.txt.sha256"

      val v1List =
        """
        ! V1 rules
        ||good-v1-ad.example.org^
        ||doubleclick.net^
        """.trimIndent()
      val v1Sha = FilterListStorage.sha256Hex(v1List.toByteArray())
      val manifestV1 =
        """
        {
          "version": "v1",
          "lists": [
            {
              "solutionId": "ublock_origin",
              "url": "$listUrl",
              "checksumUrl": "$checksumUrl",
              "version": "v1"
            }
          ]
        }
        """.trimIndent()

      var failNextUpdate = false
      var etagHitCount = 0
      var manifestRequests = 0

      val client =
        OkHttpClient.Builder()
          .addInterceptor(
            Interceptor { chain ->
              val req = chain.request()
              val url = req.url.toString()
              if (failNextUpdate) {
                return@Interceptor Response.Builder()
                  .request(req)
                  .protocol(Protocol.HTTP_1_1)
                  .code(503)
                  .message("Service Unavailable")
                  .body("".toResponseBody("text/plain".toMediaType()))
                  .build()
              }
              if (url == manifestUrl) {
                manifestRequests++
                val ifNoneMatch = req.header("If-None-Match")
                if (ifNoneMatch == "\"manifest-v1-etag\"") {
                  etagHitCount++
                  return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(304)
                    .message("Not Modified")
                    .header("ETag", "\"manifest-v1-etag\"")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
                }
                return@Interceptor Response.Builder()
                  .request(req)
                  .protocol(Protocol.HTTP_1_1)
                  .code(200)
                  .message("OK")
                  .header("ETag", "\"manifest-v1-etag\"")
                  .body(manifestV1.toResponseBody("application/json".toMediaType()))
                  .build()
              }
              val body =
                when (url) {
                  listUrl -> v1List
                  checksumUrl -> "$v1Sha  etag_list.txt\n"
                  else -> ""
                }
              Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("ETag", "\"list-v1-etag\"")
                .body(body.toResponseBody("text/plain".toMediaType()))
                .build()
            }
          )
          .build()

      // 1. First install resolves companion .sha256 URL & applies v1
      val firstResult = FilterListUpdater.checkAndUpdateFromManifest(context, client, manifestUrl)
      assertTrue(firstResult is FilterUpdateResult.Updated)
      assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://good-v1-ad.example.org/banner.js"), "https://site.org"))

      // 2. Subsequent check sends If-None-Match and handles HTTP 304 Not Modified cleanly
      val notModified = FilterListUpdater.checkAndUpdateFromManifest(context, client, manifestUrl)
      assertTrue(notModified is FilterUpdateResult.AlreadyUpToDate)
      assertEquals(1, etagHitCount)
      assertEquals(2, manifestRequests)

      // 3. Subsequent failed update preserves v1 rule set cleanly (rollback-safe)
      failNextUpdate = true
      val failedUpdate = FilterListUpdater.checkAndUpdateFromManifest(context, client, manifestUrl)
      assertTrue(failedUpdate is FilterUpdateResult.Failed)
      assertTrue(UBlockEngine.shouldBlock(Uri.parse("https://good-v1-ad.example.org/banner.js"), "https://site.org"))
      assertNotNull(FilterListStorage.readVerifiedOverrideLines(context, AdBlockSolution.UBLOCK_ORIGIN))
    }

  private fun fakeWebRequest(
    url: String,
    isMainFrame: Boolean = false,
    headers: Map<String, String> = emptyMap(),
  ): WebResourceRequest =
    object : WebResourceRequest {
      override fun getUrl(): Uri = Uri.parse(url)
      override fun isForMainFrame(): Boolean = isMainFrame
      override fun isRedirect(): Boolean = false
      override fun hasGesture(): Boolean = false
      override fun getMethod(): String = "GET"
      override fun getRequestHeaders(): MutableMap<String, String> = headers.toMutableMap()
    }
}
