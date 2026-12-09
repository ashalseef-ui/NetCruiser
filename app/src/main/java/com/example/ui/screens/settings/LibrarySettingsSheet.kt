package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState

/**
 * Compact Browser Menu sheet containing quick page actions only (plus contextual Fill login).
 * Settings lives in its own dedicated [SettingsSheet].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
  activeTab: BrowserTabState,
  isBookmarked: Boolean,
  settings: BrowserSettings,
  onNewPrivateTab: () -> Unit,
  onForward: () -> Unit,
  onToggleBookmark: () -> Unit,
  onPinToStart: () -> Unit,
  onOpenFindInPage: () -> Unit,
  onToggleDesktopMode: (Boolean) -> Unit,
  onToggleSiteDesktop: () -> Unit,
  onOpenDownloads: () -> Unit,
  onOpenSettings: () -> Unit,
  onRequestExit: () -> Unit,
  onTriggerAutofill: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
    ) {
      Text(
        text = "Menu",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
      )

      BrowserMenuQuickGrid(
        activeTab = activeTab,
        isBookmarked = isBookmarked,
        settings = settings,
        onNewPrivateTab = onNewPrivateTab,
        onForward = onForward,
        onToggleBookmark = onToggleBookmark,
        onPinToStart = onPinToStart,
        onOpenFindInPage = onOpenFindInPage,
        onToggleDesktopMode = onToggleDesktopMode,
        onToggleSiteDesktop = onToggleSiteDesktop,
        onOpenDownloads = onOpenDownloads,
        onOpenSettings = onOpenSettings,
        onRequestExit = onRequestExit,
        onTriggerAutofill = onTriggerAutofill,
        onDismiss = onDismiss,
      )
    }
  }
}
