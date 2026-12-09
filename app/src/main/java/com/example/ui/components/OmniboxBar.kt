package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BrowserTabState
import com.example.data.SearchEngine
import com.example.ui.theme.LocalNetCruiserColors
import kotlin.math.abs

/**
 * Adaptive omnibox dock rendered as a bottom gesture deck on phones or a clean top bar on
 * tablets/foldables, uniting search-engine switching, security shield, URL entry, and nav controls.
 */
@Composable
fun OmniboxDock(
  tab: BrowserTabState,
  tabCount: Int,
  previousTabTitle: String = "",
  nextTabTitle: String = "",
  searchEngine: SearchEngine,
  adBlockerEnabled: Boolean = true,
  isVpnActive: Boolean,
  showBottomNavControls: Boolean,
  showMediaPill: Boolean = showBottomNavControls,
  onNavigate: (String, SearchEngine?) -> Unit,
  onQueryChange: (String) -> Unit,
  onSelectSearchEngine: (SearchEngine) -> Unit,
  onBack: () -> Unit,
  onForward: () -> Unit = {},
  onReloadOrStop: () -> Unit,
  onHardReload: () -> Unit,
  onHome: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onOpenVpnSheet: () -> Unit,
  onOpenMediaHub: () -> Unit,
  onOpenTabs: () -> Unit,
  onOpenMenu: () -> Unit,
  onTriggerAutofill: () -> Unit = {},
  onShowToast: (String) -> Unit = {},
  onSwipeLeft: () -> Unit = {},
  onSwipeRight: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  val focusManager = LocalFocusManager.current
  val haptics = LocalHapticFeedback.current

  var isFocused by remember { mutableStateOf(false) }
  var isEngineTrayOpen by remember { mutableStateOf(false) }
  var tabSwipeDragX by remember { mutableFloatStateOf(0f) }
  var inputText by remember(tab.id, tab.url, tab.isSpeedDial) {
    mutableStateOf(if (tab.isSpeedDial) "" else tab.url)
  }

  LaunchedEffect(tab.url, tab.isSpeedDial) {
    if (!isFocused) {
      inputText = if (tab.isSpeedDial) "" else tab.url
    }
  }

  val showQuickBar = isFocused || isEngineTrayOpen
  val showFillLoginChip =
    !tab.isSpeedDial && tab.url.isNotBlank() && tab.hasLoginForm && !isFocused
  val deckShape =
    if (showBottomNavControls) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    else RoundedCornerShape(0.dp)

  val handleEngineSelect: (SearchEngine) -> Unit = { chosen ->
    val q = inputText.trim()
    onSelectSearchEngine(chosen)
    if (isFocused && q.isNotEmpty() && q != tab.url.trim()) {
      isFocused = false
      isEngineTrayOpen = false
      focusManager.clearFocus()
      onNavigate(q, chosen)
    } else {
      isEngineTrayOpen = false
    }
  }

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = deckShape,
    color = voltColors.dockSurface,
    border =
      if (showBottomNavControls) BorderStroke(1.dp, voltColors.cardBorder.copy(alpha = 0.7f))
      else null,
    shadowElevation = if (showBottomNavControls) 12.dp else 0.dp,
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      if (showBottomNavControls) {
        OmniboxDragHandle(
          tabCount = tabCount,
          tabSwipeDragX = tabSwipeDragX,
          focusManager = focusManager,
          haptics = haptics,
          onTabSwipeDragXChange = { tabSwipeDragX = it },
          onSwipeLeft = onSwipeLeft,
          onSwipeRight = onSwipeRight,
          onOpenTabs = onOpenTabs,
          onDismissTrayAndFocus = { isEngineTrayOpen = false },
        )

        OmniboxTabPeekBanner(
          visible = tabCount > 1 && abs(tabSwipeDragX) > 18f,
          tabSwipeDragX = tabSwipeDragX,
          previousTabTitle = previousTabTitle,
          nextTabTitle = nextTabTitle,
        )

        AnimatedVisibility(visible = showQuickBar) {
          OmniboxQuickBar(
            activeEngine = searchEngine,
            isFocused = isFocused,
            onSelectEngine = handleEngineSelect,
            onLongPressSetDefault = { chosen ->
              onSelectSearchEngine(chosen)
              onShowToast("Default search: ${chosen.displayName}")
            },
            onCloseTray = { isEngineTrayOpen = false },
          )
        }

        AnimatedVisibility(visible = showFillLoginChip) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.End,
          ) {
            FillLoginChip(onClick = onTriggerAutofill)
          }
        }
      }

      if (tab.isLoading) {
        LinearProgressIndicator(
          progress = { (tab.progress / 100f).coerceIn(0.06f, 1f) },
          modifier = Modifier.fillMaxWidth().height(2.5.dp),
          color = voltColors.brandAccent,
          trackColor = voltColors.cardSurface,
        )
      }

      Row(
        modifier =
          Modifier.fillMaxWidth()
            .padding(
              start = 10.dp,
              end = 10.dp,
              top = if (showBottomNavControls) 0.dp else 6.dp,
              bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        OmniboxAddressCapsule(
          tab = tab,
          searchEngine = searchEngine,
          adBlockerEnabled = adBlockerEnabled,
          inputText = inputText,
          isFocused = isFocused,
          isEngineTrayOpen = isEngineTrayOpen,
          focusManager = focusManager,
          haptics = haptics,
          onInputTextChange = { inputText = it },
          onFocusChange = { isFocused = it },
          onToggleEngineTray = { isEngineTrayOpen = !isEngineTrayOpen },
          onCommitNavigate = { raw ->
            isFocused = false
            isEngineTrayOpen = false
            onNavigate(raw, null)
          },
          onQueryChange = onQueryChange,
          onReloadOrStop = onReloadOrStop,
          onHardReload = onHardReload,
          onOpenSecuritySheet = onOpenSecuritySheet,
        )

        if (!showBottomNavControls && showFillLoginChip) {
          FillLoginChip(onClick = onTriggerAutofill)
        }

        if (showMediaPill) {
          MediaStudioTriggerPill(
            detectedMediaCount = tab.detectedMedia.size,
            onOpenMediaHub = onOpenMediaHub,
          )
        }
      }

      if (!showBottomNavControls) {
        AnimatedVisibility(visible = showQuickBar) {
          OmniboxQuickBar(
            activeEngine = searchEngine,
            isFocused = isFocused,
            onSelectEngine = handleEngineSelect,
            onLongPressSetDefault = { chosen ->
              onSelectSearchEngine(chosen)
              onShowToast("Default search: ${chosen.displayName}")
            },
            onCloseTray = { isEngineTrayOpen = false },
          )
        }
        HorizontalDivider(thickness = 0.5.dp, color = voltColors.cardBorder.copy(alpha = 0.6f))
      }

      if (showBottomNavControls) {
        OmniboxBottomNavRow(
          tab = tab,
          tabCount = tabCount,
          isVpnActive = isVpnActive,
          onBack = onBack,
          onForward = onForward,
          onHome = onHome,
          onOpenTabs = onOpenTabs,
          onOpenVpnSheet = onOpenVpnSheet,
          onOpenMenu = onOpenMenu,
        )
      }
    }
  }
}

@Composable
private fun FillLoginChip(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  val shape = RoundedCornerShape(100.dp)
  Surface(
    shape = shape,
    color = voltColors.brandAccent.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, voltColors.brandAccent.copy(alpha = 0.5f)),
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .clip(shape)
        .clickable(onClick = onClick)
        .testTag("omnibox_fill_login_chip"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = Icons.Default.Password,
        contentDescription = "Fill login",
        tint = voltColors.brandAccent,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = "Fill login",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = voltColors.brandAccent,
        maxLines = 1,
      )
    }
  }
}
