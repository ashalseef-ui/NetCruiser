package com.example.ui.viewmodel

import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import com.example.browser.MediaSnifferCoordinator
import com.example.browser.TabWebCallbacks
import com.example.browser.WebViewTabPool
import com.example.data.BrowserRepository
import com.example.data.BrowserTabState
import com.example.data.DetectedMediaItem
import com.example.data.HttpsWarningState
import com.example.data.SitePermissionType
import com.example.data.WebContextMenuTarget
import com.example.vpn.VpnProxyCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Bridges WebViewClient / WebChromeClient / DownloadListener events from [WebViewTabPool]
 * back into [BrowserViewModel] state flows and coordinators.
 */
internal class BrowserTabWebCallbacks(
  private val scope: CoroutineScope,
  private val repository: BrowserRepository,
  private val webViewPool: WebViewTabPool,
  private val mediaSnifferCoordinator: MediaSnifferCoordinator,
  private val vpnCoordinator: VpnProxyCoordinator,
  private val siteControlActions: SiteControlActions,
  private val activeTabProvider: () -> BrowserTabState,
  private val updateTab: (String, (BrowserTabState) -> BrowserTabState) -> Unit,
  private val onNewTabRequested: (isIncognito: Boolean, url: String) -> Unit,
  private val onCreatePopupTab: (isIncognito: Boolean) -> String,
  private val onDownloadRequestedFromWeb: (
    url: String,
    mimeType: String,
    contentDisposition: String,
    hasUserGesture: Boolean,
    sourceTabId: String,
    contentLengthBytes: Long,
  ) -> Unit,
  private val onFullscreenViewChanged: (Pair<View, WebChromeClient.CustomViewCallback>?) -> Unit,
  private val onClearFullscreenView: () -> Unit,
  private val onContextMenuRequestedForActiveTab: (WebContextMenuTarget) -> Unit,
) : TabWebCallbacks {

  override fun onPageStarted(tabId: String, url: String) {
    mediaSnifferCoordinator.resetTab(tabId)
    val isBypassed = WebViewTabPool.isHostMediaCompatBypassed(url)
    val isAdBlockPaused = WebViewTabPool.isHostAdBlockPaused(url)
    val siteOverride = webViewPool.getSiteOverrideForUrl(url)
    updateTab(tabId) {
      it.copy(
        url = url,
        isLoading = true,
        progress = 10,
        isSpeedDial = false,
        isSecure = url.startsWith("https://", ignoreCase = true),
        isMediaCompatBypassEnabled = isBypassed,
        isAdBlockPausedForSite = isAdBlockPaused,
        siteJsEnabled = siteOverride?.jsEnabled ?: true,
        siteDesktopOverride = siteOverride?.desktopMode,
        trackersBlockedOnPage = 0,
        bytesSavedOnPage = 0L,
        detectedMedia = emptyList(),
        isScanningMedia = false,
        httpsWarning = null,
        hasLoginForm = false,
      )
    }
  }

  override fun onPageFinished(
    tabId: String,
    url: String,
    title: String,
    loadTimeMs: Long,
    canGoBack: Boolean,
    canGoForward: Boolean,
  ) {
    var blockedCount = 0
    var bytesSaved = 0L
    val isBypassed = WebViewTabPool.isHostMediaCompatBypassed(url)
    val isAdBlockPaused = WebViewTabPool.isHostAdBlockPaused(url)
    val siteOverride = webViewPool.getSiteOverrideForUrl(url)

    updateTab(tabId) { tab ->
      blockedCount = tab.trackersBlockedOnPage
      bytesSaved = tab.bytesSavedOnPage
      tab.copy(
        url = url,
        title = title,
        isLoading = false,
        progress = 100,
        lastLoadTimeMs = loadTimeMs,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
        isSpeedDial = false,
        isSecure = url.startsWith("https://", ignoreCase = true),
        isMediaCompatBypassEnabled = isBypassed,
        isAdBlockPausedForSite = isAdBlockPaused,
        siteJsEnabled = siteOverride?.jsEnabled ?: true,
        siteDesktopOverride = siteOverride?.desktopMode,
        hasLoginForm = tab.hasLoginForm || isLikelyLoginUrl(url),
      )
    }

    scope.launch {
      repository.preferences.recordTelemetry(blockedCount, bytesSaved, loadTimeMs)
    }
  }

  override fun onProgressChanged(tabId: String, progress: Int) {
    updateTab(tabId) { tab ->
      tab.copy(progress = progress, isLoading = progress in 1..99)
    }
  }

  override fun onTitleReceived(tabId: String, title: String) {
    updateTab(tabId) { it.copy(title = title) }
  }

  override fun onTrackerBlocked(tabId: String, bytesSaved: Long) {
    updateTab(tabId) {
      it.copy(
        trackersBlockedOnPage = it.trackersBlockedOnPage + 1,
        bytesSavedOnPage = it.bytesSavedOnPage + bytesSaved,
      )
    }
  }

  override fun onMediaDetected(tabId: String, items: List<DetectedMediaItem>) {
    mediaSnifferCoordinator.mergeAndProbeMediaItems(tabId, items)
  }

  override fun onDownloadRequested(
    url: String,
    userAgent: String,
    contentDisposition: String,
    mimeType: String,
    hasUserGesture: Boolean,
    tabId: String,
    contentLengthBytes: Long,
  ) {
    onDownloadRequestedFromWeb(url, mimeType, contentDisposition, hasUserGesture, tabId, contentLengthBytes)
  }

  override fun onOpenNewTabRequested(url: String) {
    onNewTabRequested(activeTabProvider().isIncognito, url)
  }

  override fun onCreatePopupTabRequested(isIncognito: Boolean): String =
    onCreatePopupTab(isIncognito)

  override fun onHttpsUpgradeFailed(
    tabId: String,
    failedHttpsUrl: String,
    fallbackHttpUrl: String,
    reason: String,
  ) {
    updateTab(tabId) {
      it.copy(
        isLoading = false,
        progress = 0,
        isSpeedDial = false,
        httpsWarning =
          HttpsWarningState(
            failedUrl = failedHttpsUrl,
            fallbackHttpUrl = fallbackHttpUrl,
            reason = reason,
            isPublicProxyWarning = false,
          ),
      )
    }
  }

  override fun onPublicProxyHttpWarning(tabId: String, httpUrl: String) {
    updateTab(tabId) {
      it.copy(
        url = httpUrl,
        isLoading = false,
        progress = 0,
        isSpeedDial = false,
        isSecure = false,
        httpsWarning =
          HttpsWarningState(
            failedUrl = WebViewTabPool.upgradeHttpToHttps(httpUrl),
            fallbackHttpUrl = httpUrl,
            reason =
              "Plain HTTP traffic over a free public proxy can be read or modified by the relay operator.",
            isPublicProxyWarning = true,
          ),
      )
    }
  }

  override fun onEnsureRuntimePermissions(
    types: Set<SitePermissionType>,
    onResult: (Boolean) -> Unit,
  ) {
    siteControlActions.ensureRuntimePermissions(types, onResult)
  }

  override fun onSitePermissionRequested(
    tabId: String,
    origin: String,
    host: String,
    isIncognito: Boolean,
    requestedTypes: Set<SitePermissionType>,
    onDecision: (granted: Boolean, rememberForSite: Boolean) -> Unit,
  ) {
    siteControlActions.enqueueSitePermissionPrompt(
      tabId = tabId,
      origin = origin,
      host = host,
      isIncognito = isIncognito,
      requestedTypes = requestedTypes,
      onDecision = onDecision,
    )
  }

  override fun onSitePermissionCanceled(tabId: String) {
    siteControlActions.cancelSitePermissionPrompt(tabId)
  }

  override fun onPersistSitePermission(host: String, type: SitePermissionType, granted: Boolean) {
    scope.launch { repository.saveSitePermission(host, type, granted) }
  }

  override fun onShowFullscreenView(view: View, callback: WebChromeClient.CustomViewCallback) {
    onFullscreenViewChanged(view to callback)
  }

  override fun onHideFullscreenView() {
    onClearFullscreenView()
  }

  override fun onMainFrameNetworkError(tabId: String, errorCode: Int, description: String) {
    val isProxyOrNetworkError =
      errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION ||
        errorCode == WebViewClient.ERROR_CONNECT ||
        errorCode == WebViewClient.ERROR_TIMEOUT ||
        errorCode == WebViewClient.ERROR_HOST_LOOKUP ||
        errorCode == WebViewClient.ERROR_IO ||
        errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE
    vpnCoordinator.handleMainFrameNetworkError(tabId, isProxyOrNetworkError)
  }

  override fun onContextMenuRequested(tabId: String, target: WebContextMenuTarget) {
    if (tabId == activeTabProvider().id) {
      onContextMenuRequestedForActiveTab(target)
    }
  }

  override fun onLoginFormDetected(tabId: String, hasLoginForm: Boolean) {
    updateTab(tabId) { tab ->
      val next = hasLoginForm || isLikelyLoginUrl(tab.url)
      if (tab.hasLoginForm == next) tab else tab.copy(hasLoginForm = next)
    }
  }

  private fun isLikelyLoginUrl(url: String): Boolean {
    if (url.isBlank()) return false
    return LOGIN_URL_REGEX.containsMatchIn(url)
  }

  private companion object {
    val LOGIN_URL_REGEX =
      Regex("""/(?:login|signin|sign-in|log-in|auth|oauth|sso|account/login)(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
  }
}
