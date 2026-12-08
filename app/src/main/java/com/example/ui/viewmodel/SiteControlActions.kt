package com.example.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.browser.WebViewTabPool
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.SitePermissionType
import com.example.ui.RuntimePermissionRequestState
import com.example.ui.SitePermissionPromptState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Manages per-site overrides (JS, Desktop Mode, Media Compat Bypass, uBlock Origin pause),
 * HTTPS/Public Proxy interstitial decisions, and Android + WebView permission prompts.
 */
internal class SiteControlActions(
  private val app: Application,
  private val scope: CoroutineScope,
  private val repository: BrowserRepository,
  private val webViewPool: WebViewTabPool,
  private val settingsProvider: () -> BrowserSettings,
  private val activeTabProvider: () -> BrowserTabState,
  private val tabByIdProvider: (String) -> BrowserTabState?,
  private val updateTab: (String, (BrowserTabState) -> BrowserTabState) -> Unit,
  private val updateTabsForHost: (String, (BrowserTabState) -> BrowserTabState) -> Unit,
  private val reloadTabById: (String) -> Unit,
  private val loadUrlInActiveEngine: (tabId: String, isIncognito: Boolean, url: String) -> Unit,
  private val pendingSitePermissionPrompt: MutableStateFlow<SitePermissionPromptState?>,
  private val pendingRuntimePermissionRequest: MutableStateFlow<RuntimePermissionRequestState?>,
  private val onShowMessage: (String) -> Unit,
) {
  fun toggleCurrentSiteMediaCompatBypass() {
    val current = activeTabProvider()
    if (current.isSpeedDial || current.url.isBlank()) {
      onShowMessage("Open a website first to toggle Site Media Bypass")
      return
    }
    val host = WebViewTabPool.normalizeHostKey(current.url)
    if (host.isEmpty()) return
    val nextEnabled = !WebViewTabPool.isHostMediaCompatBypassed(current.url)
    WebViewTabPool.setHostMediaCompatBypass(current.url, nextEnabled)
    updateTabsForHost(host) { it.copy(isMediaCompatBypassEnabled = nextEnabled) }
    webViewPool.findWebView(current.id)?.let { wv ->
      wv.clearCache(true)
      wv.reload()
    }
    onShowMessage(
      if (nextEnabled) "Media Compatibility Bypass ON for $host"
      else "Standard optimization restored for $host"
    )
  }

  fun toggleCurrentSiteJs() {
    val current = activeTabProvider()
    if (current.isSpeedDial || current.url.isBlank()) {
      onShowMessage("Open a website first to change site JavaScript setting")
      return
    }
    val host = WebViewTabPool.normalizeHostKey(current.url)
    if (host.isEmpty()) return
    val nextJs = !current.siteJsEnabled
    val persistedJs: Boolean? = if (nextJs) null else false
    updateTabsForHost(host) { it.copy(siteJsEnabled = nextJs) }
    scope.launch {
      repository.saveSiteJsOverride(host, persistedJs)
      reloadTabById(current.id)
    }
    onShowMessage(if (nextJs) "JavaScript enabled for $host" else "JavaScript blocked for $host")
  }

  fun toggleCurrentSiteDesktop() {
    val current = activeTabProvider()
    if (current.isSpeedDial || current.url.isBlank()) {
      onShowMessage("Open a website first to change site Desktop Mode")
      return
    }
    val host = WebViewTabPool.normalizeHostKey(current.url)
    if (host.isEmpty()) return
    val defaultDesktop = settingsProvider().desktopModeEnabled
    val currentlyDesktop = current.siteDesktopOverride ?: defaultDesktop
    val nextDesktop = !currentlyDesktop
    val overrideValue: Boolean? = if (nextDesktop == defaultDesktop) null else nextDesktop
    updateTabsForHost(host) { it.copy(siteDesktopOverride = overrideValue) }
    scope.launch {
      repository.saveSiteDesktopOverride(host, overrideValue)
      reloadTabById(current.id)
    }
    onShowMessage(
      if (nextDesktop) "Desktop view enabled for $host" else "Mobile view enabled for $host"
    )
  }

  fun toggleCurrentSiteAdBlockPause() {
    val current = activeTabProvider()
    if (current.isSpeedDial || current.url.isBlank()) {
      onShowMessage("Open a website first to pause AdBlocker for a site")
      return
    }
    val host = WebViewTabPool.normalizeHostKey(current.url)
    if (host.isEmpty()) return
    val nextPaused = !WebViewTabPool.isHostAdBlockPaused(current.url)
    WebViewTabPool.setHostAdBlockPaused(current.url, nextPaused)
    webViewPool.syncAdBlockerScripts()
    updateTabsForHost(host) { it.copy(isAdBlockPausedForSite = nextPaused) }
    webViewPool.findWebView(current.id)?.let { wv ->
      wv.clearCache(true)
      wv.reload()
    }
    onShowMessage(if (nextPaused) "AdBlocker paused on $host" else "AdBlocker active on $host")
  }

  fun resetCurrentSiteSettings() {
    val current = activeTabProvider()
    if (current.isSpeedDial || current.url.isBlank()) return
    val host = WebViewTabPool.normalizeHostKey(current.url)
    if (host.isEmpty()) return
    WebViewTabPool.setHostMediaCompatBypass(current.url, false)
    WebViewTabPool.setHostAdBlockPaused(current.url, false)
    webViewPool.syncAdBlockerScripts()
    webViewPool.permissionBridge.clearSessionPermissionsForHost(host)
    updateTabsForHost(host) {
      it.copy(
        isMediaCompatBypassEnabled = false,
        isAdBlockPausedForSite = false,
        siteJsEnabled = true,
        siteDesktopOverride = null,
      )
    }
    scope.launch {
      repository.clearSiteSettingsForHost(host)
      repository.clearSitePermissionsForHost(host)
      reloadTabById(current.id)
    }
    onShowMessage("Site settings & permissions reset for $host")
  }

  fun proceedWithInsecureHttp(tabId: String, httpUrl: String) {
    webViewPool.allowInsecureHttpHost(httpUrl)
    updateTab(tabId) {
      it.copy(
        url = httpUrl,
        isSpeedDial = false,
        isLoading = true,
        progress = 10,
        isSecure = false,
        httpsWarning = null,
      )
    }
    val tab = tabByIdProvider(tabId) ?: return
    loadUrlInActiveEngine(tabId, tab.isIncognito, httpUrl)
  }

  fun tryHttpsInstead(tabId: String, httpsUrl: String) {
    updateTab(tabId) {
      it.copy(
        url = httpsUrl,
        isSpeedDial = false,
        isLoading = true,
        progress = 10,
        isSecure = true,
        httpsWarning = null,
      )
    }
    val tab = tabByIdProvider(tabId) ?: return
    loadUrlInActiveEngine(tabId, tab.isIncognito, httpsUrl)
  }

  fun dismissHttpsWarning(tabId: String) {
    updateTab(tabId) { it.copy(httpsWarning = null) }
    val wv = webViewPool.findWebView(tabId)
    if (wv != null && wv.canGoBack()) {
      wv.goBack()
    } else {
      updateTab(tabId) {
        it.copy(isSpeedDial = true, title = "Speed Dial", isLoading = false, progress = 0, httpsWarning = null)
      }
    }
  }

  fun ensureRuntimePermissions(types: Set<SitePermissionType>, onResult: (Boolean) -> Unit) {
    scope.launch(Dispatchers.Main) {
      val missing = mutableListOf<String>()
      if (types.contains(SitePermissionType.CAMERA) &&
        ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) !=
          PackageManager.PERMISSION_GRANTED
      ) {
        missing.add(Manifest.permission.CAMERA)
      }
      if (types.contains(SitePermissionType.MICROPHONE) &&
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
          PackageManager.PERMISSION_GRANTED
      ) {
        missing.add(Manifest.permission.RECORD_AUDIO)
      }
      if (types.contains(SitePermissionType.LOCATION)) {
        val hasFine =
          ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse =
          ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
          missing.add(Manifest.permission.ACCESS_FINE_LOCATION)
          missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
      }
      if (missing.isEmpty()) {
        onResult(true)
      } else {
        pendingRuntimePermissionRequest.value?.onResult?.invoke(false)
        pendingRuntimePermissionRequest.value = RuntimePermissionRequestState(missing, onResult)
      }
    }
  }

  fun enqueueSitePermissionPrompt(
    tabId: String,
    origin: String,
    host: String,
    isIncognito: Boolean,
    requestedTypes: Set<SitePermissionType>,
    onDecision: (granted: Boolean, rememberForSite: Boolean) -> Unit,
  ) {
    scope.launch(Dispatchers.Main) {
      pendingSitePermissionPrompt.value?.onDecision?.invoke(false, false)
      pendingSitePermissionPrompt.value =
        SitePermissionPromptState(
          tabId = tabId,
          origin = origin,
          host = host,
          isIncognito = isIncognito,
          requestedTypes = requestedTypes,
          onDecision = onDecision,
        )
    }
  }

  fun cancelSitePermissionPrompt(tabId: String) {
    scope.launch(Dispatchers.Main) {
      if (pendingSitePermissionPrompt.value?.tabId == tabId) {
        pendingSitePermissionPrompt.value = null
      }
    }
  }

  fun respondToSitePermissionPrompt(granted: Boolean, rememberForSite: Boolean) {
    val prompt = pendingSitePermissionPrompt.value ?: return
    pendingSitePermissionPrompt.value = null
    prompt.onDecision(granted, rememberForSite)
  }

  fun onRuntimePermissionsResult(grantResults: Map<String, Boolean>) {
    val req = pendingRuntimePermissionRequest.value ?: return
    pendingRuntimePermissionRequest.value = null
    val needsLocation =
      req.permissions.contains(Manifest.permission.ACCESS_FINE_LOCATION) ||
        req.permissions.contains(Manifest.permission.ACCESS_COARSE_LOCATION)
    val locationGranted =
      if (needsLocation) {
        grantResults[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
          grantResults[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
          ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
          ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
      } else {
        true
      }
    val otherGranted =
      req.permissions
        .filter {
          it != Manifest.permission.ACCESS_FINE_LOCATION &&
            it != Manifest.permission.ACCESS_COARSE_LOCATION
        }
        .all { perm ->
          grantResults[perm] == true ||
            ContextCompat.checkSelfPermission(app, perm) == PackageManager.PERMISSION_GRANTED
        }
    req.onResult(locationGranted && otherGranted)
  }
}
