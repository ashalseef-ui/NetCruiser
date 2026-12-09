package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.components.extractHost
import com.example.ui.components.formatBytes
import com.example.ui.screens.common.SettingToggleRow
import com.example.ui.theme.AlabasterCanvas
import com.example.ui.theme.AlabasterCoral
import com.example.ui.theme.EmberCoral
import com.example.ui.theme.GraphiteCanvas
import com.example.ui.theme.LocalNetCruiserColors

/**
 * Dedicated Settings sheet uniting Data Saver & Media Compatibility Mode, Desktop Mode (global +
 * per-site override), Appearance theme, and privacy summary without duplicating the omnibox search
 * engine picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
  activeTab: BrowserTabState,
  settings: BrowserSettings,
  onToggleLiteMode: (Boolean) -> Unit,
  onToggleSiteMediaBypass: () -> Unit,
  onToggleDesktopMode: (Boolean) -> Unit,
  onToggleSiteDesktop: () -> Unit,
  onSelectThemeMode: (AppThemeMode) -> Unit,
  onDismiss: () -> Unit,
) {
  val voltColors = LocalNetCruiserColors.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val siteHost = if (activeTab.isSpeedDial) "" else extractHost(activeTab.url)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().heightIn(min = 380.dp, max = 690.dp).padding(bottom = 16.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Settings",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("settings_close_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Close Settings",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = voltColors.cardSurface,
            border = BorderStroke(1.dp, voltColors.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
              Text(
                text = "Data & Media",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = voltColors.brandAccent,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
              )
              SettingToggleRow(
                icon = Icons.Default.Speed,
                title = "Super Data Saver Mode",
                subtitle =
                  "Skip remote images & webfonts • Saved so far: ${formatBytes(settings.cumulativeBytesSaved)}",
                checked = settings.liteModeEnabled,
                onCheckedChange = onToggleLiteMode,
                switchTag = "data_saver_switch",
              )
              HorizontalDivider(color = voltColors.cardBorder.copy(alpha = 0.6f))
              SettingToggleRow(
                icon = Icons.Default.VideoSettings,
                title = "Media Compatibility Mode",
                subtitle =
                  when {
                    activeTab.isSpeedDial ->
                      "Open any website to bypass custom JS hooks when video players stall"
                    activeTab.isMediaCompatBypassEnabled ->
                      "Active for $siteHost — minimal interception for embedded streams"
                    else ->
                      "Off for $siteHost — toggle on if embedded video players fail to load"
                  },
                checked = activeTab.isMediaCompatBypassEnabled,
                enabled = !activeTab.isSpeedDial,
                onCheckedChange = { onToggleSiteMediaBypass() },
                switchTag = "site_media_bypass_switch",
              )
            }
          }
        }

        item {
          val resolvedSiteDesktop =
            if (activeTab.isSpeedDial) settings.desktopModeEnabled
            else (activeTab.siteDesktopOverride ?: settings.desktopModeEnabled)
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = voltColors.cardSurface,
            border = BorderStroke(1.dp, voltColors.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
              Text(
                text = "Desktop Mode",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = voltColors.brandAccent,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
              )
              SettingToggleRow(
                icon = Icons.Default.DesktopWindows,
                title = "Default Desktop Layout",
                subtitle = "Request desktop sites by default across tabs without a host override",
                checked = settings.desktopModeEnabled,
                onCheckedChange = onToggleDesktopMode,
                switchTag = "global_desktop_mode_switch",
              )
              HorizontalDivider(color = voltColors.cardBorder.copy(alpha = 0.6f))
              SettingToggleRow(
                icon = Icons.Default.DesktopWindows,
                title = "Per-Site Desktop Override",
                subtitle =
                  when {
                    activeTab.isSpeedDial -> "Open any website to override desktop layout per host"
                    activeTab.siteDesktopOverride == true -> "Pinned to Desktop on $siteHost"
                    activeTab.siteDesktopOverride == false -> "Pinned to Mobile on $siteHost"
                    else -> "Following global default on $siteHost"
                  },
                checked = resolvedSiteDesktop,
                enabled = !activeTab.isSpeedDial,
                onCheckedChange = { onToggleSiteDesktop() },
                switchTag = "site_desktop_switch",
              )
            }
          }
        }

        item {
          Text(
            text = "Appearance",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            AppThemeMode.entries.forEach { mode ->
              val selected = settings.themeMode == mode
              val bgSwatch =
                if (mode == AppThemeMode.CYBER_OBSIDIAN) GraphiteCanvas else AlabasterCanvas
              val accentSwatch =
                if (mode == AppThemeMode.CYBER_OBSIDIAN) EmberCoral else AlabasterCoral
              val cardShape = RoundedCornerShape(16.dp)

              Surface(
                shape = cardShape,
                color =
                  if (selected) voltColors.brandAccent.copy(alpha = 0.14f)
                  else voltColors.cardSurface,
                border =
                  BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) voltColors.brandAccent else voltColors.cardBorder,
                  ),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .minimumInteractiveComponentSize()
                    .clip(cardShape)
                    .clickable { onSelectThemeMode(mode) }
                    .testTag("settings_theme_${mode.name.lowercase()}"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Box(
                    modifier =
                      Modifier.size(22.dp)
                        .clip(CircleShape)
                        .background(bgSwatch),
                    contentAlignment = Alignment.Center,
                  ) {
                    Box(
                      modifier =
                        Modifier.size(10.dp)
                          .clip(CircleShape)
                          .background(accentSwatch)
                    )
                  }
                  Text(
                    text = mode.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  if (selected) {
                    Icon(
                      imageVector = Icons.Default.Check,
                      contentDescription = "Selected",
                      tint = voltColors.brandAccent,
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              }
            }
          }
        }

        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = voltColors.emeraldShield.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, voltColors.emeraldShield.copy(alpha = 0.35f)),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "Private by Default",
                style = MaterialTheme.typography.titleSmall,
                color = voltColors.emeraldShield,
              )
              Text(
                text =
                  "Browsing history is never kept, Private tabs stay off-disk, and Exit & Erase wipes session caches (with an optional full reset).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}
