package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawn
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.WebContextMenuTarget
import com.example.ui.components.EdgeGestureOverlay
import com.example.ui.screens.home.SpeedDialHome
import com.example.ui.screens.media.MediaPlayerOverlay
import com.example.ui.screens.media.MiniMediaPlayerBar
import com.example.ui.screens.tabs.TabSwitcherOverlay
import com.example.ui.theme.LocalNetCruiserColors

/**
 * Root adaptive Compose shell orchestrating Speed Dial / WebView stage, bottom Omnibox dock,
 * tablet NavigationRail, fullscreen Media3 player, and modal sheets.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NetCruiserScreen(
  viewModel: BrowserViewModel,
  isInPipMode: Boolean,
  onEnterPip: () -> Unit,
) {
  ReportDrawn()
  LaunchedEffect(viewModel) {
    withFrameNanos { }
    viewModel.onFirstFrameRendered()
  }
  val context = LocalContext.current
  val colors = LocalNetCruiserColors.current

  val tabs by viewModel.tabs.collectAsStateWithLifecycle()
  val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
  val speedDialItems by viewModel.speedDialItems.collectAsStateWithLifecycle()
  val downloads by viewModel.downloads.collectAsStateWithLifecycle()
  val isBookmarked by viewModel.isActivePageBookmarked.collectAsStateWithLifecycle()
  val activeSheet by viewModel.activeSheet.collectAsStateWithLifecycle()
  val mediaHubInitialTab by viewModel.mediaHubInitialTab.collectAsStateWithLifecycle()
  val findInPageVisible by viewModel.findInPageVisible.collectAsStateWithLifecycle()
  val fullscreenCustomView by viewModel.fullscreenCustomView.collectAsStateWithLifecycle()
  val isBrowserFullscreen by viewModel.isBrowserFullscreen.collectAsStateWithLifecycle()
  val contextMenuTarget by viewModel.contextMenuTarget.collectAsStateWithLifecycle()
  val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
  val mediaState by viewModel.mediaPlayerState.collectAsStateWithLifecycle()
  val mediaController by viewModel.mediaManager.controllerFlow.collectAsStateWithLifecycle()
  val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
  val sessionDataUsedBytes by viewModel.sessionDataUsedBytes.collectAsStateWithLifecycle()
  val pendingSitePermissionPrompt by viewModel.pendingSitePermissionPrompt.collectAsStateWithLifecycle()
  val pendingRuntimePermissions by viewModel.pendingRuntimePermissionRequest.collectAsStateWithLifecycle()
  val pendingWebDownloadPrompt by viewModel.pendingWebDownloadPrompt.collectAsStateWithLifecycle()

  val isMediaOverlayFullscreen = mediaState.isVisible && !mediaState.isMinimized && !isInPipMode
  val isAnyFullscreen = fullscreenCustomView != null || isBrowserFullscreen || isMediaOverlayFullscreen
  val view = LocalView.current

  LaunchedEffect(isAnyFullscreen) {
    val window = (context as? Activity)?.window ?: return@LaunchedEffect
    val controller = WindowCompat.getInsetsController(window, view)
    if (isAnyFullscreen) {
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      val window = (context as? Activity)?.window ?: return@onDispose
      WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
    }
  }

  val snackbarHostState = remember { SnackbarHostState() }
  var isErasingOnExit by remember { mutableStateOf(false) }

  var pendingVpnAction by remember { mutableStateOf<(() -> Unit)?>(null) }
  val vpnConsentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        pendingVpnAction?.invoke()
      } else {
        viewModel.showMessage("VPN permission is required to enable the encrypted tunnel")
      }
      pendingVpnAction = null
    }

  val runWithVpnConsent: (() -> Unit) -> Unit = { action ->
    val consentIntent = viewModel.prepareVpnConsentIntent()
    if (consentIntent != null) {
      pendingVpnAction = action
      vpnConsentLauncher.launch(consentIntent)
    } else {
      action()
    }
  }

  var askedNotificationPermission by remember { mutableStateOf(false) }
  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  val runtimePermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
      viewModel.onRuntimePermissionsResult(results)
    }

  LaunchedEffect(pendingRuntimePermissions) {
    val req = pendingRuntimePermissions ?: return@LaunchedEffect
    runtimePermissionLauncher.launch(req.permissions.toTypedArray())
  }

  val hasActiveDownload = downloads.any { it.status == "DOWNLOADING" }
  LaunchedEffect(mediaState.isVisible, hasActiveDownload) {
    if (
      (mediaState.isVisible || hasActiveDownload) &&
        !askedNotificationPermission &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        askedNotificationPermission = true
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(toastMessage) {
    val msg = toastMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearMessage()
  }

  BackHandler(
    enabled =
      contextMenuTarget != null ||
        fullscreenCustomView != null ||
        isBrowserFullscreen ||
        activeSheet != BrowserSheet.NONE ||
        findInPageVisible ||
        !activeTab.isSpeedDial
  ) {
    when {
      contextMenuTarget != null -> viewModel.dismissContextMenu()
      fullscreenCustomView != null -> viewModel.exitHtmlFullscreen()
      isBrowserFullscreen -> viewModel.toggleBrowserFullscreen(false)
      activeSheet != BrowserSheet.NONE -> viewModel.closeSheet()
      findInPageVisible -> viewModel.toggleFindInPage(false)
      else -> viewModel.goBack()
    }
  }

  BoxWithConstraints(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .semantics { testTagsAsResourceId = true }
  ) {
    val isWideScreen = maxWidth >= 600.dp
    val showPhoneBottomDock = !isWideScreen && !isInPipMode && !isBrowserFullscreen
    val showMiniPlayerInBar = mediaState.isVisible && mediaState.isMinimized && !isInPipMode && !isBrowserFullscreen
    val bottomBarConsumesNavInset = showPhoneBottomDock || showMiniPlayerInBar
    val activeTabIndex = remember(tabs, activeTab.id) {
      tabs.indexOfFirst { it.id == activeTab.id }.coerceAtLeast(0)
    }
    val previousTabTitle = remember(tabs, activeTabIndex) {
      if (tabs.size > 1) tabs[(activeTabIndex - 1 + tabs.size) % tabs.size].title else ""
    }
    val nextTabTitle = remember(tabs, activeTabIndex) {
      if (tabs.size > 1) tabs[(activeTabIndex + 1) % tabs.size].title else ""
    }

    Scaffold(
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = {
        SnackbarHost(
          hostState = snackbarHostState,
          modifier =
            if (!bottomBarConsumesNavInset && !isAnyFullscreen) {
              Modifier.navigationBarsPadding()
            } else {
              Modifier
            },
        )
      },
      bottomBar = {
        if (bottomBarConsumesNavInset) {
          Column(
            modifier =
              Modifier.fillMaxWidth()
                .let { if (isAnyFullscreen) it else it.navigationBarsPadding() }
                .let { if (!isWideScreen) it.imePadding() else it }
          ) {
            AnimatedVisibility(visible = showMiniPlayerInBar) {
              MiniMediaPlayerBar(
                state = mediaState,
                onExpand = viewModel.mediaManager::expandFromMiniPlayer,
                onTogglePlayPause = viewModel.mediaManager::togglePlayPause,
                onNextTrack = viewModel.mediaManager::nextTrack,
                onClose = viewModel.mediaManager::closePlayer,
              )
            }
            if (showPhoneBottomDock) {
              BrowserOmniboxHost(
                viewModel = viewModel,
                activeTab = activeTab,
                tabCount = tabs.size,
                previousTabTitle = previousTabTitle,
                nextTabTitle = nextTabTitle,
                settings = settings,
                isVpnActive = vpnState.isAnyProtectionActive,
                showBottomNavControls = true,
                showMediaPill = true,
              )
            }
          }
        }
      },
      containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(bottom = innerPadding.calculateBottomPadding())) {
        if (isWideScreen && !isInPipMode && !isBrowserFullscreen) {
          BrowserNavigationRail(
            activeTab = activeTab,
            tabCount = tabs.size,
            activeSheet = activeSheet,
            isVpnActive = vpnState.isAnyProtectionActive,
            bottomBarConsumesNavInset = bottomBarConsumesNavInset,
            onHome = { viewModel.goHome() },
            onBack = { viewModel.goBack() },
            onForward = viewModel::goForward,
            onOpenTabs = { viewModel.openSheet(BrowserSheet.TAB_SWITCHER) },
            onOpenMediaHub = { viewModel.openMediaHub(0) },
            onOpenVpnSheet = { viewModel.onVpnSheetOpened() },
            onOpenMenu = { viewModel.openSheet(BrowserSheet.BROWSER_MENU) },
            onRequestExit = { viewModel.openSheet(BrowserSheet.EXIT_CONFIRM) },
          )
        }

        Column(
          modifier =
            Modifier.weight(1f)
              .fillMaxHeight()
              .let {
                when {
                  isAnyFullscreen -> it
                  bottomBarConsumesNavInset -> it.statusBarsPadding()
                  else -> it.statusBarsPadding().navigationBarsPadding()
                }
              }
              .let { if (!isWideScreen && !bottomBarConsumesNavInset) it.imePadding() else it }
        ) {
          if (isWideScreen && !isInPipMode && !isBrowserFullscreen) {
            BrowserOmniboxHost(
              viewModel = viewModel,
              activeTab = activeTab,
              tabCount = tabs.size,
              previousTabTitle = previousTabTitle,
              nextTabTitle = nextTabTitle,
              settings = settings,
              isVpnActive = vpnState.isAnyProtectionActive,
              showBottomNavControls = false,
              showMediaPill = false,
            )
          }

          AnimatedVisibility(visible = findInPageVisible && !activeTab.isSpeedDial) {
            FindInPageBar(
              onQueryChange = { viewModel.findInPage(it, forward = true) },
              onFindNext = { q -> viewModel.findInPage(q, forward = true) },
              onFindPrev = { q -> viewModel.findInPage(q, forward = false) },
              onClose = { viewModel.toggleFindInPage(false) },
            )
          }

          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (activeTab.isSpeedDial) {
              SpeedDialHome(
                isIncognito = activeTab.isIncognito,
                isWideScreen = isWideScreen,
                settings = settings,
                isVpnActive = vpnState.isAnyProtectionActive,
                speedDialItems = speedDialItems,
                onOpenUrl = { url -> viewModel.navigate(url, null) },
                onPrewarmUrl = viewModel.speedEngine::prewarmOrigin,
                onNewPrivateTab = { viewModel.newTab(isIncognito = true) },
                onOpenSecuritySheet = { viewModel.openSheet(BrowserSheet.SECURITY_TELEMETRY) },
                onOpenVpnSheet = { viewModel.onVpnSheetOpened() },
                onAddSpeedDialClick = { viewModel.openSheet(BrowserSheet.ADD_SPEED_DIAL) },
                onLongPressTile = { bookmark ->
                  viewModel.showContextMenu(
                    WebContextMenuTarget(
                      pageUrl = "",
                      linkUrl = bookmark.url,
                      linkText = bookmark.title,
                      bookmarkId = bookmark.id,
                    )
                  )
                },
              )
            } else {
              EdgeGestureOverlay(
                enabled = !isBrowserFullscreen && !isInPipMode,
                canGoBack = activeTab.canGoBack,
                canGoForward = activeTab.canGoForward,
                onSwipeBack = { viewModel.goBack() },
                onSwipeForward = viewModel::goForward,
                modifier = Modifier.fillMaxSize(),
              ) {
                AndroidView(
                  factory = { ctx -> FrameLayout(ctx) },
                  update = { container ->
                    val wv =
                      viewModel.webViewPool.getOrCreateWebView(
                        tabId = activeTab.id,
                        isIncognito = activeTab.isIncognito,
                        callbacks = viewModel.tabWebCallbacks,
                        fallbackUrl = activeTab.url.takeIf { it.isNotBlank() },
                      )
                    if (container.childCount != 1 || container.getChildAt(0) !== wv) {
                      container.removeAllViews()
                      (wv.parent as? ViewGroup)?.removeView(wv)
                      container.addView(
                        wv,
                        FrameLayout.LayoutParams(
                          ViewGroup.LayoutParams.MATCH_PARENT,
                          ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                      )
                    }
                  },
                  modifier = Modifier.fillMaxSize().testTag("active_webview_container"),
                )
              }

              activeTab.httpsWarning?.let { warning ->
                HttpsWarningOverlay(
                  warning = warning,
                  onTryHttps = { viewModel.tryHttpsInstead(activeTab.id, warning.failedUrl) },
                  onGoBack = { viewModel.dismissHttpsWarning(activeTab.id) },
                  onContinueInsecure = {
                    viewModel.proceedWithInsecureHttp(activeTab.id, warning.fallbackHttpUrl)
                  },
                )
              }
            }

            if (isBrowserFullscreen && fullscreenCustomView == null && !isInPipMode) {
              Surface(
                shape = RoundedCornerShape(100.dp),
                color = Color(0xCC121216),
                border = BorderStroke(1.dp, colors.brandAccent.copy(alpha = 0.65f)),
                shadowElevation = 6.dp,
                modifier =
                  Modifier.align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .clickable { viewModel.toggleBrowserFullscreen(false) }
                    .testTag("exit_fullscreen_button"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.FullscreenExit,
                    contentDescription = "Exit fullscreen",
                    tint = colors.brandAccent,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = "Exit Fullscreen",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                  )
                }
              }
            }
          }
        }
      }
    }

    AnimatedVisibility(visible = activeSheet == BrowserSheet.TAB_SWITCHER && !isInPipMode) {
      TabSwitcherOverlay(
        tabs = tabs,
        activeTabId = activeTab.id,
        onSelectTab = viewModel::selectTab,
        onCloseTab = viewModel::closeTab,
        onCloseAllTabs = viewModel::closeAllTabs,
        onNewTab = { incognito -> viewModel.newTab(isIncognito = incognito) },
        onDismiss = viewModel::closeSheet,
      )
    }

    AnimatedVisibility(visible = mediaState.isVisible && !mediaState.isMinimized) {
      MediaPlayerOverlay(
        state = mediaState,
        controller = mediaController,
        isInPipMode = isInPipMode,
        hasSeenGestureHint = settings.hasSeenPlayerGestureHint,
        onDismissGestureHint = viewModel::markPlayerGestureHintSeen,
        onTogglePlayPause = viewModel.mediaManager::togglePlayPause,
        onSeekTo = viewModel.mediaManager::seekTo,
        onSeekBy = viewModel.mediaManager::seekBy,
        onNextTrack = viewModel.mediaManager::nextTrack,
        onPreviousTrack = viewModel.mediaManager::previousTrack,
        onSelectQueueIndex = viewModel.mediaManager::playQueueIndex,
        onSelectSpeed = viewModel.mediaManager::setPlaybackSpeed,
        onSelectPitch = viewModel.mediaManager::setPlaybackPitch,
        onToggleMute = viewModel.mediaManager::toggleMute,
        onToggleLoop = viewModel.mediaManager::toggleLoop,
        onCycleAbLoop = viewModel.mediaManager::cycleAbLoop,
        onClearAbLoop = viewModel.mediaManager::clearAbLoop,
        onSetSleepTimer = viewModel.mediaManager::setSleepTimer,
        onSelectTrack = viewModel.mediaManager::selectTrack,
        onResetAutoVideoQuality = viewModel.mediaManager::resetAutoVideoQuality,
        onDisableSubtitles = viewModel.mediaManager::disableSubtitles,
        onAttachExternalSubtitle = viewModel.mediaManager::attachExternalSubtitle,
        onSubtitleTextSizeChange = viewModel.mediaManager::setSubtitleTextSizeSp,
        onSubtitleBottomPaddingChange = viewModel.mediaManager::setSubtitleBottomPaddingFraction,
        onResetSubtitleStyle = viewModel.mediaManager::resetSubtitleStyle,
        onCycleResizeMode = viewModel.mediaManager::cycleResizeMode,
        onToggleLandscapeLock = viewModel.mediaManager::toggleLandscapeLock,
        onEnterPip = onEnterPip,
        onMinimize = viewModel.mediaManager::minimizeToMiniPlayer,
        onDownload = {
          mediaState.activeMedia?.let { item ->
            viewModel.downloadMedia(item.url, item.title, item.mimeType)
          }
        },
        onOpenExternal = {
          mediaState.activeMedia?.let { item ->
            viewModel.openInExternalPlayer(item)
          }
        },
        onClose = viewModel.mediaManager::closePlayer,
      )
    }

    fullscreenCustomView?.let { (customView, _) ->
      Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
          factory = { ctx -> FrameLayout(ctx) },
          update = { container ->
            if (container.childCount != 1 || container.getChildAt(0) !== customView) {
              container.removeAllViews()
              (customView.parent as? ViewGroup)?.removeView(customView)
              container.addView(
                customView,
                FrameLayout.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                ),
              )
            }
          },
          modifier = Modifier.fillMaxSize(),
        )
      }
    }

    BrowserSheetHost(
      viewModel = viewModel,
      context = context,
      activeSheet = activeSheet,
      mediaHubInitialTab = mediaHubInitialTab,
      activeTab = activeTab,
      settings = settings,
      bookmarks = bookmarks,
      speedDialItems = speedDialItems,
      downloads = downloads,
      isBookmarked = isBookmarked,
      sessionDataUsedBytes = sessionDataUsedBytes,
      vpnState = vpnState,
      isErasingOnExit = isErasingOnExit,
      onSetErasingOnExit = { isErasingOnExit = it },
      runWithVpnConsent = runWithVpnConsent,
      contextMenuTarget = contextMenuTarget,
      pendingSitePermissionPrompt = pendingSitePermissionPrompt,
      pendingWebDownloadPrompt = pendingWebDownloadPrompt,
    )
  }
}
