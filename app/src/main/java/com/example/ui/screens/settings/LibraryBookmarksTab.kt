package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalVoltColors

@Composable
internal fun LibraryQuickCommandGrid(
  activeTab: BrowserTabState,
  isBookmarked: Boolean,
  isBrowserFullscreen: Boolean,
  settings: BrowserSettings,
  onForward: () -> Unit,
  onNewPrivateTab: () -> Unit,
  onToggleBookmark: () -> Unit,
  onSharePage: () -> Unit,
  onOpenFindInPage: () -> Unit,
  onToggleDesktopMode: (Boolean) -> Unit,
  onToggleSiteDesktop: () -> Unit,
  onToggleBrowserFullscreen: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onDismiss: () -> Unit,
) {
  val isDesktopActive =
    if (activeTab.isSpeedDial) settings.desktopModeEnabled
    else (activeTab.siteDesktopOverride ?: settings.desktopModeEnabled)

  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CommandGridTile(
        icon = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
        label = if (isBookmarked) "Saved" else "Bookmark",
        enabled = !activeTab.isSpeedDial,
        isActive = isBookmarked,
        onClick = {
          onToggleBookmark()
          onDismiss()
        },
        modifier = Modifier.weight(1f),
      )
      CommandGridTile(
        icon = Icons.Default.FindInPage,
        label = "Find",
        enabled = !activeTab.isSpeedDial,
        onClick = {
          onDismiss()
          onOpenFindInPage()
        },
        modifier = Modifier.weight(1f),
      )
      CommandGridTile(
        icon = Icons.AutoMirrored.Filled.ArrowForward,
        label = "Forward",
        enabled = activeTab.canGoForward || (activeTab.isSpeedDial && activeTab.url.isNotBlank()),
        onClick = {
          onDismiss()
          onForward()
        },
        modifier = Modifier.weight(1f).testTag("menu_forward_button"),
      )
      CommandGridTile(
        icon = Icons.Default.DesktopWindows,
        label = "Desktop",
        enabled = true,
        isActive = isDesktopActive,
        onClick = {
          if (activeTab.isSpeedDial) {
            onToggleDesktopMode(!settings.desktopModeEnabled)
          } else {
            onToggleSiteDesktop()
          }
          onDismiss()
        },
        modifier = Modifier.weight(1f).testTag("menu_desktop_mode_button"),
      )
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CommandGridTile(
        icon = if (isBrowserFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
        label = if (isBrowserFullscreen) "Exit Full" else "Fullscreen",
        enabled = true,
        isActive = isBrowserFullscreen,
        onClick = {
          onDismiss()
          onToggleBrowserFullscreen()
        },
        modifier = Modifier.weight(1f).testTag("menu_fullscreen_button"),
      )
      CommandGridTile(
        icon = Icons.Default.Share,
        label = "Share",
        enabled = !activeTab.isSpeedDial,
        onClick = {
          onDismiss()
          onSharePage()
        },
        modifier = Modifier.weight(1f),
      )
      CommandGridTile(
        icon = Icons.Outlined.VisibilityOff,
        label = "Private",
        enabled = true,
        onClick = {
          onDismiss()
          onNewPrivateTab()
        },
        modifier = Modifier.weight(1f).testTag("menu_new_private_tab_button"),
      )
      CommandGridTile(
        icon = Icons.Default.Shield,
        label = "Shield",
        enabled = true,
        onClick = {
          onDismiss()
          onOpenSecuritySheet()
        },
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
internal fun LibraryBookmarksTab(
  bookmarks: List<BookmarkEntity>,
  onOpenUrl: (String) -> Unit,
  onDeleteBookmark: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (bookmarks.isEmpty()) {
      item {
        Text(
          text = "No bookmarks saved yet. Tap Bookmark while viewing any page.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    items(bookmarks, key = { it.id }) { bm ->
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = voltColors.cardSurface,
        border = BorderStroke(1.dp, voltColors.cardBorder),
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
              onOpenUrl(bm.url)
              onDismiss()
            },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier =
              Modifier.size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(voltColors.brandAccent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = bm.title.firstOrNull()?.uppercaseChar()?.toString() ?: "B",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = voltColors.brandAccent,
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = bm.title,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = bm.url,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          IconButton(onClick = { onDeleteBookmark(bm.id) }) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "Delete bookmark",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CommandGridTile(
  icon: ImageVector,
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  isActive: Boolean = false,
) {
  val voltColors = LocalVoltColors.current
  val activeTint = voltColors.brandAccent
  Surface(
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    color = if (isActive) activeTint.copy(alpha = 0.15f) else voltColors.cardSurface,
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isActive) activeTint.copy(alpha = 0.55f) else voltColors.cardBorder,
      ),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint =
          when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            isActive -> activeTint
            else -> MaterialTheme.colorScheme.onSurface
          },
        modifier = Modifier.size(19.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color =
          if (enabled) MaterialTheme.colorScheme.onSurface
          else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
