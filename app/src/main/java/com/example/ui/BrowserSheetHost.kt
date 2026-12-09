package com.example.ui

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.DownloadItemEntity
import com.example.data.WebContextMenuTarget
import com.example.ui.components.OmniboxDock
import com.example.ui.screens.common.AddSpeedDialDialog
import com.example.ui.screens.common.ExitConfirmDialog
import com.example.ui.screens.common.WebContextMenuSheet
import com.example.ui.screens.media.MediaHubSheet
import com.example.ui.screens.security.SecurityTelemetrySheet
import com.example.ui.screens.settings.BrowserMenuSheet
import com.example.ui.screens.settings.SettingsSheet
import com.example.ui.screens.vpn.FreePublicVpnSheet
import com.example.vpn.VpnTunnelState

@Composable
internal fun BrowserOmniboxHost(
  viewModel: BrowserViewModel,
  activeTab: BrowserTabState,
  tabCount: Int,
  previousTabTitle: String,
  nextTabTitle: String,
  settings: BrowserSettings,
  isVpnActive: Boolean,
  showBottomNavControls: Boolean,
  showMediaPill: Boolean = showBottomNavControls,
) {
  OmniboxDock(
    tab = activeTab,
    tabCount = tabCount,
    previousTabTitle = previousTabTitle,
    nextTabTitle = nextTabTitle,
    searchEngine = settings.searchEngine,
    adBlockerEnabled = settings.ublockEnabled,
    isVpnActive = isVpnActive,
    showBottomNavControls = showBottomNavControls,
    showMediaPill = showMediaPill,
    onNavigate = viewModel::navigate,
    onQueryChange = viewModel::onOmniboxQueryChanged,
    onSelectSearchEngine = viewModel::setSearchEngine,
    onBack = { viewModel.goBack() },
    onForward = viewModel::goForward,
    onReloadOrStop = viewModel::reloadOrStop,
    onHardReload = viewModel::hardReloadActiveTab,
    onHome = viewModel::goHome,
    onOpenSecuritySheet = { viewModel.openSheet(BrowserSheet.SECURITY_TELEMETRY) },
    onOpenVpnSheet = { viewModel.onVpnSheetOpened() },
    onOpenMediaHub = { viewModel.openMediaHub(0) },
    onOpenTabs = { viewModel.openSheet(BrowserSheet.TAB_SWITCHER) },
    onOpenMenu = { viewModel.openSheet(BrowserSheet.BROWSER_MENU) },
    onTriggerAutofill = viewModel::triggerAutofill,
    onShowToast = viewModel::showMessage,
    onSwipeLeft = viewModel::switchToNextTab,
    onSwipeRight = viewModel::switchToPreviousTab,
  )
}

/**
 * Coordinates modal bottom sheets, exit confirmation, web context menus, and site permission
 * prompts triggered from [NetCruiserScreen].
 */
