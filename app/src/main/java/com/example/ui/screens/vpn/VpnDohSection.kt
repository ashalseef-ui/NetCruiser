package com.example.ui.screens.vpn

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalVoltColors
import com.example.vpn.DohProvider
import com.example.vpn.VpnTunnelState
import com.example.vpn.WireGuardMode

@Composable
internal fun VpnStatusBanner(state: VpnTunnelState) {
  val voltColors = LocalVoltColors.current
  val bannerTint =
    if (state.isAnyProtectionActive) voltColors.emeraldShield else voltColors.brandAccent
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = bannerTint.copy(alpha = 0.10f),
    border = BorderStroke(1.dp, bannerTint.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(40.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(bannerTint.copy(alpha = 0.18f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (state.isWireGuardActive) Icons.Default.Shield else Icons.Default.Public,
            contentDescription = null,
            tint = bannerTint,
          )
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Network & Tunnel",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (state.currentExitCountry.isNotBlank())
                "Exit: ${state.currentExitIp} (${state.currentExitCountry})"
              else "Exit: ${state.currentExitIp}",
            style = MaterialTheme.typography.bodySmall,
            color =
              if (state.isAnyProtectionActive) voltColors.emeraldShield
              else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Surface(
          shape = RoundedCornerShape(100.dp),
          color =
            if (state.isAnyProtectionActive) voltColors.emeraldShield.copy(alpha = 0.18f)
            else voltColors.cardSurface,
        ) {
          Text(
            text =
              when {
                state.isWireGuardActive && state.wireGuardMode == WireGuardMode.WARP_FREE -> "WARP ON"
                state.isWireGuardActive -> "WG ON"
                state.isAutoProxyActive -> "PROXY ON"
                state.isDnsVpnActive -> "DoH ON"
                else -> "DIRECT"
              },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color =
              if (state.isAnyProtectionActive) voltColors.emeraldShield
              else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }
      state.statusMessage?.let { msg ->
        Text(
          text = msg,
          style = MaterialTheme.typography.labelSmall,
          color = voltColors.amberAccent,
        )
      }
    }
  }
}

@Composable
internal fun EncryptedDnsSectionCard(
  state: VpnTunnelState,
  settings: BrowserSettings,
  showDetails: Boolean,
  onToggleDetails: () -> Unit,
  onToggleDnsVpn: (Boolean) -> Unit,
  onToggleAutoDnsVpnOnLaunch: (Boolean) -> Unit,
  onSelectDohProvider: (DohProvider) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = voltColors.cardSurface,
    border =
      BorderStroke(
        1.dp,
        if (state.isDnsVpnActive) voltColors.emeraldShield.copy(alpha = 0.65f)
        else voltColors.cardBorder,
      ),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(38.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(
                if (state.isDnsVpnActive) voltColors.emeraldShield.copy(alpha = 0.18f)
                else voltColors.brandAccent.copy(alpha = 0.14f)
              ),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            tint = if (state.isDnsVpnActive) voltColors.emeraldShield else voltColors.brandAccent,
            modifier = Modifier.size(20.dp),
          )
        }
        Column(
          modifier =
            Modifier.weight(1f)
              .clip(RoundedCornerShape(8.dp))
              .clickable(onClick = onToggleDetails),
        ) {
          Text(
            text = "Encrypted DNS (DoH) VPN",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (state.isDnsVpnActive)
                "${state.activeDohProvider.displayName} • ${state.queriesEncrypted} queries (${state.lastDnsLatencyMs}ms)"
              else "${state.activeDohProvider.displayName} • ${DohProvider.entries.size} resolvers",
            style = MaterialTheme.typography.labelSmall,
            color =
              if (state.isDnsVpnActive) voltColors.emeraldShield
              else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = onToggleDetails,
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Icon(
            imageVector = if (showDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = "Expand DoH DNS resolvers",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = state.isDnsVpnActive,
          onCheckedChange = onToggleDnsVpn,
          modifier = Modifier.testTag("dns_vpn_switch"),
        )
      }

      AnimatedVisibility(visible = showDetails) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          HorizontalDivider(color = voltColors.cardBorder.copy(alpha = 0.7f))

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Auto-start DoH DNS on startup",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(1f),
            )
            Switch(
              checked = settings.autoDnsVpnOnLaunchEnabled,
              onCheckedChange = onToggleAutoDnsVpnOnLaunch,
              modifier = Modifier.testTag("auto_vpn_startup_switch"),
            )
          }

          DohProvider.entries.forEach { provider ->
            val selected = state.activeDohProvider == provider
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .background(
                    if (selected) voltColors.brandAccent.copy(alpha = 0.14f)
                    else voltColors.cardElevatedSurface
                  )
                  .border(
                    width = 1.dp,
                    color =
                      if (selected) voltColors.brandAccent.copy(alpha = 0.55f)
                      else Color.Transparent,
                    shape = RoundedCornerShape(12.dp),
                  )
                  .clickable { onSelectDohProvider(provider) }
                  .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = provider.displayName,
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = provider.subtitle,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (selected) {
                Icon(
                  imageVector = Icons.Default.CheckCircle,
                  contentDescription = "Selected resolver",
                  tint = voltColors.brandAccent,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}
