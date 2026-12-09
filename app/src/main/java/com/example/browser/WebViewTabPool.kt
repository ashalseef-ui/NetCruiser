package com.example.browser

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.browser.ublock.UBlockEngine
import com.example.browser.webview.NetCruiserServiceWorkerController
import com.example.browser.webview.ServiceWorkerRuntimeAccess
import com.example.browser.webview.TabPermissionBridge
import com.example.browser.webview.TabPoolRuntimeAccess
import com.example.browser.webview.TabWebClientFactory
import com.example.data.BrowserSettings
import com.example.data.DetectedMediaItem
import com.example.data.SiteHostOverride
import com.example.data.SitePermissionEntity
import com.example.data.SitePermissionType
import com.example.data.SiteSettingEntity
import com.example.data.WebContextMenuTarget
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Event callbacks emitted by pooled WebViews back to BrowserViewModel on main/UI state boundaries.
 */
interface TabWebCallbacks {
  fun onPageStarted(tabId: String, url: String)
  fun onPageFinished(tabId: String, url: String, title: String, loadTimeMs: Long, canGoBack: Boolean, canGoForward: Boolean)
  fun onProgressChanged(tabId: String, progress: Int)
  fun onTitleReceived(tabId: String, title: String)
  fun onTrackerBlocked(tabId: String, bytesSaved: Long)
  fun onMediaDetected(tabId: String, items: List<DetectedMediaItem>)
  fun onDownloadRequested(
    url: String,
    userAgent: String,
    contentDisposition: String,
    mimeType: String,
    hasUserGesture: Boolean = false,
    tabId: String = "",
    contentLengthBytes: Long = -1L,
  )
  fun onOpenNewTabRequested(url: String)
  fun onCreatePopupTabRequested(isIncognito: Boolean): String?
  fun onHttpsUpgradeFailed(tabId: String, failedHttpsUrl: String, fallbackHttpUrl: String, reason: String)
  fun onPublicProxyHttpWarning(tabId: String, httpUrl: String)
  fun onEnsureRuntimePermissions(types: Set<SitePermissionType>, onResult: (Boolean) -> Unit)
  fun onSitePermissionRequested(
    tabId: String,
    origin: String,
    host: String,
    isIncognito: Boolean,
    requestedTypes: Set<SitePermissionType>,
    onDecision: (granted: Boolean, rememberForSite: Boolean) -> Unit,
  )
  fun onSitePermissionCanceled(tabId: String)
  fun onPersistSitePermission(host: String, type: SitePermissionType, granted: Boolean)
  fun onShowFullscreenView(view: View, callback: WebChromeClient.CustomViewCallback)
  fun onHideFullscreenView()
  fun onMainFrameNetworkError(tabId: String, errorCode: Int, description: String)
  fun onContextMenuRequested(tabId: String, target: WebContextMenuTarget)
  fun onLoginFormDetected(tabId: String, hasLoginForm: Boolean) {}
}

/**
 * Manages a bounded LRU pool of WebViews across Standard and Private tabs, enforcing
 * MultiProfile cookie isolation, HTTPS-Only upgrades, Kill Switch blocking, per-site
 * permissions/settings, and hardened WebMessageListener media sniffing.
 */
