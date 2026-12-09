package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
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
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalNetCruiserColors

/**
 * 3x3 quick page actions grid inside Browser Menu plus the contextual Fill login shortcut on
 * loaded web pages.
 */
@Composable
internal fun BrowserMenuQuickGrid(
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
  onTriggerAutofill: () -> Unit = {},
  onDismiss: () -> Unit,
) {
  val isDesktopActive =
    if (activeTab.isSpeedDial) settings.desktopModeEnabled
    else (activeTab.siteDesktopOverride ?: settings.desktopModeEnabled)
  val canActOnPage = !activeTab.isSpeedDial && activeTab.url.isNotBlank()

  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CommandGridTile(
        icon = Icons.Outlined.VisibilityOff,
        label = "New Private Tab",
        enabled = true,
        onClick = {
          onDismiss()
          onNewPrivateTab()
        },
        modifier = Modifier.weight(1f).testTag("menu_new_private_tab_button"),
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
        icon = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
        label = if (isBookmarked) "Bookmarked" else "Bookmark",
        enabled = canActOnPage,
        isActive = isBookmarked,
        onClick = {
          onToggleBookmark()
          onDismiss()
        },
        modifier = Modifier.weight(1f).testTag("menu_bookmark_button"),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CommandGridTile(
        icon = Icons.Default.PushPin,
        label = "Pin to Start",
        enabled = true,
        onClick = {
          onDismiss()
          onPinToStart()
        },
        modifier = Modifier.weight(1f).testTag("menu_pin_to_start_button"),
      )
      CommandGridTile(
        icon = Icons.Default.FindInPage,
        label = "Find in page",
        enabled = canActOnPage,
        onClick = {
          onDismiss()
          onOpenFindInPage()
        },
        modifier = Modifier.weight(1f).testTag("menu_find_in_page_button"),
      )
      CommandGridTile(
        icon = Icons.Default.DesktopWindows,
        label = "Desktop Site",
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
        icon = Icons.Default.Download,
        label = "Downloads",
        enabled = true,
        onClick = {
          onOpenDownloads()
        },
        modifier = Modifier.weight(1f).testTag("menu_downloads_button"),
      )
      CommandGridTile(
        icon = Icons.Default.Settings,
        label = "Settings",
        enabled = true,
        onClick = {
          onOpenSettings()
        },
        modifier = Modifier.weight(1f).testTag("menu_settings_button"),
      )
      CommandGridTile(
        icon = Icons.Default.PowerSettingsNew,
        label = "Exit & Erase",
        enabled = true,
        isDestructive = true,
        onClick = {
          onRequestExit()
        },
        modifier = Modifier.weight(1f).testTag("nav_exit_button"),
      )
    }

    if (canActOnPage) {
      val voltColors = LocalNetCruiserColors.current
      val isHighlighted = activeTab.hasLoginForm
      val pillShape = RoundedCornerShape(14.dp)
      Surface(
        shape = pillShape,
        color =
          if (isHighlighted) voltColors.brandAccent.copy(alpha = 0.14f)
          else voltColors.cardSurface,
        border =
          BorderStroke(
            width = 1.dp,
            color =
              if (isHighlighted) voltColors.brandAccent.copy(alpha = 0.55f)
              else voltColors.cardBorder,
          ),
        modifier =
          Modifier.fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(pillShape)
            .clickable {
              onDismiss()
              onTriggerAutofill()
            }
            .testTag("menu_fill_login_button"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Password,
            contentDescription = "Fill login",
            tint = if (isHighlighted) voltColors.brandAccent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = "Fill login",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color =
              if (isHighlighted) voltColors.brandAccent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
          )
          Text(
            text = if (isHighlighted) "Login form detected" else "Page autofill",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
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
  isDestructive: Boolean = false,
) {
  val voltColors = LocalNetCruiserColors.current
  val activeTint = if (isDestructive) MaterialTheme.colorScheme.error else voltColors.brandAccent
  val containerColor =
    when {
      isDestructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
      isActive -> activeTint.copy(alpha = 0.15f)
      else -> voltColors.cardSurface
    }
  val borderColor =
    when {
      isDestructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
      isActive -> activeTint.copy(alpha = 0.55f)
      else -> voltColors.cardBorder
    }

  Surface(
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    color = containerColor,
    border = BorderStroke(width = 1.dp, color = borderColor),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint =
          when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            isDestructive -> MaterialTheme.colorScheme.error
            isActive -> activeTint
            else -> MaterialTheme.colorScheme.onSurface
          },
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color =
          when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            isDestructive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
          },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
