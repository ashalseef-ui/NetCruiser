package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.SearchEngine
import com.example.ui.components.formatCompactDataCounter
import com.example.ui.theme.LocalVoltColors

/**
 * Modal drawer-sheet housing quick page actions (Bookmark, Find, Desktop, Fullscreen, Share,
 * Privacy), saved bookmarks, appearance theme selector, Data Saver toggle, and search engine picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibrarySettingsSheet(
  activeTab: BrowserTabState,
  isBookmarked: Boolean,
  isBrowserFullscreen: Boolean,
  sessionDataUsedBytes: Long,
  settings: BrowserSettings,
  bookmarks: List<BookmarkEntity>,
  onToggleBookmark: () -> Unit,
  onSharePage: () -> Unit,
  onOpenFindInPage: () -> Unit,
  onToggleDesktopMode: (Boolean) -> Unit,
  onToggleBrowserFullscreen: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onRequestExit: () -> Unit,
  onOpenUrl: (String) -> Unit,
  onDeleteBookmark: (Long) -> Unit,
  onToggleLiteMode: (Boolean) -> Unit,
  onSelectSearchEngine: (SearchEngine) -> Unit,
  onSelectThemeMode: (AppThemeMode) -> Unit,
  onDismiss: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by remember { mutableIntStateOf(0) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().heightIn(min = 440.dp, max = 690.dp).padding(bottom = 16.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(100.dp),
          color = voltColors.cardSurface,
          border = BorderStroke(1.dp, voltColors.cardBorder),
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(100.dp))
              .clickable {
                onDismiss()
                onOpenSecuritySheet()
              }
              .testTag("nav_data_usage_counter"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Default.DataUsage,
              contentDescription = null,
              tint = voltColors.brandAccent,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Session ${formatCompactDataCounter(sessionDataUsedBytes)}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        Surface(
          shape = RoundedCornerShape(100.dp),
          color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(100.dp))
              .clickable {
                onDismiss()
                onRequestExit()
              }
              .testTag("nav_exit_button"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Default.PowerSettingsNew,
              contentDescription = "Exit & Erase Everything",
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Exit & Erase",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      LibraryQuickCommandGrid(
        activeTab = activeTab,
        isBookmarked = isBookmarked,
        isBrowserFullscreen = isBrowserFullscreen,
        settings = settings,
        onToggleBookmark = onToggleBookmark,
        onSharePage = onSharePage,
        onOpenFindInPage = onOpenFindInPage,
        onToggleDesktopMode = onToggleDesktopMode,
        onToggleBrowserFullscreen = onToggleBrowserFullscreen,
        onOpenSecuritySheet = onOpenSecuritySheet,
        onDismiss = onDismiss,
      )

      Spacer(modifier = Modifier.height(6.dp))

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = voltColors.cardSurface,
        border = BorderStroke(1.dp, voltColors.cardBorder),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          listOf("Bookmarks (${bookmarks.size})", "Engine & Theme").forEachIndexed { idx, label ->
            val selected = selectedTab == idx
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = if (selected) voltColors.brandAccent else Color.Transparent,
              modifier =
                Modifier.weight(1f)
                  .clip(RoundedCornerShape(12.dp))
                  .clickable { selectedTab = idx },
            ) {
              Box(
                modifier = Modifier.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelLarge,
                  color =
                    if (selected) voltColors.onBrandAccent
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }

      when (selectedTab) {
        0 -> LibraryBookmarksTab(bookmarks, onOpenUrl, onDeleteBookmark, onDismiss)
        else -> LibrarySettingsTab(settings, onToggleLiteMode, onSelectThemeMode, onSelectSearchEngine)
      }
    }
  }
}
