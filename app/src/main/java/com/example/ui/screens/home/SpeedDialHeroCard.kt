package com.example.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalNetCruiserColors

/** Compact Start Page status card with Shield and Tunnel quick pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeedDialHeroCard(
  isIncognito: Boolean,
  isLight: Boolean,
  isWideScreen: Boolean,
  settings: BrowserSettings,
  isVpnActive: Boolean,
  onOpenSecuritySheet: () -> Unit,
  onOpenVpnSheet: () -> Unit,
) {
  val colors = LocalNetCruiserColors.current
  val shieldEnabled = settings.ublockEnabled

  val shieldLabel =
    when {
      !shieldEnabled -> "Shield Off"
      settings.cumulativeTrackersBlocked > 0 ->
        "${settings.adBlockLevel.displayName} • ${settings.cumulativeTrackersBlocked} blocked"
      else -> "${settings.adBlockLevel.displayName} Shield"
    }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = colors.cardSurface,
    border = BorderStroke(1.dp, colors.cardBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text =
          when {
            isIncognito -> "Private tab • Cookies and disk cache stay cleared."
            isWideScreen -> "Ads blocked automatically • Search above or tap a pinned site."
            else -> "Ads blocked automatically • Use the bar below or tap a pinned site."
          },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        HeroStatusPill(
          icon = Icons.Default.Shield,
          label = shieldLabel,
          active = shieldEnabled,
          activeTint = colors.emeraldShield,
          inactiveTint = colors.amberAccent,
          isLight = isLight,
          onClick = onOpenSecuritySheet,
          modifier = Modifier.testTag("home_adblocker_tile"),
        )

        HeroStatusPill(
          icon = Icons.Default.Public,
          label = if (isVpnActive) "Tunnel On" else "Network",
          active = isVpnActive,
          activeTint = colors.emeraldShield,
          inactiveTint =
            if (isLight) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
          isLight = isLight,
          onClick = onOpenVpnSheet,
          modifier = Modifier.testTag("home_vpn_tunnel_pill"),
        )
      }
    }
  }
}

@Composable
private fun HeroStatusPill(
  icon: ImageVector,
  label: String,
  active: Boolean,
  activeTint: Color,
  inactiveTint: Color,
  isLight: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = LocalNetCruiserColors.current
  val tint = if (active) activeTint else inactiveTint
  Surface(
    shape = RoundedCornerShape(100.dp),
    color = if (active) tint.copy(alpha = 0.16f) else colors.pillSurface,
    border =
      BorderStroke(
        1.dp,
        if (active) tint.copy(alpha = 0.48f) else colors.pillBorder,
      ),
    modifier =
      modifier
        .heightIn(min = 48.dp)
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(100.dp))
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color =
          when {
            active -> tint
            isLight -> MaterialTheme.colorScheme.onSurface
            else -> Color.White
          },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
