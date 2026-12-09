package com.example.browser.webview

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import com.example.browser.NetCruiserDataSaver
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared subresource interception pipeline evaluated identically for WebView page requests and
 * Service Worker background/fetch requests.
 */
internal object RequestInterceptPipeline {

  data class InterceptResult(
    val response: WebResourceResponse? = null,
    val wasBlocked: Boolean = false,
    val bytesSaved: Long = 0L,
  )

  fun killSwitchResponse(): WebResourceResponse =
    WebResourceResponse(
      "text/plain",
      "utf-8",
      503,
      "Blocked by VPN Kill Switch",
      mapOf("Cache-Control" to "no-store"),
      ByteArrayInputStream(ByteArray(0)),
    )

  fun evaluateRequest(
    uri: Uri?,
    isMainFrame: Boolean,
    headers: Map<String, String>,
    pageUrl: String,
    settings: BrowserSettings,
    isKillSwitchBlocking: Boolean,
    checkMainFrameNavigation: Boolean = false,
  ): InterceptResult {
    if (isKillSwitchBlocking) {
      return InterceptResult(response = killSwitchResponse(), wasBlocked = false, bytesSaved = 0L)
    }
    if (uri == null) return InterceptResult()

    val isSiteBypassed = WebViewTabPool.isHostMediaCompatBypassed(pageUrl)
    val isAdBlockPaused = WebViewTabPool.isHostAdBlockPaused(pageUrl)

    if (!isSiteBypassed && !isAdBlockPaused && settings.ublockEnabled) {
      if (isMainFrame) {
        if (checkMainFrameNavigation &&
          UBlockEngine.isNavigationAdBlocked(uri = uri, pageUrl = pageUrl, isMainFrame = true, enabled = true)
        ) {
          return InterceptResult(
            response = UBlockEngine.blockedResponseForRequest(uri, headers),
            wasBlocked = true,
            bytesSaved = 0L,
          )
        }
      } else {
        val decision =
          UBlockEngine.shouldBlockRequest(
            uri = uri,
            pageUrl = pageUrl,
            isMainFrame = false,
            headers = headers,
            enabled = true,
          )
        if (decision.blocked) {
          return InterceptResult(
            response = UBlockEngine.blockedResponseForRequest(uri, headers, decision.redirectHint),
            wasBlocked = true,
            bytesSaved = 0L,
          )
        }
      }
    }

    if (!isMainFrame && !isSiteBypassed && settings.liteModeEnabled) {
      if (NetCruiserDataSaver.shouldBlockForDataSaver(uri, headers)) {
        val isImage = NetCruiserDataSaver.isImageRequest(uri, headers)
        return InterceptResult(
          response = NetCruiserDataSaver.emptySaverResponse(isImage = isImage),
          wasBlocked = true,
          bytesSaved = 0L,
        )
      }
    }

    return InterceptResult()
  }

  fun resolveServiceWorkerPageUrl(
    headers: Map<String, String>,
    activePageUrlFallback: String = "",
  ): String {
    val referer = headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
    if (!referer.isNullOrBlank()) return referer
    val origin = headers.entries.firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value
    if (!origin.isNullOrBlank()) return origin
    return activePageUrlFallback
  }
}

internal interface ServiceWorkerRuntimeAccess {
  fun currentSettings(): BrowserSettings
  fun isKillSwitchBlocking(): Boolean
  fun activePageUrl(): String
  fun onServiceWorkerTrackerBlocked(bytesSaved: Long)
}

/**
 * Routes WebView Service Worker network fetches (`fetch()`, `importScripts()`, SW registration)
 * through the exact same [UBlockEngine] and Data Saver pipeline used by regular page requests.
 */
internal class NetCruiserServiceWorkerClient(
  private val runtimeProvider: () -> ServiceWorkerRuntimeAccess?,
) : ServiceWorkerClientCompat() {

  override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
    val runtime = runtimeProvider() ?: return null
    val headers = request.requestHeaders.orEmpty()
    val pageUrl =
      RequestInterceptPipeline.resolveServiceWorkerPageUrl(
        headers = headers,
        activePageUrlFallback = runtime.activePageUrl(),
      )
    val outcome =
      RequestInterceptPipeline.evaluateRequest(
        uri = request.url,
        isMainFrame = request.isForMainFrame,
        headers = headers,
        pageUrl = pageUrl,
        settings = runtime.currentSettings(),
        isKillSwitchBlocking = runtime.isKillSwitchBlocking(),
      )
    if (outcome.wasBlocked) {
      runtime.onServiceWorkerTrackerBlocked(outcome.bytesSaved)
    }
    return outcome.response
  }
}

/**
 * Installs a single process-wide [NetCruiserServiceWorkerClient] onto [ServiceWorkerControllerCompat]
 * once Chromium is ready, binding live runtime access without leaking WebViews or Activities.
 */
internal object NetCruiserServiceWorkerController {
  private val runtimeRef = AtomicReference<ServiceWorkerRuntimeAccess?>(null)
  private val clientInstalled = AtomicBoolean(false)
  private val sharedClient = NetCruiserServiceWorkerClient { runtimeRef.get() }

  fun bindRuntime(runtime: ServiceWorkerRuntimeAccess) {
    runtimeRef.set(runtime)
  }

  fun installIfSupported(): Boolean {
    if (clientInstalled.get()) return true
    val supported =
      runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
          WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
      }.getOrDefault(false)
    if (!supported) return false

    return runCatching {
      ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(sharedClient)
      clientInstalled.set(true)
      true
    }.getOrDefault(false)
  }

  internal fun clientForTesting(runtime: ServiceWorkerRuntimeAccess): NetCruiserServiceWorkerClient =
    NetCruiserServiceWorkerClient { runtime }
}
