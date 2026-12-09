package com.example

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.browser.FaviconCache
import com.example.browser.NetCruiserSpeedEngine
import com.example.browser.TabWebCallbacks
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.UBlockEngine
import com.example.data.BookmarkEntity
import com.example.data.DetectedMediaItem
import com.example.data.SearchEngine
import com.example.data.SitePermissionType
import com.example.data.WebContextMenuTarget
import com.example.ui.BrowserViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase3SpeedTest {

  @Test
  fun `browserViewModel defers non-essential startup work until onFirstFrameRendered`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    val vm = BrowserViewModel(app)
    assertFalse(
      "Post-first-frame startup must not run eagerly inside ViewModel.init",
      vm.hasRunPostFirstFrameStartup,
    )
    vm.onFirstFrameRendered()
    assertTrue(
      "onFirstFrameRendered must run deferred subsystems once Frame 1 commits",
      vm.hasRunPostFirstFrameStartup,
    )
  }

  @Test
  fun `uBlock binary precompiled index cold load is faster than text list compilation`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    // Warm JIT once cleanly before timing
    UBlockEngine.compileColdFromTextForBenchmark(app)
    UBlockEngine.resetInMemoryForTesting()
    UBlockEngine.initialize(app)

    val textRuns = mutableListOf<Long>()
    val indexRuns = mutableListOf<Long>()
    var ruleCount = 0
    repeat(5) {
      val stats = UBlockEngine.compileColdFromTextForBenchmark(app)
      ruleCount = stats.totalRules
      assertEquals(UBlockEngine.LoadSource.TEXT_COMPILED, UBlockEngine.lastLoadSource)
      textRuns += UBlockEngine.lastLoadDurationNs

      UBlockEngine.resetInMemoryForTesting()
      UBlockEngine.initialize(app)
      assertEquals(UBlockEngine.LoadSource.PRECOMPILED_INDEX, UBlockEngine.lastLoadSource)
      indexRuns += UBlockEngine.lastLoadDurationNs
    }

    val medianTextNs = textRuns.sorted()[2]
    val medianIndexNs = indexRuns.sorted()[2]
    println(
      "PHASE3_BENCH uBlock rules=%d medianTextCompileMs=%.3f medianBinaryIndexLoadMs=%.3f"
        .format(ruleCount, medianTextNs / 1_000_000.0, medianIndexNs / 1_000_000.0)
    )
    assertTrue(
      "Binary precompiled index median load ($medianIndexNs ns) should beat text parse/compile ($medianTextNs ns)",
      medianIndexNs < medianTextNs,
    )
  }

  @Test
  fun `webViewTabPool prewarms at most one standby standard WebView and reuses it`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    try {
      val speedEngine = NetCruiserSpeedEngine(app)
      val pool = WebViewTabPool(app, speedEngine, scope)

      assertTrue(pool.prewarmSingleStandbyWebView())
      assertEquals(1, pool.standbyWebViewsCreatedCount)
      assertFalse(
        "Calling prewarmSingleStandbyWebView a second time must not allocate a 2nd standby WebView",
        pool.prewarmSingleStandbyWebView(),
      )
      assertEquals(1, pool.standbyWebViewsCreatedCount)

      val wv =
        pool.getOrCreateWebView(
          tabId = "tab-1",
          isIncognito = false,
          callbacks = noOpCallbacks(),
          fallbackUrl = "https://example.com",
        )
      assertNotNull(wv)
      assertFalse(
        "Once active tab exists, prewarmSingleStandbyWebView must remain no-op",
        pool.prewarmSingleStandbyWebView(),
      )
      pool.destroyAllTabs()
    } finally {
      scope.cancel()
    }
  }

  @Test
  fun `omnibox prefetch resolves single top suggestion by host prefix, bookmark, or search engine`() {
    val bookmarks =
      listOf(
        BookmarkEntity(id = 1, url = "https://news.ycombinator.com/", title = "Hacker News"),
        BookmarkEntity(id = 2, url = "https://developer.android.com/", title = "Android Docs"),
      )
    val speedDial =
      listOf(
        BookmarkEntity(id = 3, url = "https://wikipedia.org/", title = "Wikipedia", isSpeedDial = true),
      )

    assertNull(
      BrowserViewModel.resolveTopOmniboxPrewarmUrl("a", bookmarks, speedDial, SearchEngine.DUCKDUCKGO)
    )
    assertEquals(
      "https://example.org",
      BrowserViewModel.resolveTopOmniboxPrewarmUrl("example.org", bookmarks, speedDial, SearchEngine.DUCKDUCKGO),
    )
    assertEquals(
      "https://wikipedia.org/",
      BrowserViewModel.resolveTopOmniboxPrewarmUrl("wiki", bookmarks, speedDial, SearchEngine.DUCKDUCKGO),
    )
    assertEquals(
      "https://news.ycombinator.com/",
      BrowserViewModel.resolveTopOmniboxPrewarmUrl("Hacker", bookmarks, speedDial, SearchEngine.DUCKDUCKGO),
    )
    assertEquals(
      "https://duckduckgo.com",
      BrowserViewModel.resolveTopOmniboxPrewarmUrl("kotlin performance", bookmarks, speedDial, SearchEngine.DUCKDUCKGO),
    )
  }

  @Test
  fun `http cache size cap is 150 MB`() {
    assertEquals(150L * 1024L * 1024L, NetCruiserSpeedEngine.HTTP_CACHE_SIZE_BYTES)
  }

  @Test
  fun `faviconCache warmUpIndexAsync avoids main-thread stat before warm-up and resolves after`() {
    val app = ApplicationProvider.getApplicationContext<NetCruiserApp>()
    FaviconCache.clearMemoryIndex()
    val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
    val saved = FaviconCache.saveBitmapToDisk(app, "example.com", bitmap)
    assertNotNull(saved)

    // Clear only the in-memory index to simulate cold app restart
    FaviconCache.clearMemoryIndex()
    assertNull(
      "Main thread must not perform synchronous disk stat before index warm-up",
      FaviconCache.cachedFaviconFile(app, "https://example.com"),
    )

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    FaviconCache.warmUpIndexAsync(app, scope)
    // Drain background thread write/scan briefly
    val deadline = System.currentTimeMillis() + 2000L
    while (!FaviconCache.isIndexWarmed && System.currentTimeMillis() < deadline) {
      Thread.sleep(10L)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(FaviconCache.isIndexWarmed)
    val resolved: File? = FaviconCache.cachedFaviconFile(app, "https://example.com/news")
    assertNotNull(resolved)
    FaviconCache.clearMemoryIndex()
    scope.cancel()
  }

  private fun noOpCallbacks(): TabWebCallbacks =
    object : TabWebCallbacks {
      override fun onPageStarted(tabId: String, url: String) = Unit
      override fun onPageFinished(
        tabId: String,
        url: String,
        title: String,
        loadTimeMs: Long,
        canGoBack: Boolean,
        canGoForward: Boolean,
      ) = Unit
      override fun onProgressChanged(tabId: String, progress: Int) = Unit
      override fun onTitleReceived(tabId: String, title: String) = Unit
      override fun onTrackerBlocked(tabId: String, bytesSaved: Long) = Unit
      override fun onMediaDetected(tabId: String, items: List<DetectedMediaItem>) = Unit
      override fun onDownloadRequested(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        hasUserGesture: Boolean,
        tabId: String,
        contentLengthBytes: Long,
      ) = Unit
      override fun onOpenNewTabRequested(url: String) = Unit
      override fun onCreatePopupTabRequested(isIncognito: Boolean): String? = null
      override fun onHttpsUpgradeFailed(tabId: String, failedHttpsUrl: String, fallbackHttpUrl: String, reason: String) = Unit
      override fun onPublicProxyHttpWarning(tabId: String, httpUrl: String) = Unit
      override fun onEnsureRuntimePermissions(types: Set<SitePermissionType>, onResult: (Boolean) -> Unit) = Unit
      override fun onSitePermissionRequested(
        tabId: String,
        origin: String,
        host: String,
        isIncognito: Boolean,
        requestedTypes: Set<SitePermissionType>,
        onDecision: (granted: Boolean, rememberForSite: Boolean) -> Unit,
      ) = Unit
      override fun onSitePermissionCanceled(tabId: String) = Unit
      override fun onPersistSitePermission(host: String, type: SitePermissionType, granted: Boolean) = Unit
      override fun onShowFullscreenView(view: android.view.View, callback: android.webkit.WebChromeClient.CustomViewCallback) = Unit
      override fun onHideFullscreenView() = Unit
      override fun onMainFrameNetworkError(tabId: String, errorCode: Int, description: String) = Unit
      override fun onContextMenuRequested(tabId: String, target: WebContextMenuTarget) = Unit
    }
}
