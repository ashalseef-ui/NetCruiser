package com.example.ui.screens.security

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.ublock.AdBlockLevel
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.components.extractHost
import com.example.ui.components.formatBytes
import com.example.ui.screens.common.SettingToggleRow
import com.example.ui.screens.common.TelemetryCard
import com.example.ui.theme.LocalNetCruiserColors

/**
 * Modal bottom sheet presenting active connection security telemetry, unified AdBlocker protection
 * level, global privacy toggles, per-host security overrides (AdBlocker pause, JavaScript),
 * and instant session wipes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityTelemetrySheet(
  tab: BrowserTabState,
  settings: BrowserSettings,
  sessionDataUsedBytes: Long = 0L,
  isUpdatingFilterLists: Boolean = false,
  onSelectAdBlockLevel: (AdBlockLevel) -> Unit = {},
  onSaveCustomFilters: (String) -> Unit = {},
  onUpdateFilterLists: (String) -> Unit = {},
  onToggleHttpsOnly: (Boolean) -> Unit,
  onToggleDarkWeb: (Boolean) -> Unit,
  onToggleSiteAdBlockPause: () -> Unit = {},
  onToggleSiteJs: () -> Unit = {},
  onResetSiteSettings: () -> Unit = {},
  onClearSitePermissions: () -> Unit = {},
  onWipeSessionNow: () -> Unit,
  onDismiss: () -> Unit,
) {
  val ncColors = LocalNetCruiserColors.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val siteHost = if (tab.isSpeedDial) "" else extractHost(tab.url)
  val isAdShieldActive = settings.ublockEnabled && !tab.isAdBlockPausedForSite

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      val isSecureState = tab.isSpeedDial || tab.isSecure
      val stateTint = if (isSecureState) ncColors.emeraldShield else ncColors.amberAccent
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = stateTint.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, stateTint.copy(alpha = 0.35f)),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(
            modifier =
              Modifier.size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(stateTint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = if (isSecureState) Icons.Default.Lock else Icons.Default.Warning,
              contentDescription = null,
              tint = stateTint,
              modifier = Modifier.size(22.dp),
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text =
                when {
                  tab.isSpeedDial -> "Ready & Protected"
                  tab.isSecure -> "Encrypted HTTPS Connection"
                  else -> "Unencrypted HTTP Page"
                },
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                when {
                  tab.isSpeedDial && tab.isIncognito ->
                    "Private tab • Ephemeral workspace • Recents screen protected"
                  tab.isSpeedDial ->
                    "No browsing history • Ephemeral workspace"
                  tab.isIncognito ->
                    "$siteHost • Private tab (Recents capture blocked)"
                  else ->
                    "$siteHost • Standard tab"
                },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        TelemetryCard(
          label = if (tab.isSpeedDial) "ADS BLOCKED" else "PAGE BLOCKED",
          value =
            if (tab.isSpeedDial) "${settings.cumulativeTrackersBlocked}"
            else "${tab.trackersBlockedOnPage}",
          tint = if (isAdShieldActive) ncColors.emeraldShield else ncColors.amberAccent,
          modifier = Modifier.weight(1f),
        )
        TelemetryCard(
          label = "SESSION DATA",
          value = formatBytes(sessionDataUsedBytes),
          tint = ncColors.amberAccent,
          modifier = Modifier.weight(1f),
        )
      }

      UBlockShieldCard(
        tab = tab,
        siteHost = siteHost,
        settings = settings,
        isUpdatingFilters = isUpdatingFilterLists,
        onSelectLevel = onSelectAdBlockLevel,
        onSaveCustomFilters = onSaveCustomFilters,
        onUpdateFilterLists = onUpdateFilterLists,
      )

      Surface(
        shape = RoundedCornerShape(20.dp),
        color = ncColors.cardSurface,
        border = BorderStroke(1.dp, ncColors.cardBorder),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
          SettingToggleRow(
            icon = Icons.Default.Lock,
            title = "HTTPS-Only Mode",
            subtitle = "Upgrade http:// links to https:// and warn if unavailable",
            checked = settings.httpsOnlyEnabled,
            onCheckedChange = onToggleHttpsOnly,
            switchTag = "https_only_switch",
          )
          HorizontalDivider(color = ncColors.cardBorder.copy(alpha = 0.6f))
          SettingToggleRow(
            icon = Icons.Default.DarkMode,
            title = "Dark Web Rendering",
            subtitle = "Apply automatic dark mode to bright web pages",
            checked = settings.darkWebEnabled,
            onCheckedChange = onToggleDarkWeb,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(20.dp),
        color = ncColors.cardSurface,
        border = BorderStroke(1.dp, ncColors.cardBorder),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                if (tab.isSpeedDial) "Per-Site Controls" else "Site Controls • $siteHost",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
              color = ncColors.brandAccent,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            if (!tab.isSpeedDial &&
              (!tab.siteJsEnabled ||
                tab.siteDesktopOverride != null ||
                tab.isMediaCompatBypassEnabled ||
                tab.isAdBlockPausedForSite)
            ) {
              TextButton(
                onClick = onResetSiteSettings,
                modifier = Modifier.testTag("reset_site_settings_button"),
              ) {
                Text("Reset site")
              }
            }
          }
          SettingToggleRow(
            icon = Icons.Default.Block,
            title = "AdBlocker on This Site",
            subtitle =
              when {
                tab.isSpeedDial -> "Open any website to allow ads on a specific host"
                tab.isAdBlockPausedForSite -> "Paused for $siteHost (site allowlisted)"
                !settings.ublockEnabled -> "Global AdBlocker is currently Off"
                else -> "${settings.adBlockLevel.displayName} protection on $siteHost"
              },
            checked = !tab.isAdBlockPausedForSite && settings.ublockEnabled,
            enabled = !tab.isSpeedDial && settings.ublockEnabled,
            onCheckedChange = { onToggleSiteAdBlockPause() },
            switchTag = "site_adblock_switch",
          )
          HorizontalDivider(color = ncColors.cardBorder.copy(alpha = 0.6f))
          SettingToggleRow(
            icon = Icons.Default.Code,
            title = "JavaScript Execution",
            subtitle =
              when {
                tab.isSpeedDial -> "Open any website to allow or block scripts per host"
                tab.siteJsEnabled -> "Allowed for $siteHost"
                else -> "Blocked for $siteHost (strict static mode)"
              },
            checked = tab.siteJsEnabled,
            enabled = !tab.isSpeedDial,
            onCheckedChange = { onToggleSiteJs() },
            switchTag = "site_js_switch",
          )
        }
      }

      OutlinedButton(
        onClick = onClearSitePermissions,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_site_permissions_button"),
      ) {
        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Reset Saved Site Permissions (Camera, Mic, Location)")
      }

      OutlinedButton(
        onClick = {
          onWipeSessionNow()
          onDismiss()
        },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("wipe_session_button"),
      ) {
        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Wipe Active Session Cookies & Cache")
      }

      Spacer(modifier = Modifier.height(10.dp))
    }
  }
}
