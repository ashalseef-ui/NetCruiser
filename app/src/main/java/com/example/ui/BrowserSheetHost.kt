package com.example.ui

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.DownloadItemEntity
import com.example.data.WebContextMenuTarget
import com.example.ui.components.OmniboxDock
import com.example.ui.components.extractHost
import com.example.ui.screens.common.AddSpeedDialDialog
import com.example.ui.screens.common.ExitConfirmDialog
import com.example.ui.screens.common.WebContextMenuSheet
import com.example.ui.screens.media.MediaHubSheet
import com.example.ui.screens.security.SecurityTelemetrySheet
import com.example.ui.screens.settings.LibrarySettingsSheet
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
    onNavigate = viewModel::navigate,
    onQueryChange = viewModel::onOmniboxQueryChanged,
    onSelectSearchEngine = viewModel::setSearchEngine,
    onCycleSearchEngine = viewModel::cycleSearchEngine,
    onBack = { viewModel.goBack() },
    onForward = viewModel::goForward,
    onReloadOrStop = viewModel::reloadOrStop,
    onHardReload = viewModel::hardReloadActiveTab,
    onHome = viewModel::goHome,
    onNewPrivateTab = { viewModel.newTab(isIncognito = true) },
    onOpenSecuritySheet = { viewModel.openSheet(BrowserSheet.SECURITY_TELEMETRY) },
    onOpenVpnSheet = { viewModel.onVpnSheetOpened() },
    onOpenMediaHub = { viewModel.openSheet(BrowserSheet.MEDIA_HUB) },
    onOpenTabs = { viewModel.openSheet(BrowserSheet.TAB_SWITCHER) },
    onOpenMenu = { viewModel.openSheet(BrowserSheet.LIBRARY_SETTINGS) },
    onShowToast = viewModel::showMessage,
    onSwipeLeft = viewModel::switchToNextTab,
    onSwipeRight = viewModel::switchToPreviousTab,
  )
}

/**
 * Coordinates modal bottom sheets, exit confirmation, web context menus, and site permission
 * prompts triggered from [VoltBrowserScreen].
 */
@Composable
internal fun BrowserSheetHost(
  viewModel: BrowserViewModel,
  context: Context,
  activeSheet: BrowserSheet,
  activeTab: BrowserTabState,
  settings: BrowserSettings,
  bookmarks: List<BookmarkEntity>,
  downloads: List<DownloadItemEntity>,
  isBookmarked: Boolean,
  isBrowserFullscreen: Boolean,
  sessionDataUsedBytes: Long,
  vpnState: VpnTunnelState,
  isErasingOnExit: Boolean,
  onSetErasingOnExit: (Boolean) -> Unit,
  runWithVpnConsent: (() -> Unit) -> Unit,
  contextMenuTarget: WebContextMenuTarget?,
  pendingSitePermissionPrompt: SitePermissionPromptState?,
) {
  when (activeSheet) {
    BrowserSheet.MEDIA_HUB -> {
      MediaHubSheet(
        detectedMedia = activeTab.detectedMedia,
        isScanningMedia = activeTab.isScanningMedia,
        downloads = downloads,
        currentHost = if (activeTab.isSpeedDial) "" else extractHost(activeTab.url),
        isSiteBypassEnabled = activeTab.isMediaCompatBypassEnabled,
        onToggleSiteBypass = viewModel::toggleCurrentSiteMediaCompatBypass,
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
      SecurityTelemetrySheet(
        tab = activeTab,
        settings = settings,
        sessionDataUsedBytes = sessionDataUsedBytes,
        onToggleUBlock = viewModel::toggleUBlockEnabled,
        onToggleAdBlockSolution = viewModel::toggleAdBlockSolution,
        onSaveCustomFilters = viewModel::saveUBlockCustomFilters,
        onToggleLiteMode = viewModel::toggleLiteMode,
        onToggleHttpsOnly = viewModel::toggleHttpsOnly,
        onToggleDarkWeb = viewModel::toggleDarkWeb,
        onToggleSiteAdBlockPause = viewModel::toggleCurrentSiteAdBlockPause,
        onToggleSiteJs = viewModel::toggleCurrentSiteJs,
        onToggleSiteDesktop = viewModel::toggleCurrentSiteDesktop,
        onToggleSiteMediaBypass = viewModel::toggleCurrentSiteMediaCompatBypass,
        onResetSiteSettings = viewModel::resetCurrentSiteSettings,
        onClearSitePermissions = viewModel::clearSitePermissions,
        onWipeSessionNow = viewModel::wipeSessionCacheAndCookies,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.LIBRARY_SETTINGS -> {
      LibrarySettingsSheet(
        activeTab = activeTab,
        isBookmarked = isBookmarked,
        isBrowserFullscreen = isBrowserFullscreen,
        sessionDataUsedBytes = sessionDataUsedBytes,
        settings = settings,
        bookmarks = bookmarks,
        onToggleBookmark = viewModel::toggleBookmark,
        onSharePage = viewModel::shareCurrentPage,
        onOpenFindInPage = { viewModel.toggleFindInPage(true) },
        onToggleDesktopMode = viewModel::toggleDesktopMode,
        onToggleBrowserFullscreen = { viewModel.toggleBrowserFullscreen() },
        onOpenSecuritySheet = { viewModel.openSheet(BrowserSheet.SECURITY_TELEMETRY) },
        onRequestExit = { viewModel.openSheet(BrowserSheet.EXIT_CONFIRM) },
        onOpenUrl = viewModel::navigate,
        onDeleteBookmark = viewModel::deleteBookmark,
        onToggleLiteMode = viewModel::toggleLiteMode,
        onSelectSearchEngine = viewModel::setSearchEngine,
        onSelectThemeMode = viewModel::setThemeMode,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.ADD_SPEED_DIAL -> {
      AddSpeedDialDialog(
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
        onToggleAutoDnsVpnOnLaunch = { enable ->
          viewModel.toggleAutoDnsVpnOnLaunch(enable)
          if (enable && !vpnState.isDnsVpnActive && !vpnState.isWireGuardActive) {
            runWithVpnConsent { viewModel.startDnsVpnService() }
          }
        },
        onConfirmPublicProxyWarning = viewModel::markPublicProxyWarned,
        onSelectProtocolFilter = viewModel::setProxyProtocolFilter,
        onSelectCountryFilter = viewModel::setProxyCountryFilter,
        onConnectCustomProxy = viewModel::connectCustomProxy,
        onToggleDnsVpn = { enable ->
          if (enable) {
            runWithVpnConsent { viewModel.startDnsVpnService() }
          } else {
            viewModel.stopDnsVpn()
          }
        },
        onSelectDohProvider = viewModel::selectDohProvider,
        onDismiss = viewModel::closeSheet,
      )
    }

    BrowserSheet.EXIT_CONFIRM -> {
      ExitConfirmDialog(
        isErasing = isErasingOnExit,
        onConfirm = {
          if (!isErasingOnExit) {
            onSetErasingOnExit(true)
            viewModel.exitAndEraseAllData {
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
        viewModel.showMessage("Removed from Workspace")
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
}
