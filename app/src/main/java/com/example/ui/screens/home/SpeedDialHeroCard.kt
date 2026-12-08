package com.example.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BrowserSettings
import com.example.ui.components.formatBytes
import com.example.ui.theme.LocalVoltColors
import com.example.ui.theme.badgeAccentColor

/** Atmospheric hero banner with tunnel pill and inline start-page search field. */
@Composable
internal fun SpeedDialHeroCard(
  isIncognito: Boolean,
  isLight: Boolean,
  settings: BrowserSettings,
  isVpnActive: Boolean,
  homeSearchQuery: String,
  focusManager: FocusManager,
  onQueryChange: (String) -> Unit,
  onOpenVpnSheet: () -> Unit,
  onSubmitSearch: (String) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(26.dp),
    color = voltColors.cardSurface,
    border = BorderStroke(1.dp, voltColors.cardBorder),
  ) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 196.dp)) {
      if (!isLight) {
        Image(
          painter = painterResource(id = R.drawable.img_speed_dial_hero),
          contentDescription = "NetCruiser architectural prism banner",
          contentScale = ContentScale.Crop,
          alpha = 0.72f,
          modifier = Modifier.matchParentSize(),
        )
        Box(
          modifier =
            Modifier.matchParentSize()
              .background(
                Brush.verticalGradient(colors = listOf(Color(0x440D0D10), Color(0xEC0D0D10)))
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
        modifier = Modifier.fillMaxWidth().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text =
                if (isIncognito) "Off-the-Record Workspace"
                else "Browse Without Friction",
              style = MaterialTheme.typography.headlineMedium,
              color = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text =
                if (isIncognito) "Cookies & disk cache stay wiped for this tab."
                else "Active Engine: ${settings.searchEngine.displayName}",
              style = MaterialTheme.typography.bodySmall,
              color =
                if (isLight) MaterialTheme.colorScheme.onSurfaceVariant
                else Color(0xFFD1D1DA),
            )
          }

          Surface(
            shape = RoundedCornerShape(100.dp),
            color =
              if (isVpnActive) voltColors.emeraldShield.copy(alpha = 0.18f)
              else voltColors.pillSurface,
            border =
              BorderStroke(
                1.dp,
                if (isVpnActive) voltColors.emeraldShield.copy(alpha = 0.55f)
                else voltColors.pillBorder,
              ),
            modifier =
              Modifier.clip(RoundedCornerShape(100.dp))
                .clickable(onClick = onOpenVpnSheet)
                .testTag("home_vpn_tunnel_pill"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector = Icons.Default.Public,
                contentDescription = null,
                tint =
                  if (isVpnActive) voltColors.emeraldShield
                  else if (isLight) MaterialTheme.colorScheme.onSurfaceVariant
                  else Color.White,
                modifier = Modifier.size(13.dp),
              )
              Text(
                text = if (isVpnActive) "Tunnel On" else "Proxy / VPN",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color =
                  if (isVpnActive) voltColors.emeraldShield
                  else if (isLight) MaterialTheme.colorScheme.onSurface
                  else Color.White,
              )
            }
          }
        }

        val engineAccent = settings.searchEngine.badgeAccentColor(isLight)
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = if (isLight) voltColors.omniboxSurface else Color(0xEB1B1B22),
          border = BorderStroke(1.dp, voltColors.cardBorder),
          modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Search,
              contentDescription = null,
              tint = engineAccent,
              modifier = Modifier.size(20.dp),
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
              if (homeSearchQuery.isEmpty()) {
                Text(
                  text = "Search ${settings.searchEngine.shortLabel} or enter URL...",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              BasicTextField(
                value = homeSearchQuery,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle =
                  MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(voltColors.brandAccent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions =
                  KeyboardActions(
                    onGo = {
                      val trimmed = homeSearchQuery.trim()
                      if (trimmed.isNotEmpty()) {
                        focusManager.clearFocus()
                        onSubmitSearch(trimmed)
                      }
                    }
                  ),
                modifier = Modifier.fillMaxWidth().testTag("home_search_input"),
              )
            }
            if (homeSearchQuery.isNotBlank()) {
              Surface(
                shape = CircleShape,
                color = voltColors.brandAccent,
                modifier =
                  Modifier.size(34.dp)
                    .clip(CircleShape)
                    .clickable {
                      val trimmed = homeSearchQuery.trim()
                      if (trimmed.isNotEmpty()) {
                        focusManager.clearFocus()
                        onSubmitSearch(trimmed)
                      }
                    },
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Go",
                    tint = voltColors.onBrandAccent,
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
}

/** 3-column performance & privacy metrics row on the Speed Dial workspace. */
@Composable
internal fun SpeedDialMetricsRow(
  settings: BrowserSettings,
  onOpenSecuritySheet: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    MetricTile(
      icon = Icons.Default.Speed,
      label = "AVG LOAD",
      value = if (settings.avgLoadTimeMs > 0) "${settings.avgLoadTimeMs} ms" else "Ready",
      tint = voltColors.brandAccent,
      modifier = Modifier.weight(1f),
    )
    MetricTile(
      icon = Icons.Default.Bolt,
      label = "DATA SAVED",
      value = formatBytes(settings.cumulativeBytesSaved),
      tint = voltColors.amberAccent,
      modifier = Modifier.weight(1f),
    )
    val activeSolutions = settings.activeAdBlockSolutionsCount
    val shieldEnabled = settings.ublockEnabled && activeSolutions > 0
    MetricTile(
      icon = Icons.Default.Shield,
      label = "ADBLOCKER",
      value =
        if (shieldEnabled) {
          if (settings.cumulativeTrackersBlocked > 0) {
            "$activeSolutions/3 • ${settings.cumulativeTrackersBlocked}"
          } else {
            "$activeSolutions/3 Active"
          }
        } else {
          "Off"
        },
      tint = if (shieldEnabled) voltColors.emeraldShield else voltColors.amberAccent,
      modifier = Modifier.weight(1f).clickable(onClick = onOpenSecuritySheet).testTag("home_adblocker_tile"),
    )
  }
}

@Composable
private fun MetricTile(
  icon: ImageVector,
  label: String,
  value: String,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalVoltColors.current
  Surface(
    modifier = modifier.clip(RoundedCornerShape(18.dp)),
    shape = RoundedCornerShape(18.dp),
    color = voltColors.cardSurface,
    border = BorderStroke(1.dp, voltColors.cardBorder),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
