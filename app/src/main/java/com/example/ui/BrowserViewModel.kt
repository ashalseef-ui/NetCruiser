package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.webkit.WebChromeClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NetCruiserApp
import com.example.browser.DeviceTraceCleaner
import com.example.browser.FaviconCache
import com.example.browser.MediaSniffer
import com.example.browser.MediaSnifferCoordinator
import com.example.browser.NetCruiserSpeedEngine
import com.example.browser.TabWebCallbacks
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.AdBlockLevel
import com.example.browser.ublock.FilterListUpdateWorker
import com.example.browser.ublock.FilterListUpdater
import com.example.browser.ublock.FilterUpdateResult
import com.example.browser.ublock.UBlockEngine
import com.example.data.AppThemeMode
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.DetectedMediaItem
import com.example.data.DownloadItemEntity
import com.example.data.MediaKind
import com.example.data.SearchEngine
import com.example.data.WebContextMenuTarget
import com.example.media.MediaDownloader
import com.example.media.MediaPlaybackManager
import com.example.media.MediaPlayerUiState
import com.example.media.NetCruiserMediaService
import com.example.ui.viewmodel.BrowserTabWebCallbacks
import com.example.ui.viewmodel.MediaPlaybackActions
import com.example.ui.viewmodel.MediaSniffAndDownloadActions
import com.example.ui.viewmodel.SiteControlActions
import com.example.ui.viewmodel.AutofillActions
import com.example.ui.viewmodel.TabNavigationActions
import com.example.vpn.ProxyProtocolFilter
import com.example.vpn.PublicRelayNode
import com.example.vpn.VpnProxyCoordinator
import com.example.vpn.VpnTunnelState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Primary MVVM state holder coordinating browser tabs, WebView pool lifecycle,
 * per-site security/render overrides, Media3 playback/downloads, and VPN/proxy tunnels.
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

  private val app = application as NetCruiserApp
  private val repository = app.repository
  val speedEngine = app.speedEngine

  val webViewPool = WebViewTabPool(application, speedEngine, viewModelScope)
  val mediaManager = MediaPlaybackManager(application, viewModelScope)
  private val mediaDownloader =
    MediaDownloader(
      context = application,
      okHttpClient = speedEngine.okHttpClient,
      repository = repository,
      scope = viewModelScope,
      isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking },
    )

  private val initialTab = BrowserTabState(title = "Speed Dial", isSpeedDial = true)
  private val _tabs = MutableStateFlow(listOf(initialTab))
  val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

  private val _activeTabId = MutableStateFlow(initialTab.id)
  val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

  val activeTab: StateFlow<BrowserTabState> =
    combine(_tabs, _activeTabId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.first()
      }
      .stateIn(viewModelScope, SharingStarted.Eagerly, initialTab)

  val settings: StateFlow<BrowserSettings> =
    repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BrowserSettings())

  val bookmarks: StateFlow<List<BookmarkEntity>> =
    repository.allBookmarks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val speedDialItems: StateFlow<List<BookmarkEntity>> =
    repository.speedDialBookmarks.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      emptyList(),
    )

  val downloads: StateFlow<List<DownloadItemEntity>> =
    repository.downloads.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  @Suppress("OPT_IN_USAGE")
  val isActivePageBookmarked: StateFlow<Boolean> =
    activeTab
      .flatMapLatest { tab ->
        if (tab.url.isBlank() || tab.isSpeedDial) flowOf(false)
        else repository.observeIsBookmarked(tab.url)
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

  private val _activeSheet = MutableStateFlow(BrowserSheet.NONE)
  val activeSheet: StateFlow<BrowserSheet> = _activeSheet.asStateFlow()

  private val _mediaHubInitialTab = MutableStateFlow(0)
  val mediaHubInitialTab: StateFlow<Int> = _mediaHubInitialTab.asStateFlow()

  private val _findInPageVisible = MutableStateFlow(false)
  val findInPageVisible: StateFlow<Boolean> = _findInPageVisible.asStateFlow()

  private val _fullscreenCustomView =
    MutableStateFlow<Pair<View, WebChromeClient.CustomViewCallback>?>(null)
  val fullscreenCustomView: StateFlow<Pair<View, WebChromeClient.CustomViewCallback>?> =
    _fullscreenCustomView.asStateFlow()

  private val _isBrowserFullscreen = MutableStateFlow(false)
  val isBrowserFullscreen: StateFlow<Boolean> = _isBrowserFullscreen.asStateFlow()

  private val _contextMenuTarget = MutableStateFlow<WebContextMenuTarget?>(null)
  val contextMenuTarget: StateFlow<WebContextMenuTarget?> = _contextMenuTarget.asStateFlow()

  private val _toastMessage = MutableStateFlow<String?>(null)
  val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

  private val _pendingSitePermissionPrompt = MutableStateFlow<SitePermissionPromptState?>(null)
  val pendingSitePermissionPrompt: StateFlow<SitePermissionPromptState?> =
    _pendingSitePermissionPrompt.asStateFlow()

  private val _pendingRuntimePermissionRequest =
    MutableStateFlow<RuntimePermissionRequestState?>(null)
  val pendingRuntimePermissionRequest: StateFlow<RuntimePermissionRequestState?> =
    _pendingRuntimePermissionRequest.asStateFlow()

  private val _pendingWebDownloadPrompt = MutableStateFlow<PendingWebDownloadPrompt?>(null)
  val pendingWebDownloadPrompt: StateFlow<PendingWebDownloadPrompt?> =
    _pendingWebDownloadPrompt.asStateFlow()

  val mediaPlayerState: StateFlow<MediaPlayerUiState> = mediaManager.uiState

  private val vpnCoordinator =
    VpnProxyCoordinator(
      app = app,
      repository = repository,
      speedEngine = speedEngine,
      scope = viewModelScope,
      settingsFlow = settings,
      activeTabProvider = { activeTab.value },
      onReloadActiveTab = { navActions.reloadTabById(activeTab.value.id) },
      onStopAllWebViewLoads = { webViewPool.stopAllLoads() },
      onKillSwitchBlockingChanged = { blocked ->
        speedEngine.updateKillSwitchBlocking(blocked)
        webViewPool.updateKillSwitchBlocking(blocked)
      },
      onShowMessage = ::showMessage,
    )
  val vpnState: StateFlow<VpnTunnelState> = vpnCoordinator.vpnState

  private val mediaSnifferCoordinator =
    MediaSnifferCoordinator(
      speedEngine = speedEngine,
      scope = viewModelScope,
      tabProvider = { tabId -> _tabs.value.firstOrNull { it.id == tabId } },
      updateTab = ::updateTab,
      onShowMessage = ::showMessage,
      settingsProvider = { settings.value },
    )

  private val _sessionDataUsedBytes = MutableStateFlow(0L)
  val sessionDataUsedBytes: StateFlow<Long> = _sessionDataUsedBytes.asStateFlow()

  private val _hasSystemAutofill = MutableStateFlow(false)
  val hasSystemAutofill: StateFlow<Boolean> = _hasSystemAutofill.asStateFlow()

  private val _isUpdatingFilterLists = MutableStateFlow(false)
  val isUpdatingFilterLists: StateFlow<Boolean> = _isUpdatingFilterLists.asStateFlow()

  private val postFirstFrameStarted = AtomicBoolean(false)
  val hasRunPostFirstFrameStartup: Boolean
    get() = postFirstFrameStarted.get()
  private var omniboxPrefetchJob: Job? = null

  private val playbackActions =
    MediaPlaybackActions(
      app = app,
      mediaManager = mediaManager,
      mediaDownloader = mediaDownloader,
      onClearContextMenu = { _contextMenuTarget.value = null },
      onCloseSheet = ::closeSheet,
      onShowMessage = ::showMessage,
    )

  private val mediaActions =
    MediaSniffAndDownloadActions(
      scope = viewModelScope,
      repository = repository,
      webViewPool = webViewPool,
      mediaManager = mediaManager,
      mediaDownloader = mediaDownloader,
      mediaSnifferCoordinator = mediaSnifferCoordinator,
      activeTabProvider = { activeTab.value },
      isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking },
      onCloseSheet = ::closeSheet,
      onShowMessage = ::showMessage,
    )

  private val navActions =
    TabNavigationActions(
      speedEngine = speedEngine,
      webViewPool = webViewPool,
      mediaSnifferCoordinator = mediaSnifferCoordinator,
      tabWebCallbacksProvider = { tabWebCallbacks },
      tabs = _tabs,
      activeTabId = _activeTabId,
      activeSheet = _activeSheet,
      isBrowserFullscreen = _isBrowserFullscreen,
      activeTabProvider = { activeTab.value },
      settingsProvider = { settings.value },
      updateTab = ::updateTab,
      onShowMessage = ::showMessage,
    )

  private val siteControlActions =
    SiteControlActions(
      app = app,
      scope = viewModelScope,
      repository = repository,
      webViewPool = webViewPool,
      settingsProvider = { settings.value },
      activeTabProvider = { activeTab.value },
      tabByIdProvider = { tabId -> _tabs.value.firstOrNull { it.id == tabId } },
      updateTab = ::updateTab,
      updateTabsForHost = ::updateTabsForHost,
      reloadTabById = navActions::reloadTabById,
      loadUrlInActiveEngine = navActions::loadUrlInActiveEngine,
      pendingSitePermissionPrompt = _pendingSitePermissionPrompt,
      pendingRuntimePermissionRequest = _pendingRuntimePermissionRequest,
      onShowMessage = ::showMessage,
    )

  private val autofillActions =
    AutofillActions(
      app = app,
      webViewPool = webViewPool,
      hasSystemAutofill = _hasSystemAutofill,
      activeTabProvider = { activeTab.value },
      onCloseSheet = ::closeSheet,
      onShowMessage = ::showMessage,
    )

  val tabWebCallbacks: TabWebCallbacks =
    BrowserTabWebCallbacks(
      scope = viewModelScope,
      repository = repository,
      webViewPool = webViewPool,
      mediaSnifferCoordinator = mediaSnifferCoordinator,
      vpnCoordinator = vpnCoordinator,
      siteControlActions = siteControlActions,
      activeTabProvider = { activeTab.value },
      updateTab = ::updateTab,
      onNewTabRequested = { isIncognito, url -> newTab(isIncognito = isIncognito, initialUrl = url) },
      onCreatePopupTab = navActions::createPopupTab,
      onDownloadRequestedFromWeb = { url, mimeType, contentDisposition, hasUserGesture, sourceTabId, contentLengthBytes ->
        handleWebDownloadRequest(
          url = url,
          mimeType = mimeType,
          contentDisposition = contentDisposition,
          hasUserGesture = hasUserGesture,
          sourceTabId = sourceTabId,
          contentLengthBytes = contentLengthBytes,
        )
      },
      onFullscreenViewChanged = { _fullscreenCustomView.value = it },
      onClearFullscreenView = ::exitHtmlFullscreen,
      onContextMenuRequestedForActiveTab = { _contextMenuTarget.value = it },
    )

  init {
    webViewPool.proxyAuthTargetProvider = { speedEngine.getActiveProxyAuthTarget() }
    webViewPool.proxyCredentialsProvider = { speedEngine.getActiveProxyCredentials() }
    webViewPool.isPublicRelayActiveProvider = { vpnState.value.activeRelay?.isPublicFreeRelay == true }
    webViewPool.activePageUrlProvider = { activeTab.value.url }
    webViewPool.serviceWorkerBlockedCallback = { bytesSaved ->
      viewModelScope.launch(Dispatchers.Main) {
        val currentTab = activeTab.value
        if (!currentTab.isSpeedDial) {
          tabWebCallbacks.onTrackerBlocked(currentTab.id, bytesSaved)
        } else {
          scopeRecordSwTelemetry(bytesSaved)
        }
      }
    }
    // Safety fallback if invoked headlessly without a Compose frame callback.
    viewModelScope.launch {
      delay(1500L)
      onFirstFrameRendered()
    }
  }

  /**
   * Executes non-essential cold-start work strictly after Frame 1 has been drawn:
   * uBlock index loading/compilation, WorkManager filter updates, favicon disk indexing,
   * WireGuard/relay startup, Room session hygiene, MediaSession binding, and single standby WebView prewarm.
   */
  fun onFirstFrameRendered() {
    if (!postFirstFrameStarted.compareAndSet(false, true)) return

    UBlockEngine.warmUpAsync(app)
    FilterListUpdateWorker.schedulePeriodic(app)
    FaviconCache.warmUpIndexAsync(app, viewModelScope)
    refreshAutofillStates()
    mediaManager.connect()

    runCatching {
      Looper.myQueue().addIdleHandler {
        if (_tabs.value.all { it.isSpeedDial }) {
          webViewPool.prewarmSingleStandbyWebView()
        }
        false
      }
    }

    val baselineUidBytes = readAppUidTotalBytes()
    viewModelScope.launch {
      while (isActive) {
        val currentUidBytes = readAppUidTotalBytes()
        val trafficDelta =
          if (baselineUidBytes != null && currentUidBytes != null) {
            (currentUidBytes - baselineUidBytes).coerceAtLeast(0L)
          } else {
            0L
          }
        val dlBytes = downloads.value.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
        _sessionDataUsedBytes.value = maxOf(trafficDelta, dlBytes)
        delay(2500L)
      }
    }

    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        repository.initializeCleanSession()
        repository.preferences.ensureStartupVpnOffDefault()
        mediaDownloader.recoverInterruptedDownloads()
      }
      val initialSettings = repository.settings.first()
      speedEngine.dataSaverEnabled = initialSettings.liteModeEnabled
      vpnCoordinator.initializeOnStartup(initialSettings)
      delay(300L)
      if (_tabs.value.all { it.isSpeedDial }) {
        webViewPool.wipeAllCacheAndCookies()
      }
    }

    viewModelScope.launch {
      var lastAdBlockConfig: Pair<AdBlockLevel, String>? = null
      settings.collect { currentSettings ->
        val configKey = Pair(currentSettings.adBlockLevel, currentSettings.ublockCustomFilters)
        if (lastAdBlockConfig != configKey) {
          lastAdBlockConfig = configKey
          withContext(Dispatchers.IO) {
            UBlockEngine.updateProtectionLevel(
              level = currentSettings.adBlockLevel,
              rawCustomRules = currentSettings.ublockCustomFilters,
            )
          }
          webViewPool.syncAdBlockerScripts()
        }
        webViewPool.refreshSettings(currentSettings)
        vpnCoordinator.syncSavedConfigs(currentSettings)
      }
    }

    viewModelScope.launch {
      repository.sitePermissions.collect { entities -> webViewPool.syncPersistedSitePermissions(entities) }
    }

    viewModelScope.launch {
      repository.siteSettings.collect { entities ->
        webViewPool.syncSiteHostOverrides(entities)
        val overridesByHost = entities.associateBy { it.host }
        _tabs.update { list ->
          list.map { tab ->
            if (tab.isSpeedDial || tab.url.isBlank()) {
              tab
            } else {
              val host = WebViewTabPool.normalizeHostKey(tab.url)
              val override = overridesByHost[host]
              tab.copy(
                siteJsEnabled = override?.jsEnabled ?: true,
                siteDesktopOverride = override?.desktopMode,
              )
            }
          }
        }
      }
    }
  }

  // ---- Delegated Tab Navigation & Lifecycle ----
  fun navigate(rawInput: String, overrideEngine: SearchEngine? = null) = navActions.navigate(rawInput, overrideEngine)
  fun hardReloadActiveTab() = navActions.hardReloadActiveTab()

  fun onOmniboxQueryChanged(query: String) {
    omniboxPrefetchJob?.cancel()
    val trimmed = query.trim()
    if (trimmed.length < 2) return
    omniboxPrefetchJob =
      viewModelScope.launch {
        delay(150L)
        val topTarget =
          resolveTopOmniboxPrewarmUrl(
            query = trimmed,
            bookmarks = bookmarks.value,
            speedDialItems = speedDialItems.value,
            searchEngine = settings.value.searchEngine,
          )
        if (!topTarget.isNullOrBlank()) {
          speedEngine.prewarmOrigin(topTarget)
        }
      }
  }
  fun goBack(): Boolean = navActions.goBack()
  fun goForward() = navActions.goForward()
  fun reloadOrStop() = navActions.reloadOrStop()
  fun goHome() = navActions.goHome()
  fun newTab(isIncognito: Boolean = false, initialUrl: String = "") = navActions.newTab(isIncognito, initialUrl)
  fun switchToNextTab() = navActions.switchToNextTab()
  fun switchToPreviousTab() = navActions.switchToPreviousTab()
  fun selectTab(tabId: String) = navActions.selectTab(tabId)
  fun closeTab(tabId: String) = navActions.closeTab(tabId)
  fun closeAllTabs() = navActions.closeAllTabs()

  fun openSheet(sheet: BrowserSheet) { _activeSheet.value = sheet }
  fun openMediaHub(tabIndex: Int = 0) {
    _mediaHubInitialTab.value = tabIndex
    _activeSheet.value = BrowserSheet.MEDIA_HUB
  }
  fun closeSheet() { _activeSheet.value = BrowserSheet.NONE }

  fun toggleFindInPage(show: Boolean? = null) {
    val next = show ?: !_findInPageVisible.value
    _findInPageVisible.value = next
    if (!next) webViewPool.findWebView(activeTab.value.id)?.clearMatches()
  }

  fun findInPage(query: String, forward: Boolean = true) {
    val wv = webViewPool.findWebView(activeTab.value.id) ?: return
    if (query.isBlank()) {
      wv.clearMatches()
    } else {
      wv.findAllAsync(query)
      wv.findNext(forward)
    }
  }

  fun exitHtmlFullscreen() {
    _fullscreenCustomView.value?.second?.onCustomViewHidden()
    _fullscreenCustomView.value = null
  }

  fun toggleBrowserFullscreen(enabled: Boolean? = null) {
    val next = enabled ?: !_isBrowserFullscreen.value
    _isBrowserFullscreen.value = next
    _activeSheet.value = BrowserSheet.NONE
  }

  fun showContextMenu(target: WebContextMenuTarget) { _contextMenuTarget.value = target }
  fun dismissContextMenu() { _contextMenuTarget.value = null }

  fun toggleBookmark() {
    val tab = activeTab.value
    if (tab.url.isBlank() || tab.isSpeedDial) return
    val currentlyBookmarked = isActivePageBookmarked.value
    viewModelScope.launch {
      repository.toggleBookmark(tab.url, tab.title, currentlyBookmarked)
      showMessage(if (currentlyBookmarked) "Bookmark removed" else "Saved to Bookmarks")
    }
  }

  fun addSpeedDial(url: String, title: String) {
    val normalized =
      NetCruiserSpeedEngine.normalizeInputToUrl(url, settings.value.searchEngine, forceUrlOnly = true)
        ?: return
    viewModelScope.launch {
      repository.addSpeedDial(normalized, title.ifBlank { normalized })
      _activeSheet.value = BrowserSheet.NONE
      showMessage("Pinned to Start Page")
    }
  }

  fun pinActivePageToStart() {
    val tab = activeTab.value
    if (tab.isSpeedDial || tab.url.isBlank()) {
      openSheet(BrowserSheet.ADD_SPEED_DIAL)
      return
    }
    addSpeedDial(tab.url, tab.title)
  }

  fun deleteBookmark(id: Long) { viewModelScope.launch { repository.deleteBookmark(id) } }

  fun wipeSessionCacheAndCookies() {
    webViewPool.wipeAllCacheAndCookies()
    DeviceTraceCleaner.wipeWebViewTraces(app)
    WebViewTabPool.clearMediaCompatBypassHosts()
    WebViewTabPool.clearAdBlockPausedHosts()
    webViewPool.syncAdBlockerScripts()
    MediaSniffer.clearPlaybackContexts()
    _tabs.update { list ->
      list.map {
        it.copy(
          isMediaCompatBypassEnabled = false,
          isAdBlockPausedForSite = false,
          httpsWarning = null,
        )
      }
    }
    showMessage("Session cache, cookies & site bypasses wiped")
  }

  fun shareCurrentPage() {
    val url = activeTab.value.url
    if (url.isNotBlank()) playbackActions.shareUrl(url, activeTab.value.title)
  }

  fun setAdBlockLevel(level: AdBlockLevel) {
    viewModelScope.launch {
      repository.preferences.setAdBlockLevel(level)
      UBlockEngine.updateProtectionLevel(level, settings.value.ublockCustomFilters)
      webViewPool.syncAdBlockerScripts()
      val current = activeTab.value
      if (!current.isSpeedDial && current.url.isNotBlank()) navActions.reloadTabById(current.id)
      showMessage("Shield protection: ${level.displayName}")
    }
  }

  fun saveUBlockCustomFilters(rulesText: String) {
    viewModelScope.launch {
      repository.preferences.setUBlockCustomFilters(rulesText)
      UBlockEngine.updateProtectionLevel(settings.value.adBlockLevel, rulesText)
      webViewPool.syncAdBlockerScripts()
      val current = activeTab.value
      if (!current.isSpeedDial && current.url.isNotBlank()) navActions.reloadTabById(current.id)
      val customCount = UBlockEngine.getStats().customRules
      showMessage(
        if (customCount > 0) "Shield: $customCount custom rule(s) applied"
        else "Custom Shield filters cleared"
      )
    }
  }

  fun updateFilterListsNow(manifestUrl: String = settings.value.filterListManifestUrl) {
    if (_isUpdatingFilterLists.value) return
    val targetUrl = manifestUrl.trim().ifBlank { FilterListUpdater.DEFAULT_MANIFEST_URL }
    _isUpdatingFilterLists.value = true
    viewModelScope.launch {
      try {
        when (val result = FilterListUpdater.checkAndUpdateFromManifest(app, speedEngine.okHttpClient, targetUrl)) {
          is FilterUpdateResult.Updated -> {
            repository.preferences.recordFilterListUpdate(
              manifestUrl = targetUrl,
              version = result.version,
              updatedAtMs = System.currentTimeMillis(),
            )
            webViewPool.syncAdBlockerScripts()
            showMessage("Filter lists updated to v${result.version} (${result.totalRules} rules)")
          }
          is FilterUpdateResult.AlreadyUpToDate -> {
            repository.preferences.recordFilterListUpdate(
              manifestUrl = targetUrl,
              version = result.version,
              updatedAtMs = System.currentTimeMillis(),
            )
            showMessage("Filter lists up to date (v${result.version}, ${result.totalRules} rules)")
          }
          is FilterUpdateResult.Failed -> {
            showMessage("Filter update failed: ${result.reason}")
          }
        }
      } finally {
        _isUpdatingFilterLists.value = false
      }
    }
  }

  private fun scopeRecordSwTelemetry(bytesSaved: Long) {
    viewModelScope.launch {
      repository.preferences.recordTelemetry(trackersBlocked = 1, bytesSaved = bytesSaved, loadTimeMs = 0L)
    }
  }

  fun toggleLiteMode(enabled: Boolean) { viewModelScope.launch { repository.preferences.setLiteMode(enabled) } }
  fun toggleHttpsOnly(enabled: Boolean) { viewModelScope.launch { repository.preferences.setHttpsOnly(enabled) } }
  fun clearSitePermissions() {
    webViewPool.permissionBridge.clearAllSessionPermissions()
    viewModelScope.launch {
      repository.clearAllSitePermissions()
      showMessage("Saved site permissions cleared")
    }
  }

  fun toggleDarkWeb(enabled: Boolean) { viewModelScope.launch { repository.preferences.setDarkWeb(enabled) } }
  fun toggleDesktopMode(enabled: Boolean) {
    viewModelScope.launch {
      repository.preferences.setDesktopMode(enabled)
      navActions.reloadTabById(activeTab.value.id)
    }
  }

  fun setSearchEngine(engine: SearchEngine) { viewModelScope.launch { repository.preferences.setSearchEngine(engine) } }
  fun setThemeMode(mode: AppThemeMode) { viewModelScope.launch { repository.preferences.setThemeMode(mode) } }
  fun markPlayerGestureHintSeen() { viewModelScope.launch { repository.preferences.setPlayerGestureHintSeen(true) } }

  fun showMessage(msg: String) { _toastMessage.value = msg }
  fun clearMessage() { _toastMessage.value = null }

  // ---- Delegated Site Security & Permission Controls ----
  fun toggleCurrentSiteMediaCompatBypass() = siteControlActions.toggleCurrentSiteMediaCompatBypass()
  fun toggleCurrentSiteJs() = siteControlActions.toggleCurrentSiteJs()
  fun toggleCurrentSiteDesktop() = siteControlActions.toggleCurrentSiteDesktop()
  fun toggleCurrentSiteAdBlockPause() = siteControlActions.toggleCurrentSiteAdBlockPause()
  fun resetCurrentSiteSettings() = siteControlActions.resetCurrentSiteSettings()
  fun proceedWithInsecureHttp(tabId: String, httpUrl: String) = siteControlActions.proceedWithInsecureHttp(tabId, httpUrl)
  fun tryHttpsInstead(tabId: String, httpsUrl: String) = siteControlActions.tryHttpsInstead(tabId, httpsUrl)
  fun dismissHttpsWarning(tabId: String) = siteControlActions.dismissHttpsWarning(tabId)
  fun respondToSitePermissionPrompt(granted: Boolean, rememberForSite: Boolean) =
    siteControlActions.respondToSitePermissionPrompt(granted, rememberForSite)
  fun onRuntimePermissionsResult(grantResults: Map<String, Boolean>) =
    siteControlActions.onRuntimePermissionsResult(grantResults)

  // ---- Delegated Media3 Playback & External Intents ----
  fun playMediaUrlInternally(url: String, title: String?, kind: MediaKind?, pageUrl: String) =
    playbackActions.playMediaUrlInternally(url, title, kind, pageUrl)
  fun openMediaUrlExternally(url: String, title: String?, kind: MediaKind?, pageUrl: String) =
    playbackActions.openMediaUrlExternally(url, title, kind, pageUrl)
  fun shareUrl(url: String, title: String? = null) = playbackActions.shareUrl(url, title)
  fun playDetectedMedia(item: DetectedMediaItem) = playbackActions.playDetectedMedia(item)
  fun playExternalMediaItem(item: DetectedMediaItem) = playbackActions.playExternalMediaItem(item)
  fun playLocalMediaUri(uri: Uri, title: String, isVideo: Boolean) = playbackActions.playLocalMediaUri(uri, title, isVideo)
  fun playLocalMediaQueue(entries: List<Triple<Uri, String, Boolean>>) = playbackActions.playLocalMediaQueue(entries)
  fun playDownloadedFile(download: DownloadItemEntity) = playbackActions.playDownloadedFile(download)
  fun openInExternalPlayer(item: DetectedMediaItem) = playbackActions.openInExternalPlayer(item)
  fun openDownloadInExternalPlayer(download: DownloadItemEntity) = playbackActions.openDownloadInExternalPlayer(download)
  fun openDownloadedFile(download: DownloadItemEntity) = playbackActions.openDownloadedFile(download)
  fun openDirectUrlInExternalPlayer(rawUrl: String) = playbackActions.openDirectUrlInExternalPlayer(rawUrl)

  // ---- Delegated Media Sniffing & Downloads ----
  fun rescanActivePageMedia() = mediaActions.rescanActivePageMedia()
  fun resolveMediaOrPlaylistUrl(rawUrl: String) = mediaActions.resolveMediaOrPlaylistUrl(rawUrl)
  fun requeryAllMediaSizes() = mediaActions.requeryAllMediaSizes()
  fun streamDirectMediaUrl(url: String) = mediaActions.streamDirectMediaUrl(url)

  fun handleWebDownloadRequest(
    url: String,
    mimeType: String,
    contentDisposition: String,
    hasUserGesture: Boolean,
    sourceTabId: String,
    contentLengthBytes: Long = -1L,
  ) {
    if (speedEngine.isKillSwitchBlocking) {
      showMessage("Download blocked by VPN Kill Switch")
      return
    }
    val sourceUrl = _tabs.value.firstOrNull { it.id == sourceTabId }?.url ?: activeTab.value.url
    val referer = sourceUrl.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    val trimmed = url.trim()
    val isData = trimmed.startsWith("data:", ignoreCase = true)
    val resolvedSizeBytes =
      when {
        contentLengthBytes > 0L -> contentLengthBytes
        isData -> MediaDownloader.parseDataUrl(trimmed)?.bytes?.size?.toLong()
        else -> null
      }
    val normalizedMime = MediaDownloader.normalizeMimeType(mimeType)
    val guessedName =
      MediaDownloader.sanitizeFileNamePreservingExtension(
        if (isData) {
          MediaDownloader.parseDispositionFileName(contentDisposition)
            ?: MediaDownloader.ensureFileExtension("download", normalizedMime, isAdaptiveStream = false)
        } else {
          MediaDownloader.guessDownloadFileName(
            url = trimmed,
            contentDisposition = contentDisposition,
            mimeType = normalizedMime,
            isAdaptiveStream = false,
          )
        }
      )
    if (hasUserGesture) {
      downloadMedia(
        url = trimmed,
        fileName = if (isData) guessedName else null,
        mimeType = mimeType,
        referer = referer,
        contentDisposition = contentDisposition,
      )
    } else {
      _pendingWebDownloadPrompt.value =
        PendingWebDownloadPrompt(
          url = trimmed,
          fileName = guessedName,
          mimeType = normalizedMime,
          contentDisposition = contentDisposition,
          referer = referer,
          sourceHost = WebViewTabPool.normalizeHostKey(sourceUrl).ifBlank {
            WebViewTabPool.normalizeHostKey(trimmed).ifBlank { "this webpage" }
          },
          isDataOrBlob = isData,
          contentLengthBytes = resolvedSizeBytes,
        )
    }
  }

  fun confirmPendingWebDownload() {
    val prompt = _pendingWebDownloadPrompt.value ?: return
    _pendingWebDownloadPrompt.value = null
    if (speedEngine.isKillSwitchBlocking) {
      showMessage("Download blocked by VPN Kill Switch")
      return
    }
    downloadMedia(
      url = prompt.url,
      fileName = if (prompt.isDataOrBlob) prompt.fileName else null,
      mimeType = prompt.mimeType,
      referer = prompt.referer,
      contentDisposition = prompt.contentDisposition,
    )
  }

  fun dismissPendingWebDownload() {
    _pendingWebDownloadPrompt.value = null
  }

  fun downloadMedia(
    url: String,
    fileName: String? = null,
    mimeType: String = "application/octet-stream",
    referer: String? = activeTab.value.url.takeIf { it.startsWith("http") },
    contentDisposition: String? = null,
  ) = mediaActions.downloadMedia(url, fileName, mimeType, referer, contentDisposition)
  fun cancelDownload(id: Long) = mediaActions.cancelDownload(id)
  fun retryDownload(item: DownloadItemEntity) = mediaActions.retryDownload(item)
  fun exportDownloadToDevice(item: DownloadItemEntity) = mediaActions.exportDownloadToDevice(item)
  fun saveDownloadAsUri(item: DownloadItemEntity, destUri: Uri) = mediaActions.saveDownloadAsUri(item, destUri)
  fun shareDownload(item: DownloadItemEntity) = mediaActions.shareDownload(item)
  fun deleteDownload(item: DownloadItemEntity) = mediaActions.deleteDownload(item)

  // ---- Delegated VPN / Proxy Operations ----
  fun onVpnSheetOpened() { openSheet(BrowserSheet.VPN); refreshExitIp() }
  fun toggleAutoWireGuardOnLaunch(enabled: Boolean) = vpnCoordinator.toggleAutoWireGuardOnLaunch(enabled)
  fun toggleWireGuardKillSwitch(enabled: Boolean) = vpnCoordinator.toggleWireGuardKillSwitch(enabled)
  fun resetWireGuardKillSwitch() = vpnCoordinator.resetKillSwitch()
  fun setPublicProxiesOptIn(enabled: Boolean) = vpnCoordinator.setPublicProxiesOptIn(enabled)
  fun markPublicProxyWarned() = vpnCoordinator.markPublicProxyWarned()
  fun toggleAutoProxyOnLaunch(enabled: Boolean) = vpnCoordinator.toggleAutoProxyOnLaunch(enabled)
  fun toggleAutoProxyFailover(enabled: Boolean) = vpnCoordinator.toggleAutoProxyFailover(enabled)
  fun setProxyProtocolFilter(filter: ProxyProtocolFilter) = vpnCoordinator.setProxyProtocolFilter(filter)
  fun setProxyCountryFilter(countryCode: String) = vpnCoordinator.setProxyCountryFilter(countryCode)
  fun connectCustomProxy(rawAddress: String, protocol: String) = vpnCoordinator.connectCustomProxy(rawAddress, protocol)
  fun connectCloudflareWarp(silentStartup: Boolean = false) = vpnCoordinator.connectCloudflareWarp(silentStartup)
  fun connectSavedCustomWireGuard() = vpnCoordinator.connectSavedCustomWireGuard()
  fun connectCustomWireGuardConf(rawConf: String, profileName: String = "Custom WireGuard", persistConfig: Boolean = true) =
    vpnCoordinator.connectCustomWireGuardConf(rawConf, profileName, persistConfig)
  fun disconnectWireGuard(silent: Boolean = false) = vpnCoordinator.disconnectWireGuard(silent)
  fun toggleFreeAutoProxy() = vpnCoordinator.toggleFreeAutoProxy()
  fun prepareVpnConsentIntent(): Intent? = vpnCoordinator.prepareVpnConsentIntent()
  fun refreshExitIp() = vpnCoordinator.refreshExitIp()
  fun refreshPublicRelays() = vpnCoordinator.refreshPublicRelays()
  fun autoConnectFastestRelay(reloadActiveTab: Boolean = false, fastStartup: Boolean = false) =
    vpnCoordinator.autoConnectFastestRelay(reloadActiveTab, fastStartup)
  fun rotateToNextProxy(reloadActiveTab: Boolean = false) = vpnCoordinator.rotateToNextProxy(reloadActiveTab)
  fun connectRelay(relay: PublicRelayNode, reloadActiveTab: Boolean = false) = vpnCoordinator.connectRelay(relay, reloadActiveTab)
  fun disconnectRelay() = vpnCoordinator.disconnectRelay()

  // ---- Delegated System Autofill ----
  fun refreshAutofillStates() = autofillActions.refreshAutofillStates()
  fun triggerAutofill() = autofillActions.triggerAutofill()
  fun openDeviceAutofillSettings() = autofillActions.openDeviceAutofillSettings()

  fun exitAndEraseAllData(eraseAllSavedData: Boolean = false, onComplete: () -> Unit) {
    _activeSheet.value = BrowserSheet.NONE
    _findInPageVisible.value = false
    _isBrowserFullscreen.value = false
    _pendingWebDownloadPrompt.value = null
    exitHtmlFullscreen()

    mediaDownloader.cancelAllDownloads()
    mediaManager.closePlayer()
    mediaManager.release()
    runCatching { app.stopService(Intent(app, NetCruiserMediaService::class.java)) }

    vpnCoordinator.shutdownAndWipeState()
    webViewPool.destroyAllTabs()
    WebViewTabPool.clearMediaCompatBypassHosts()
    WebViewTabPool.clearAdBlockPausedHosts()
    MediaSniffer.clearPlaybackContexts()
    DeviceTraceCleaner.wipeWebViewTraces(app)

    mediaSnifferCoordinator.clearAll()
    val cleanTab = BrowserTabState(title = "Speed Dial", isSpeedDial = true)
    _tabs.value = listOf(cleanTab)
    _activeTabId.value = cleanTab.id

    viewModelScope.launch {
      withContext(NonCancellable + Dispatchers.IO) {
        vpnCoordinator.disconnectWireGuardBlocking()
        if (eraseAllSavedData) {
          runCatching { repository.wipeAllPersistedData() }
          DeviceTraceCleaner.wipeFileSystemTraces(app, preserveSavedDownloads = false)
        } else {
          runCatching { repository.wipeSessionPersistedData() }
          DeviceTraceCleaner.wipeFileSystemTraces(app, preserveSavedDownloads = true)
        }
        speedEngine.clearNetworkPools()
      }
      onComplete()
    }
  }

  private fun readAppUidTotalBytes(): Long? {
    val uid = android.os.Process.myUid()
    val rx = android.net.TrafficStats.getUidRxBytes(uid)
    val tx = android.net.TrafficStats.getUidTxBytes(uid)
    val unsupported = android.net.TrafficStats.UNSUPPORTED.toLong()
    if (rx == unsupported || tx == unsupported || rx < 0L || tx < 0L) return null
    return rx + tx
  }

  private fun updateTab(tabId: String, transform: (BrowserTabState) -> BrowserTabState) {
    _tabs.update { list -> list.map { if (it.id == tabId) transform(it) else it } }
  }

  private fun updateTabsForHost(host: String, transform: (BrowserTabState) -> BrowserTabState) {
    if (host.isBlank()) return
    _tabs.update { list ->
      list.map { tab ->
        if (!tab.isSpeedDial && WebViewTabPool.normalizeHostKey(tab.url) == host) {
          transform(tab)
        } else {
          tab
        }
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    omniboxPrefetchJob?.cancel()
    mediaManager.release()
    vpnCoordinator.stopWireGuardStatsPolling()
    webViewPool.destroyAllTabs()
  }

  companion object {
    /**
     * Resolves the single highest-confidence next destination URL for DNS/TLS pre-warming
     * while the user types in the omnibox.
     */
    internal fun resolveTopOmniboxPrewarmUrl(
      query: String,
      bookmarks: List<BookmarkEntity>,
      speedDialItems: List<BookmarkEntity>,
      searchEngine: SearchEngine,
    ): String? {
      val trimmed = query.trim()
      if (trimmed.length < 2) return null

      // 1. Direct URL or host-like input wins immediately
      NetCruiserSpeedEngine.normalizeInputToUrl(trimmed, searchEngine, forceUrlOnly = true)?.let {
        return it
      }

      // 2. Single highest-ranked pinned Speed Dial or bookmark match
      val candidates = speedDialItems + bookmarks
      val hostPrefixMatch =
        candidates.firstOrNull { item ->
          WebViewTabPool.normalizeHostKey(item.url).startsWith(trimmed, ignoreCase = true)
        }
      if (hostPrefixMatch != null) return hostPrefixMatch.url

      val titleOrUrlMatch =
        candidates.firstOrNull { item ->
          item.title.contains(trimmed, ignoreCase = true) ||
            item.url.contains(trimmed, ignoreCase = true)
        }
      if (titleOrUrlMatch != null) return titleOrUrlMatch.url

      // 3. Likely search submission: prewarm active search engine origin
      return "https://${searchEngine.domain}"
    }
  }
}