@Composable
internal fun BrowserSheetHost(
  viewModel: BrowserViewModel,
  context: Context,
  activeSheet: BrowserSheet,
  mediaHubInitialTab: Int = 0,
  activeTab: BrowserTabState,
  settings: BrowserSettings,
  bookmarks: List<BookmarkEntity> = emptyList(),
  speedDialItems: List<BookmarkEntity> = emptyList(),
  downloads: List<DownloadItemEntity>,
  isBookmarked: Boolean,
  sessionDataUsedBytes: Long,
  vpnState: VpnTunnelState,
  isErasingOnExit: Boolean,
  onSetErasingOnExit: (Boolean) -> Unit,
  runWithVpnConsent: (() -> Unit) -> Unit,
  contextMenuTarget: WebContextMenuTarget?,
  pendingSitePermissionPrompt: SitePermissionPromptState?,
  pendingWebDownloadPrompt: PendingWebDownloadPrompt? = null,
) {
  when (activeSheet) {
    BrowserSheet.MEDIA_HUB -> {
      MediaHubSheet(
        initialTab = mediaHubInitialTab,
        detectedMedia = activeTab.detectedMedia,
        isScanningMedia = activeTab.isScanningMedia,
        downloads = downloads,
        onRescanPage = viewModel::rescanActivePageMedia,
        onResolvePlaylistUrl = viewModel::resolveMediaOrPlaylistUrl,
        onRequerySizes = viewModel::requeryAllMediaSizes,
        onPlayDetected = viewModel::playDetectedMedia,
        onOpenExternalDetected = viewModel::openInExternalPlayer,
        onDownloadDetected = { item ->
          viewModel.downloadMedia(item.url, item.title, item.mimeType, item.sourcePageUrl)
        },
        onDownloadDirectUrl = { url -> viewModel.downloadMedia(url = url) },
        onStreamDirectUrl = viewModel::streamDirectMediaUrl,
        onOpenExternalDirectUrl = viewModel::openDirectUrlInExternalPlayer,
        onCancelDownload = viewModel::cancelDownload,
        onRetryDownload = viewModel::retryDownload,
        onPlayDownload = viewModel::playDownloadedFile,
        onOpenExternalDownload = viewModel::openDownloadInExternalPlayer,
        onOpenDownload = viewModel::openDownloadedFile,
        onExportDownload = viewModel::exportDownloadToDevice,
        onSaveDownloadAs = viewModel::saveDownloadAsUri,
        onShareDownload = viewModel::shareDownload,
        onDeleteDownload = viewModel::deleteDownload,
        onPlayLocalUri = viewModel::playLocalMediaUri,
        onPlayLocalQueue = viewModel::playLocalMediaQueue,
        onLongPressDetectedMedia = { item ->
          viewModel.showContextMenu(
            WebContextMenuTarget(
              pageUrl = item.sourcePageUrl,
              mediaUrl = item.url,
              mediaKind = item.kind,
              mediaTitle = item.title,
              imageUrl = item.posterUrl,
            )
          )
        },
        onCopyUrlToast = { viewModel.showMessage("Media URL copied") },
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.SECURITY_TELEMETRY -> {
      val isUpdatingFilterLists by viewModel.isUpdatingFilterLists.collectAsStateWithLifecycle()
      SecurityTelemetrySheet(
        tab = activeTab,
        settings = settings,
        sessionDataUsedBytes = sessionDataUsedBytes,
        isUpdatingFilterLists = isUpdatingFilterLists,
        onSelectAdBlockLevel = viewModel::setAdBlockLevel,
        onSaveCustomFilters = viewModel::saveUBlockCustomFilters,
        onUpdateFilterLists = viewModel::updateFilterListsNow,
        onToggleHttpsOnly = viewModel::toggleHttpsOnly,
        onToggleDarkWeb = viewModel::toggleDarkWeb,
        onToggleSiteAdBlockPause = viewModel::toggleCurrentSiteAdBlockPause,
        onToggleSiteJs = viewModel::toggleCurrentSiteJs,
        onResetSiteSettings = viewModel::resetCurrentSiteSettings,
        onClearSitePermissions = viewModel::clearSitePermissions,
        onWipeSessionNow = viewModel::wipeSessionCacheAndCookies,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.BROWSER_MENU -> {
      BrowserMenuSheet(
        activeTab = activeTab,
        isBookmarked = isBookmarked,
        settings = settings,
        onNewPrivateTab = { viewModel.newTab(isIncognito = true) },
        onForward = viewModel::goForward,
        onToggleBookmark = viewModel::toggleBookmark,
        onPinToStart = viewModel::pinActivePageToStart,
        onOpenFindInPage = { viewModel.toggleFindInPage(true) },
        onToggleDesktopMode = viewModel::toggleDesktopMode,
        onToggleSiteDesktop = viewModel::toggleCurrentSiteDesktop,
        onOpenDownloads = { viewModel.openMediaHub(1) },
        onOpenSettings = { viewModel.openSheet(BrowserSheet.SETTINGS) },
        onRequestExit = { viewModel.openSheet(BrowserSheet.EXIT_CONFIRM) },
        onTriggerAutofill = viewModel::triggerAutofill,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.SETTINGS -> {
      SettingsSheet(
        activeTab = activeTab,
        settings = settings,
        onToggleLiteMode = viewModel::toggleLiteMode,
        onToggleSiteMediaBypass = viewModel::toggleCurrentSiteMediaCompatBypass,
        onToggleDesktopMode = viewModel::toggleDesktopMode,
        onToggleSiteDesktop = viewModel::toggleCurrentSiteDesktop,
        onSelectThemeMode = viewModel::setThemeMode,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.ADD_SPEED_DIAL -> {
      AddSpeedDialDialog(
        activeTab = activeTab,
        bookmarks = bookmarks,
        speedDialUrls = speedDialItems.map { it.url }.toSet(),
        onConfirm = viewModel::addSpeedDial,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.VPN -> {
      FreePublicVpnSheet(
        state = vpnState,
        settings = settings,
        onConnectWarp = { runWithVpnConsent { viewModel.connectCloudflareWarp() } },
        onConnectSavedCustomWg = { runWithVpnConsent { viewModel.connectSavedCustomWireGuard() } },
        onConnectCustomWgConf = { conf, name ->
          runWithVpnConsent { viewModel.connectCustomWireGuardConf(conf, name) }
        },
        onDisconnectWireGuard = { viewModel.disconnectWireGuard() },
        onToggleAutoWireGuardOnLaunch = viewModel::toggleAutoWireGuardOnLaunch,
        onToggleWireGuardKillSwitch = viewModel::toggleWireGuardKillSwitch,
        onResetKillSwitch = viewModel::resetWireGuardKillSwitch,
        onRefreshRelays = viewModel::refreshPublicRelays,
        onAutoConnectFastestRelay = { viewModel.autoConnectFastestRelay(reloadActiveTab = false) },
        onRotateProxy = { viewModel.rotateToNextProxy(reloadActiveTab = false) },
        onConnectRelay = { relay -> viewModel.connectRelay(relay, reloadActiveTab = false) },
        onDisconnectRelay = viewModel::disconnectRelay,
        onToggleAutoProxyFailover = viewModel::toggleAutoProxyFailover,
        onToggleAutoProxyOnLaunch = viewModel::toggleAutoProxyOnLaunch,
        onSetPublicProxiesOptIn = viewModel::setPublicProxiesOptIn,
        onSelectProtocolFilter = viewModel::setProxyProtocolFilter,
        onSelectCountryFilter = viewModel::setProxyCountryFilter,
        onConnectCustomProxy = viewModel::connectCustomProxy,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.EXIT_CONFIRM -> {
      ExitConfirmDialog(
        isErasing = isErasingOnExit,
        onConfirm = { eraseAllSavedData ->
          if (!isErasingOnExit) {
            onSetErasingOnExit(true)
            viewModel.exitAndEraseAllData(eraseAllSavedData = eraseAllSavedData) {
              onSetErasingOnExit(false)
              (context as? Activity)?.finishAndRemoveTask()
            }
          }
        },
        onDismiss = viewModel::closeSheet,
      )
    }

    else -> Unit
  }

  contextMenuTarget?.let { target ->
    WebContextMenuSheet(
      target = target,
      onOpenCurrentTab = viewModel::navigate,
      onOpenNewTab = { url, incognito ->
        viewModel.newTab(isIncognito = incognito, initialUrl = url)
      },
      onPlayMediaInternal = viewModel::playMediaUrlInternally,
      onOpenMediaExternal = viewModel::openMediaUrlExternally,
      onDownloadUrl = { url, title, mime, referer ->
        viewModel.downloadMedia(
          url = url,
          fileName = title,
          mimeType = mime,
          referer = referer,
        )
      },
      onShareUrl = viewModel::shareUrl,
      onDeleteBookmark = { id ->
        viewModel.deleteBookmark(id)
        viewModel.showMessage("Removed from Pinned Sites")
      },
      onCopiedToast = { msg -> viewModel.showMessage(msg) },
      onDismiss = viewModel::dismissContextMenu,
    )
  }

  pendingSitePermissionPrompt?.let { prompt ->
    SitePermissionPromptDialog(
      prompt = prompt,
      onDecision = viewModel::respondToSitePermissionPrompt,
    )
  }

  pendingWebDownloadPrompt?.let { prompt ->
    WebDownloadConfirmDialog(
      prompt = prompt,
      onConfirm = viewModel::confirmPendingWebDownload,
      onDismiss = viewModel::dismissPendingWebDownload,
    )
  }
}