class WebViewTabPool(
  private val context: Context,
  override val speedEngine: NetCruiserSpeedEngine,
  override val mainScope: CoroutineScope,
) : TabPoolRuntimeAccess {
  override val appContext: Context
    get() = context
  private data class AppliedWebSettings(
    val liteModeEnabled: Boolean,
    val darkWebEnabled: Boolean,
    val effectiveDesktopMode: Boolean,
    val effectiveJsEnabled: Boolean,
  )

  private val webViews = LinkedHashMap<String, WebView>(8, 0.75f, true)
  private val savedStateBundles = HashMap<String, Bundle>()
  override val incognitoTabIds = HashSet<String>()
  private val appliedWebSettings = HashMap<String, AppliedWebSettings>()
  private val documentStartScriptHandlers = HashMap<String, ScriptHandler>()
  private val appliedDocScriptSignatures = HashMap<String, String>()
  private val tabMediaBridges = ConcurrentHashMap<String, NetCruiserMediaJsBridge>()
  private val appliedWebMessageOrigins = HashMap<String, String?>()
  private val lastUserGestureTimestamps = ConcurrentHashMap<String, Long>()
  override val pageStartTimestamps = HashMap<String, Long>()
  override val currentUrls = HashMap<String, String>()
  override val currentTitles = HashMap<String, String>()
  override val lastDomTouchTargets = ConcurrentHashMap<String, Pair<Long, WebContextMenuTarget>>()
  override val upgradedFromHttpTabs = ConcurrentHashMap<String, Pair<String, String>>()
  override val httpsOnlyBypassedHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
  override val publicProxyHttpBypassHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
  private val siteHostOverrides = ConcurrentHashMap<String, SiteHostOverride>()
  override val permissionBridge = TabPermissionBridge()
  private var standbyStandardWebView: WebView? = null
  var standbyWebViewsCreatedCount: Int = 0
    private set

  @Volatile override var currentSettings: BrowserSettings = BrowserSettings()
  @Volatile override var isKillSwitchBlocking: Boolean = false
    private set
  override var proxyAuthTargetProvider: (() -> NetCruiserSpeedEngine.ProxyAuthTarget?)? = null
  var proxyCredentialsProvider: (() -> Pair<String, String>?)? = null
  override var isPublicRelayActiveProvider: (() -> Boolean)? = null
  var activePageUrlProvider: (() -> String)? = null
  var serviceWorkerBlockedCallback: ((Long) -> Unit)? = null

  init {
    NetCruiserServiceWorkerController.bindRuntime(
      object : ServiceWorkerRuntimeAccess {
        override fun currentSettings(): BrowserSettings = this@WebViewTabPool.currentSettings
        override fun isKillSwitchBlocking(): Boolean = this@WebViewTabPool.isKillSwitchBlocking
        override fun activePageUrl(): String =
          activePageUrlProvider?.invoke().orEmpty().ifBlank {
            currentUrls.values.lastOrNull().orEmpty()
          }
        override fun onServiceWorkerTrackerBlocked(bytesSaved: Long) {
          serviceWorkerBlockedCallback?.invoke(bytesSaved)
        }
      }
    )
  }

  override fun markUserGesture(tabId: String) {
    lastUserGestureTimestamps[tabId] = System.currentTimeMillis()
  }

  override fun consumeRecentUserGesture(tabId: String, maxAgeMs: Long): Boolean {
    val recordedAt = lastUserGestureTimestamps.remove(tabId) ?: return false
    return System.currentTimeMillis() - recordedAt <= maxAgeMs
  }

  override fun issueBlobDownloadNonce(
    tabId: String,
    hasUserGesture: Boolean,
    suggestedNameHint: String,
    mimeTypeHint: String,
  ): String? =
    tabMediaBridges[tabId]?.issueBlobDownloadNonce(
      hasUserGesture = hasUserGesture,
      suggestedNameHint = suggestedNameHint,
      mimeTypeHint = mimeTypeHint,
    )

  fun updateKillSwitchBlocking(blocked: Boolean) {
    isKillSwitchBlocking = blocked
    mainScope.launch(Dispatchers.Main) {
      val js =
        if (blocked) UBlockEngine.killSwitchBlockScript()
        else UBlockEngine.killSwitchReleaseScript()
      webViews.forEach { (tabId, wv) ->
        if (blocked) {
          runCatching { wv.stopLoading() }
        }
        runCatching { wv.evaluateJavascript(js, null) }
        installOrUpdateDocumentStartScript(tabId, wv, getSiteOverrideForUrl(currentUrls[tabId]))
      }
    }
  }

  private fun resolveAppliedWebSettings(
    settings: BrowserSettings,
    siteOverride: SiteHostOverride?,
  ): AppliedWebSettings =
    AppliedWebSettings(
      liteModeEnabled = settings.liteModeEnabled,
      darkWebEnabled = settings.darkWebEnabled,
      effectiveDesktopMode = siteOverride?.desktopMode ?: settings.desktopModeEnabled,
      effectiveJsEnabled = siteOverride?.jsEnabled ?: true,
    )

  override fun adBlockPausedHostsSnapshot(): Set<String> = adBlockPausedHosts.toSet()

  override fun getSiteOverrideForUrl(urlOrHost: String?): SiteHostOverride? {
    val key = normalizeHostKey(urlOrHost)
    if (key.isEmpty()) return null
    return siteHostOverrides[key]
  }

  fun syncSiteHostOverrides(entities: List<SiteSettingEntity>) {
    siteHostOverrides.clear()
    entities.forEach { entity ->
      if (entity.host.isNotBlank()) {
        siteHostOverrides[entity.host] =
          SiteHostOverride(jsEnabled = entity.jsEnabled, desktopMode = entity.desktopMode)
      }
    }
    refreshSettings(currentSettings)
  }

  fun syncPersistedSitePermissions(entities: List<SitePermissionEntity>) {
    permissionBridge.syncPersistedSitePermissions(entities)
  }

  fun allowInsecureHttpHost(host: String) {
    val clean = normalizeHostKey(host)
    if (clean.isNotEmpty()) {
      httpsOnlyBypassedHosts.add(clean)
      publicProxyHttpBypassHosts.add(clean)
    }
  }

  fun stopAllLoads() {
    mainScope.launch(Dispatchers.Main) {
      webViews.values.forEach { wv -> runCatching { wv.stopLoading() } }
    }
  }

  sealed interface OutgoingNavigationDecision {
    data class LoadUrl(val url: String) : OutgoingNavigationDecision
    data class WarnPublicProxyHttp(val httpUrl: String) : OutgoingNavigationDecision
    data object BlockedByKillSwitch : OutgoingNavigationDecision
  }

  fun resolveOutgoingNavigation(tabId: String, rawUrl: String): OutgoingNavigationDecision {
    if (isKillSwitchBlocking) return OutgoingNavigationDecision.BlockedByKillSwitch
    if (rawUrl.startsWith("http://", ignoreCase = true)) {
      val host = normalizeHostKey(rawUrl)
      if (currentSettings.httpsOnlyEnabled && host.isNotEmpty() && !httpsOnlyBypassedHosts.contains(host)) {
        val upgraded = upgradeHttpToHttps(rawUrl)
        upgradedFromHttpTabs[tabId] = rawUrl to upgraded
        return OutgoingNavigationDecision.LoadUrl(upgraded)
      }
      if (isPublicRelayActiveProvider?.invoke() == true &&
        host.isNotEmpty() &&
        !publicProxyHttpBypassHosts.contains(host)
      ) {
        return OutgoingNavigationDecision.WarnPublicProxyHttp(rawUrl)
      }
    }
    return OutgoingNavigationDecision.LoadUrl(rawUrl)
  }

  override fun applySettingsIfChanged(
    tabId: String,
    webView: WebView,
    isIncognito: Boolean,
    siteOverride: SiteHostOverride?,
  ) {
    val target = resolveAppliedWebSettings(currentSettings, siteOverride)
    if (appliedWebSettings[tabId] != target) {
      speedEngine.configureWebViewSettings(
        webView,
        currentSettings,
        isIncognito = isIncognito,
        siteOverride = siteOverride,
      )
      appliedWebSettings[tabId] = target
    }
  }

  override fun getOrCreateWebView(
    tabId: String,
    isIncognito: Boolean,
    callbacks: TabWebCallbacks,
    fallbackUrl: String?,
  ): WebView {
    webViews[tabId]?.let { existing ->
      val override = getSiteOverrideForUrl(currentUrls[tabId] ?: fallbackUrl)
      applySettingsIfChanged(tabId, existing, isIncognito, override)
      installOrUpdateDocumentStartScript(tabId, existing, override)
      return existing
    }

    if (webViews.size >= MAX_LIVE_WEBVIEWS) {
      evictEldestWebView(excludingTabId = tabId)
    }

    NetCruiserServiceWorkerController.installIfSupported()
    val webView =
      if (!isIncognito && standbyStandardWebView != null) {
        standbyStandardWebView!!.also { standbyStandardWebView = null }
      } else {
        WebView(context).apply {
          layoutParams =
            ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
      }

    if (isIncognito) {
      incognitoTabIds.add(tabId)
      runCatching {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
          WebViewCompat.setProfile(webView, PRIVATE_PROFILE_NAME)
          val profile = ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE_NAME)
          profile.cookieManager.setAcceptCookie(true)
          profile.cookieManager.setAcceptThirdPartyCookies(webView, false)
        } else {
          CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        }
      }.onFailure {
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false) }
      }
    } else {
      runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
      }
    }

    val initialOverride = getSiteOverrideForUrl(fallbackUrl)
    speedEngine.configureWebViewSettings(
      webView,
      currentSettings,
      isIncognito = isIncognito,
      siteOverride = initialOverride,
    )
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      webView.importantForAutofill =
        if (isIncognito) View.IMPORTANT_FOR_AUTOFILL_NO
        else View.IMPORTANT_FOR_AUTOFILL_YES
    }

    attachJsMediaBridge(webView, tabId, callbacks, initialUrl = fallbackUrl)
    TabWebClientFactory.attachTabClients(
      webView = webView,
      tabId = tabId,
      isIncognito = isIncognito,
      runtime = this,
      callbacks = callbacks,
    )

    webViews[tabId] = webView
    appliedWebSettings[tabId] = resolveAppliedWebSettings(currentSettings, initialOverride)
    installOrUpdateDocumentStartScript(tabId, webView, initialOverride)

    val savedBundle = savedStateBundles.remove(tabId)
    val restored = if (savedBundle != null) webView.restoreState(savedBundle) != null else false
    if (!restored && !fallbackUrl.isNullOrBlank()) {
      syncWebMessageListenerOrigin(tabId, webView, fallbackUrl)
      webView.loadUrl(fallbackUrl)
    } else {
      syncWebMessageListenerOrigin(tabId, webView, webView.url ?: fallbackUrl)
    }
    return webView
  }

  private fun attachJsMediaBridge(
    webView: WebView,
    tabId: String,
    callbacks: TabWebCallbacks,
    initialUrl: String? = null,
  ) {
    val jsBridge =
      NetCruiserMediaJsBridge(
        onDetected = { items -> mainScope.launch(Dispatchers.Main) { callbacks.onMediaDetected(tabId, items) } },
        currentPageUrlProvider = { currentUrls[tabId].orEmpty() },
        onBlobDownloaded = { dataUrl, suggestedName, mimeType, hasUserGesture ->
          mainScope.launch(Dispatchers.Main) {
            val disposition =
              when {
                suggestedName.isBlank() -> ""
                suggestedName.contains("filename", ignoreCase = true) -> suggestedName
                else -> "attachment; filename=\"$suggestedName\""
              }
            callbacks.onDownloadRequested(
              url = dataUrl,
              userAgent = "",
              contentDisposition = disposition,
              mimeType = mimeType,
              hasUserGesture = hasUserGesture,
              tabId = tabId,
            )
          }
        },
        onTouchTarget = { linkUrl, linkText, imageUrl, mediaUrl, mediaTitle ->
          lastDomTouchTargets[tabId] =
            System.currentTimeMillis() to
              WebContextMenuTarget(
                pageUrl = currentUrls[tabId].orEmpty(),
                linkUrl = linkUrl,
                linkText = linkText,
                imageUrl = imageUrl,
                mediaUrl = mediaUrl,
                mediaTitle = mediaTitle,
              )
        },
        onLoginFormDetected = { hasLogin ->
          mainScope.launch(Dispatchers.Main) { callbacks.onLoginFormDetected(tabId, hasLogin) }
        },
      )
    tabMediaBridges[tabId] = jsBridge

    val webMessageSupported =
      runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)
    if (webMessageSupported) {
      syncWebMessageListenerOrigin(tabId, webView, initialUrl)
    } else {
      webView.addJavascriptInterface(jsBridge, WEB_BRIDGE_JS_NAME)
    }
  }

  fun syncWebMessageListenerOrigin(tabId: String, url: String?) {
    val wv = webViews[tabId] ?: return
    syncWebMessageListenerOrigin(tabId, wv, url)
  }

  override fun syncWebMessageListenerOrigin(tabId: String, webView: WebView, url: String?) {
    val supported =
      runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)
    if (!supported) return
    val jsBridge = tabMediaBridges[tabId] ?: return
    val targetOriginRule = resolveTopFrameOriginRule(url)
    if (appliedWebMessageOrigins.containsKey(tabId) && appliedWebMessageOrigins[tabId] == targetOriginRule) {
      return
    }
    appliedWebMessageOrigins[tabId] = targetOriginRule
    runCatching { WebViewCompat.removeWebMessageListener(webView, WEB_MESSAGE_CHANNEL_NAME) }
    if (targetOriginRule == null) return

    runCatching {
      WebViewCompat.addWebMessageListener(
        webView,
        WEB_MESSAGE_CHANNEL_NAME,
        setOf(targetOriginRule),
      ) { view, message, sourceOrigin, isMainFrame, _ ->
        if (!isMainFrame) return@addWebMessageListener
        val expectedOrigin =
          resolveTopFrameOriginRule(view.url?.takeIf { it.isNotBlank() } ?: currentUrls[tabId])
            ?: return@addWebMessageListener
        val actualOrigin = resolveTopFrameOriginRule(sourceOrigin.toString()) ?: return@addWebMessageListener
        if (actualOrigin != expectedOrigin) return@addWebMessageListener
        val payload = message.data ?: return@addWebMessageListener
        jsBridge.handleWebMessage(payload)
      }
    }
  }

  override fun installOrUpdateDocumentStartScript(
    tabId: String,
    webView: WebView,
    siteOverride: SiteHostOverride?,
  ) {
    val docStartSupported =
      runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)
    if (!docStartSupported) return
    val jsAllowed = siteOverride?.jsEnabled ?: true
    val ublockActive = jsAllowed && currentSettings.ublockEnabled
    val killSwitchActive = isKillSwitchBlocking
    val pausedSnapshot = adBlockPausedHosts.toSet()
    val customRuleCount = UBlockEngine.getStats().customRules
    val activeSolSignature =
      UBlockEngine.activeSolutionsSnapshot().map { it.id }.sorted().joinToString(",")
    val signature =
      "$killSwitchActive|$ublockActive|$activeSolSignature|$customRuleCount|${pausedSnapshot.sorted().joinToString(",")}"
    if (appliedDocScriptSignatures[tabId] == signature) return

    runCatching { documentStartScriptHandlers.remove(tabId)?.remove() }
    appliedDocScriptSignatures[tabId] = signature

    val adBlockScript =
      UBlockEngine.documentStartScript(
        enabled = ublockActive,
        pausedHosts = pausedSnapshot,
      )
    val script =
      buildString {
        if (killSwitchActive) {
          append(UBlockEngine.killSwitchBlockScript())
          append('\n')
        }
        if (!adBlockScript.isNullOrBlank()) {
          append(adBlockScript)
        }
      }.takeIf { it.isNotBlank() } ?: return

    runCatching {
      val handler = WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
      documentStartScriptHandlers[tabId] = handler
    }
  }

  fun syncAdBlockerScripts() {
    webViews.forEach { (tabId, wv) ->
      installOrUpdateDocumentStartScript(tabId, wv, getSiteOverrideForUrl(currentUrls[tabId]))
    }
  }

  fun prewarmSingleStandbyWebView(): Boolean {
    if (isKillSwitchBlocking || standbyStandardWebView != null || webViews.isNotEmpty()) {
      return false
    }
    return runCatching {
      runCatching { NetCruiserServiceWorkerController.installIfSupported() }
      val wv = WebView(context)
      wv.layoutParams =
        ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        )
      runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
      }
      runCatching {
        speedEngine.configureWebViewSettings(
          wv,
          currentSettings,
          isIncognito = false,
          siteOverride = null,
        )
      }
      standbyStandardWebView = wv
      standbyWebViewsCreatedCount++
      true
    }.getOrDefault(false)
  }

  private fun destroyStandbyWebView() {
    val wv = standbyStandardWebView ?: return
    standbyStandardWebView = null
    runCatching {
      (wv.parent as? ViewGroup)?.removeView(wv)
      wv.stopLoading()
      speedEngine.wipeEphemeralCacheAndStorage(wv, wipeGlobalProfileStorage = false)
      wv.removeAllViews()
      wv.destroy()
    }
  }

  @androidx.annotation.OptIn(markerClass = [WebViewCompat.ExperimentalSaveState::class])
  private fun evictEldestWebView(excludingTabId: String) {
    val eldestEntry = webViews.entries.firstOrNull { it.key != excludingTabId } ?: return
    val evictId = eldestEntry.key
    val wv = webViews.remove(evictId) ?: return
    val stateBundle = Bundle()
    val saved =
      if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.SAVE_STATE) }.getOrDefault(false)) {
        runCatching { WebViewCompat.saveState(wv, stateBundle, MAX_SAVED_STATE_BYTES, false) }.isSuccess
      } else {
        wv.saveState(stateBundle) != null
      }
    if (saved && !stateBundle.isEmpty) {
      savedStateBundles[evictId] = stateBundle
    }
    if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)) {
      runCatching { documentStartScriptHandlers.remove(evictId)?.remove() }
    } else {
      documentStartScriptHandlers.remove(evictId)
    }
    if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)) {
      runCatching { WebViewCompat.removeWebMessageListener(wv, WEB_MESSAGE_CHANNEL_NAME) }
    }
    appliedWebMessageOrigins.remove(evictId)
    tabMediaBridges.remove(evictId)?.clearPendingBlobNonces()
    lastUserGestureTimestamps.remove(evictId)
    appliedDocScriptSignatures.remove(evictId)
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.stopLoading()
    speedEngine.wipeEphemeralCacheAndStorage(wv, wipeGlobalProfileStorage = false)
    wv.removeAllViews()
    wv.destroy()
    appliedWebSettings.remove(evictId)
    pageStartTimestamps.remove(evictId)
  }

  fun findWebView(tabId: String): WebView? = webViews[tabId]

  fun requestAutofill(tabId: String): Boolean {
    val webView = webViews[tabId] ?: return false
    webView.requestFocus()
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      val manager = context.getSystemService(android.view.autofill.AutofillManager::class.java)
      if (manager != null && manager.isEnabled) {
        manager.requestAutofill(webView)
        return true
      }
    }
    return false
  }

  fun triggerMediaScan(tabId: String) {
    webViews[tabId]?.evaluateJavascript(MediaSniffer.domSnifferScript, null)
  }

  fun refreshSettings(settings: BrowserSettings) {
    currentSettings = settings
    speedEngine.dataSaverEnabled = settings.liteModeEnabled
    webViews.forEach { (tabId, wv) ->
      val override = getSiteOverrideForUrl(currentUrls[tabId])
      applySettingsIfChanged(tabId, wv, tabId in incognitoTabIds, override)
      installOrUpdateDocumentStartScript(tabId, wv, override)
    }
  }

  private fun wipePrivateProfileStorage() {
    runCatching {
      if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        val profile = ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE_NAME)
        profile.cookieManager.removeAllCookies(null)
        profile.cookieManager.removeSessionCookies(null)
        profile.cookieManager.flush()
        profile.webStorage.deleteAllData()
      }
    }
  }

  fun wipeAllCacheAndCookies() {
    savedStateBundles.clear()
    mediaCompatBypassHosts.clear()
    adBlockPausedHosts.clear()
    httpsOnlyBypassedHosts.clear()
    publicProxyHttpBypassHosts.clear()
    permissionBridge.clearAllSessionPermissions()
    upgradedFromHttpTabs.clear()
    syncAdBlockerScripts()
    webViews.values.forEach { speedEngine.wipeEphemeralCacheAndStorage(it, wipeGlobalProfileStorage = false) }
    standbyStandardWebView?.let { speedEngine.wipeEphemeralCacheAndStorage(it, wipeGlobalProfileStorage = false) }
    wipePrivateProfileStorage()
    speedEngine.wipeEphemeralCacheAndStorage(null, wipeGlobalProfileStorage = true)
  }

  fun destroyTab(tabId: String) {
    savedStateBundles.remove(tabId)
    val wasIncognito = incognitoTabIds.remove(tabId)
    if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)) {
      runCatching { documentStartScriptHandlers.remove(tabId)?.remove() }
    } else {
      documentStartScriptHandlers.remove(tabId)
    }
    appliedDocScriptSignatures.remove(tabId)
    appliedWebMessageOrigins.remove(tabId)
    tabMediaBridges.remove(tabId)?.clearPendingBlobNonces()
    lastUserGestureTimestamps.remove(tabId)
    webViews.remove(tabId)?.let { wv ->
      if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)) {
        runCatching { WebViewCompat.removeWebMessageListener(wv, WEB_MESSAGE_CHANNEL_NAME) }
      }
      (wv.parent as? ViewGroup)?.removeView(wv)
      wv.stopLoading()
      speedEngine.wipeEphemeralCacheAndStorage(wv, wipeGlobalProfileStorage = false)
      wv.removeAllViews()
      wv.destroy()
    }
    if (wasIncognito && incognitoTabIds.isEmpty()) {
      wipePrivateProfileStorage()
    }
    appliedWebSettings.remove(tabId)
    pageStartTimestamps.remove(tabId)
    currentUrls.remove(tabId)
    currentTitles.remove(tabId)
    lastDomTouchTargets.remove(tabId)
    upgradedFromHttpTabs.remove(tabId)
    permissionBridge.clearSessionPermissionsForTab(tabId)
  }

  fun destroyAllTabs() {
    destroyStandbyWebView()
    val ids = webViews.keys.toList()
    ids.forEach { destroyTab(it) }
    savedStateBundles.clear()
    incognitoTabIds.clear()
    mediaCompatBypassHosts.clear()
    adBlockPausedHosts.clear()
    documentStartScriptHandlers.clear()
    appliedDocScriptSignatures.clear()
    appliedWebMessageOrigins.clear()
    tabMediaBridges.clear()
    lastUserGestureTimestamps.clear()
    wipeAllCacheAndCookies()
    appliedWebSettings.clear()
    pageStartTimestamps.clear()
    currentUrls.clear()
    currentTitles.clear()
    lastDomTouchTargets.clear()
  }

  companion object {
    const val MAX_LIVE_WEBVIEWS = 5
    const val PRIVATE_PROFILE_NAME = "netcruiser_private"
    const val MAX_SAVED_STATE_BYTES = 256 * 1024
    const val MAX_BLOB_DOWNLOAD_BYTES = 5 * 1024 * 1024
    const val MAX_USER_GESTURE_AGE_MS = 4_000L
    const val WEB_MESSAGE_CHANNEL_NAME = "NetCruiserMediaChannel"
    const val WEB_BRIDGE_JS_NAME = "NetCruiserMediaBridge"

    fun resolveTopFrameOriginRule(url: String?): String? {
      if (url.isNullOrBlank()) return null
      val parsed = runCatching { URI(url.trim()) }.getOrNull() ?: return null
      val scheme = parsed.scheme?.lowercase(Locale.US) ?: return null
      if (scheme != "http" && scheme != "https") return null
      val rawHost = parsed.host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
      val host =
        if (rawHost.contains(':') && !rawHost.startsWith("[")) {
          "[$rawHost]"
        } else {
          rawHost
        }
      val port = parsed.port
      val defaultPort = if (scheme == "https") 443 else 80
      return if (port > 0 && port != defaultPort) {
        "$scheme://$host:$port"
      } else {
        "$scheme://$host"
      }
    }

    private val mediaCompatBypassHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val adBlockPausedHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun normalizeHostKey(urlOrHost: String?): String =
      WebContextTargetResolver.normalizeHostKey(urlOrHost)

    fun setHostMediaCompatBypass(urlOrHost: String?, enabled: Boolean) {
      val key = normalizeHostKey(urlOrHost)
      if (key.isEmpty()) return
      if (enabled) mediaCompatBypassHosts.add(key) else mediaCompatBypassHosts.remove(key)
    }

    fun isHostMediaCompatBypassed(urlOrHost: String?): Boolean {
      val key = normalizeHostKey(urlOrHost)
      if (key.isEmpty()) return false
      return mediaCompatBypassHosts.contains(key)
    }

    fun getMediaCompatBypassedHosts(): Set<String> = mediaCompatBypassHosts.toSet()

    fun setHostAdBlockPaused(urlOrHost: String?, paused: Boolean) {
      val key = normalizeHostKey(urlOrHost)
      if (key.isEmpty()) return
      if (paused) adBlockPausedHosts.add(key) else adBlockPausedHosts.remove(key)
    }

    fun isHostAdBlockPaused(urlOrHost: String?): Boolean {
      val key = normalizeHostKey(urlOrHost)
      if (key.isEmpty()) return false
      return adBlockPausedHosts.contains(key)
    }

    fun upgradeHttpToHttps(url: String): String =
      WebContextTargetResolver.upgradeHttpToHttps(url)

    fun clearMediaCompatBypassHosts() {
      mediaCompatBypassHosts.clear()
    }

    fun clearAdBlockPausedHosts() {
      adBlockPausedHosts.clear()
    }

    fun shouldProvideProxyCredentials(challengeHost: String?, activeProxyHost: String?): Boolean =
      WebContextTargetResolver.shouldProvideProxyCredentials(challengeHost, activeProxyHost)

    fun resolveContextTarget(
      pageUrl: String,
      hitType: Int,
      hitExtra: String?,
      domTarget: WebContextMenuTarget?,
    ): WebContextMenuTarget? =
      WebContextTargetResolver.resolveContextTarget(pageUrl, hitType, hitExtra, domTarget)
  }
}
