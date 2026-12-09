package com.example.ui.viewmodel

import com.example.browser.MediaSnifferCoordinator
import com.example.browser.TabWebCallbacks
import com.example.browser.NetCruiserSpeedEngine
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.SearchEngine
import com.example.ui.BrowserSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Encapsulates tab creation, navigation, history back/forward, reloading, and tab closing. */
internal class TabNavigationActions(
  private val speedEngine: NetCruiserSpeedEngine,
  private val webViewPool: WebViewTabPool,
  private val mediaSnifferCoordinator: MediaSnifferCoordinator,
  private val tabWebCallbacksProvider: () -> TabWebCallbacks,
  private val tabs: MutableStateFlow<List<BrowserTabState>>,
  private val activeTabId: MutableStateFlow<String>,
  private val activeSheet: MutableStateFlow<BrowserSheet>,
  private val isBrowserFullscreen: MutableStateFlow<Boolean>,
  private val activeTabProvider: () -> BrowserTabState,
  private val settingsProvider: () -> BrowserSettings,
  private val updateTab: (String, (BrowserTabState) -> BrowserTabState) -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  fun reloadTabById(tabId: String) {
    webViewPool.findWebView(tabId)?.reload()
  }

  fun loadUrlInActiveEngine(tabId: String, isIncognito: Boolean, url: String) {
    val wv = webViewPool.getOrCreateWebView(tabId, isIncognito, tabWebCallbacksProvider())
    webViewPool.syncWebMessageListenerOrigin(tabId, wv, url)
    wv.loadUrl(url)
  }

  fun createPopupTab(isIncognito: Boolean): String {
    val popupTab =
      BrowserTabState(
        url = "",
        title = if (isIncognito) "Private Tab" else "New Tab",
        isIncognito = isIncognito,
        isSpeedDial = false,
        isLoading = true,
        progress = 10,
      )
    tabs.update { it + popupTab }
    activeTabId.value = popupTab.id
    activeSheet.value = BrowserSheet.NONE
    return popupTab.id
  }

  fun navigate(rawInput: String, overrideEngine: SearchEngine? = null) {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return
    val engine = overrideEngine ?: settingsProvider().searchEngine
    val targetUrl = NetCruiserSpeedEngine.normalizeInputToUrl(trimmed, engine) ?: return
    val current = activeTabProvider()
    when (val decision = webViewPool.resolveOutgoingNavigation(current.id, targetUrl)) {
      WebViewTabPool.OutgoingNavigationDecision.BlockedByKillSwitch -> {
        updateTab(current.id) { it.copy(isLoading = false, progress = 0) }
        onShowMessage("Blocked by VPN Kill Switch — reconnect WireGuard or turn off Kill Switch")
        activeSheet.value = BrowserSheet.NONE
      }
      is WebViewTabPool.OutgoingNavigationDecision.WarnPublicProxyHttp -> {
        tabWebCallbacksProvider().onPublicProxyHttpWarning(current.id, decision.httpUrl)
        activeSheet.value = BrowserSheet.NONE
      }
      is WebViewTabPool.OutgoingNavigationDecision.LoadUrl -> {
        val resolvedUrl =
          UBlockEngine.stripTrackingParams(decision.url, enabled = settingsProvider().ublockEnabled)
        speedEngine.prewarmOrigin(resolvedUrl)
        updateTab(current.id) {
          it.copy(
            url = resolvedUrl,
            isSpeedDial = false,
            isLoading = true,
            progress = 5,
            isSecure = resolvedUrl.startsWith("https://", ignoreCase = true),
            isMediaCompatBypassEnabled = WebViewTabPool.isHostMediaCompatBypassed(resolvedUrl),
            isAdBlockPausedForSite = WebViewTabPool.isHostAdBlockPaused(resolvedUrl),
            httpsWarning = null,
          )
        }
        loadUrlInActiveEngine(current.id, current.isIncognito, resolvedUrl)
        activeSheet.value = BrowserSheet.NONE
      }
    }
  }

  fun hardReloadActiveTab() {
    val current = activeTabProvider()
    if (current.isSpeedDial) return
    val wv = webViewPool.findWebView(current.id) ?: return
    wv.clearCache(true)
    wv.reload()
    onShowMessage("Hard reload (cache bypassed)")
  }

  fun goBack(): Boolean {
    val current = activeTabProvider()
    if (current.isSpeedDial) return false
    val wv = webViewPool.findWebView(current.id)
    return if (wv != null && wv.canGoBack()) {
      wv.goBack()
      true
    } else {
      goHome()
      true
    }
  }

  fun goForward() {
    val current = activeTabProvider()
    val wv = webViewPool.findWebView(current.id)
    if (current.isSpeedDial && wv != null && current.url.isNotBlank()) {
      updateTab(current.id) { it.copy(isSpeedDial = false) }
    } else if (wv != null && wv.canGoForward()) {
      wv.goForward()
    }
  }

  fun reloadOrStop() {
    val current = activeTabProvider()
    if (current.isSpeedDial) return
    val wv = webViewPool.findWebView(current.id) ?: return
    if (current.isLoading) {
      wv.stopLoading()
      updateTab(current.id) { it.copy(isLoading = false, progress = 0) }
    } else {
      wv.reload()
    }
  }

  fun goHome() {
    val current = activeTabProvider()
    updateTab(current.id) {
      it.copy(isSpeedDial = true, title = "Speed Dial", isLoading = false, progress = 0)
    }
    isBrowserFullscreen.value = false
    activeSheet.value = BrowserSheet.NONE
  }

  fun newTab(isIncognito: Boolean = false, initialUrl: String = "") {
    val resolvedInputUrl =
      if (initialUrl.isNotBlank()) {
        NetCruiserSpeedEngine.normalizeInputToUrl(initialUrl, settingsProvider().searchEngine).orEmpty()
      } else {
        ""
      }
    val newTab =
      BrowserTabState(
        url = resolvedInputUrl,
        title = if (resolvedInputUrl.isBlank()) (if (isIncognito) "Private Dial" else "Speed Dial") else resolvedInputUrl,
        isIncognito = isIncognito,
        isSpeedDial = resolvedInputUrl.isBlank(),
      )
    tabs.update { it + newTab }
    activeTabId.value = newTab.id
    activeSheet.value = BrowserSheet.NONE
    if (resolvedInputUrl.isNotBlank()) {
      when (val decision = webViewPool.resolveOutgoingNavigation(newTab.id, resolvedInputUrl)) {
        WebViewTabPool.OutgoingNavigationDecision.BlockedByKillSwitch -> {
          onShowMessage("Blocked by VPN Kill Switch — reconnect WireGuard or turn off Kill Switch")
        }
        is WebViewTabPool.OutgoingNavigationDecision.WarnPublicProxyHttp -> {
          tabWebCallbacksProvider().onPublicProxyHttpWarning(newTab.id, decision.httpUrl)
        }
        is WebViewTabPool.OutgoingNavigationDecision.LoadUrl -> {
          val loadTarget =
            UBlockEngine.stripTrackingParams(decision.url, enabled = settingsProvider().ublockEnabled)
          updateTab(newTab.id) {
            it.copy(
              url = loadTarget,
              isLoading = true,
              progress = 5,
              isSecure = loadTarget.startsWith("https://", ignoreCase = true),
            )
          }
          speedEngine.prewarmOrigin(loadTarget)
          loadUrlInActiveEngine(newTab.id, isIncognito, loadTarget)
        }
      }
    }
  }

  fun switchToNextTab() {
    val list = tabs.value
    if (list.size <= 1) return
    val currentIndex = list.indexOfFirst { it.id == activeTabId.value }
    if (currentIndex == -1) return
    activeTabId.value = list[(currentIndex + 1) % list.size].id
    activeSheet.value = BrowserSheet.NONE
  }

  fun switchToPreviousTab() {
    val list = tabs.value
    if (list.size <= 1) return
    val currentIndex = list.indexOfFirst { it.id == activeTabId.value }
    if (currentIndex == -1) return
    activeTabId.value = list[(currentIndex - 1 + list.size) % list.size].id
    activeSheet.value = BrowserSheet.NONE
  }

  fun selectTab(tabId: String) {
    if (tabs.value.any { it.id == tabId }) {
      activeTabId.value = tabId
    }
    activeSheet.value = BrowserSheet.NONE
  }

  fun closeTab(tabId: String) {
    val currentList = tabs.value
    if (currentList.size <= 1) {
      webViewPool.destroyTab(tabId)
      mediaSnifferCoordinator.resetTab(tabId)
      val fresh = BrowserTabState(title = "Speed Dial", isSpeedDial = true)
      tabs.value = listOf(fresh)
      activeTabId.value = fresh.id
      return
    }
    val index = currentList.indexOfFirst { it.id == tabId }
    val remaining = currentList.filterNot { it.id == tabId }
    webViewPool.destroyTab(tabId)
    mediaSnifferCoordinator.resetTab(tabId)
    tabs.value = remaining
    if (activeTabId.value == tabId) {
      val nextIndex = (index - 1).coerceIn(0, remaining.lastIndex)
      activeTabId.value = remaining[nextIndex].id
    }
  }

  fun closeAllTabs() {
    tabs.value.forEach { tab ->
      webViewPool.destroyTab(tab.id)
      mediaSnifferCoordinator.resetTab(tab.id)
    }
    val fresh = BrowserTabState(title = "Speed Dial", isSpeedDial = true)
    tabs.value = listOf(fresh)
    activeTabId.value = fresh.id
    activeSheet.value = BrowserSheet.NONE
    onShowMessage("All tabs closed")
  }
}
