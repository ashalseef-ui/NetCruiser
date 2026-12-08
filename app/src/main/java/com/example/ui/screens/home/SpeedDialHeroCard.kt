package com.example.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BrowserSettings
import com.example.ui.components.formatBytes
import com.example.ui.theme.LocalVoltColors

/** Compact atmospheric Start Page status banner with Shield and Tunnel quick pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeedDialHeroCard(
  isIncognito: Boolean,
  isLight: Boolean,
  settings: BrowserSettings,
  isVpnActive: Boolean,
  onOpenSecuritySheet: () -> Unit,
  onOpenVpnSheet: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val activeSolutions = settings.activeAdBlockSolutionsCount
  val shieldEnabled = settings.ublockEnabled && activeSolutions > 0

  val shieldLabel =
    when {
      !shieldEnabled -> "Shield Off"
      settings.cumulativeTrackersBlocked > 0 -> "Shield • ${settings.cumulativeTrackersBlocked} blocked"
      else -> "Shield On"
    }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = voltColors.cardSurface,
    border = BorderStroke(1.dp, voltColors.cardBorder),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      if (!isLight) {
        Image(
          painter = painterResource(id = R.drawable.img_speed_dial_hero),
          contentDescription = "NetCruiser architectural prism banner",
          contentScale = ContentScale.Crop,
          alpha = 0.65f,
          modifier = Modifier.matchParentSize(),
        )
        Box(
          modifier =
            Modifier.matchParentSize()
              .background(
                Brush.verticalGradient(colors = listOf(Color(0x550D0D10), Color(0xEC0D0D10)))
              )
        )
      } else {
        Box(
          modifier =
            Modifier.matchParentSize()
              .background(
                Brush.linearGradient(colors = listOf(Color(0xFFFFFFFF), Color(0xFFF3EFE6)))
              )
        )
      }

      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Text(
            text =
              if (isIncognito) "Off-the-Record Workspace"
              else "Browse Without Friction",
            style = MaterialTheme.typography.headlineSmall,
            color = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White,
          )
          Text(
            text =
              if (isIncognito) "Cookies and disk cache stay cleared for this tab."
              else "Ads blocked automatically • Use the bar below or tap a pinned site.",
            style = MaterialTheme.typography.bodySmall,
            color =
              if (isLight) MaterialTheme.colorScheme.onSurfaceVariant
              else Color(0xFFD1D1DA),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          HeroStatusPill(
            icon = Icons.Default.Shield,
            label = shieldLabel,
            active = shieldEnabled,
            activeTint = voltColors.emeraldShield,
            inactiveTint = voltColors.amberAccent,
            isLight = isLight,
            onClick = onOpenSecuritySheet,
            modifier = Modifier.testTag("home_adblocker_tile"),
          )

          HeroStatusPill(
            icon = Icons.Default.Public,
            label = if (isVpnActive) "Tunnel On" else "Network",
            active = isVpnActive,
            activeTint = voltColors.emeraldShield,
            inactiveTint =
              if (isLight) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
            isLight = isLight,
            onClick = onOpenVpnSheet,
            modifier = Modifier.testTag("home_vpn_tunnel_pill"),
          )

          if (settings.cumulativeBytesSaved > 0L) {
            HeroStatusPill(
              icon = Icons.Default.Bolt,
              label = "${formatBytes(settings.cumulativeBytesSaved)} saved",
              active = true,
              activeTint = voltColors.brandAccent,
              inactiveTint = voltColors.brandAccent,
              isLight = isLight,
              onClick = onOpenSecuritySheet,
              modifier = Modifier.testTag("home_data_saved_pill"),
            )
          }
        }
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
  val voltColors = LocalVoltColors.current
  val tint = if (active) activeTint else inactiveTint
  Surface(
    shape = RoundedCornerShape(100.dp),
    color = if (active) tint.copy(alpha = 0.16f) else voltColors.pillSurface,
    border =
      BorderStroke(
        1.dp,
        if (active) tint.copy(alpha = 0.48f) else voltColors.pillBorder,
      ),
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(100.dp))
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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

