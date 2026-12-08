package com.example.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PowerSettingsNew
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BookmarkEntity
import com.example.ui.components.extractHost
import com.example.ui.components.formatCompactDataCounter
import com.example.ui.theme.LocalVoltColors
import kotlin.math.abs

/** Top NetCruiser workspace header with session telemetry badge, Private tab shortcut, and Exit button. */
@Composable
internal fun SpeedDialTopHeader(
  isIncognito: Boolean,
  sessionDataUsedBytes: Long,
  onOpenSecuritySheet: () -> Unit,
  onNewPrivateTab: () -> Unit,
  onRequestExit: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isIncognito) voltColors.incognitoAccent else voltColors.brandAccent,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector =
              if (isIncognito) Icons.Outlined.VisibilityOff else Icons.Default.Explore,
            contentDescription = null,
            tint = if (isIncognito) Color.White else voltColors.onBrandAccent,
            modifier = Modifier.size(20.dp),
          )
        }
      }
      Column {
        Text(
          text = if (isIncognito) "NetCruiser Private" else "NetCruiser",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text =
            if (isIncognito) "Ephemeral private session"
            else "Zero-trace architecture",
          style = MaterialTheme.typography.labelSmall,
          color =
            if (isIncognito) voltColors.incognitoAccent
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(100.dp),
        color = voltColors.cardSurface,
        border = BorderStroke(1.dp, voltColors.cardBorder),
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onOpenSecuritySheet)
            .testTag("home_telemetry_chip"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Icon(
            imageVector = Icons.Default.DataUsage,
            contentDescription = null,
            tint = voltColors.brandAccent,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = formatCompactDataCounter(sessionDataUsedBytes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      if (!isIncognito) {
        Surface(
          shape = RoundedCornerShape(100.dp),
          color = voltColors.incognitoAccent.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, voltColors.incognitoAccent.copy(alpha = 0.4f)),
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(100.dp))
              .clickable(onClick = onNewPrivateTab)
              .testTag("home_new_private_tab_button"),
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.VisibilityOff,
              contentDescription = stringResource(R.string.new_private_tab),
              tint = voltColors.incognitoAccent,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }

      Surface(
        shape = RoundedCornerShape(100.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onRequestExit)
            .testTag("home_exit_button"),
      ) {
        Box(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.PowerSettingsNew,
            contentDescription = stringResource(R.string.cd_exit),
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }
  }
}

/** 3-column pinned Speed Dial bookmark grid with long-press context menu support. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpeedDialPinnedSection(
  speedDialItems: List<BookmarkEntity>,
  haptics: HapticFeedback,
  onAddSpeedDialClick: () -> Unit,
  onPrewarmUrl: (String) -> Unit,
  onOpenUrl: (String) -> Unit,
  onLongPressTile: (BookmarkEntity) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "PINNED WORKSPACE",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Surface(
        shape = RoundedCornerShape(100.dp),
        color = voltColors.brandAccent.copy(alpha = 0.14f),
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onAddSpeedDialClick)
            .testTag("add_speed_dial_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            tint = voltColors.brandAccent,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = "Pin Site",
            style = MaterialTheme.typography.labelMedium,
            color = voltColors.brandAccent,
          )
        }
      }
    }

    if (speedDialItems.isEmpty()) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = voltColors.cardSurface,
        border = BorderStroke(1.dp, voltColors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "Your workspace is clean. Tap Pin Site or enter any address above.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(18.dp),
        )
      }
    } else {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        speedDialItems.chunked(3).forEach { triple ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            triple.forEach { item ->
              val host = extractHost(item.url)
              val monogram =
                item.title.firstOrNull()?.uppercaseChar()?.toString()
                  ?: host.firstOrNull()?.uppercaseChar()?.toString()
                  ?: "N"
              val tileAccent = tileColorForHost(host, voltColors.isLightTheme)
              val tileShape = RoundedCornerShape(20.dp)

              Surface(
                shape = tileShape,
                color = voltColors.cardSurface,
                border = BorderStroke(1.dp, voltColors.cardBorder),
                modifier =
                  Modifier.weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(tileShape)
                    .combinedClickable(
                      onClick = {
                        onPrewarmUrl(item.url)
                        onOpenUrl(item.url)
                      },
                      onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPressTile(item)
                      },
                    )
                    .testTag("speed_dial_tile_${item.id}"),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 14.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Box(
                    modifier =
                      Modifier.size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tileAccent.copy(alpha = 0.16f))
                        .border(1.dp, tileAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                  ) {
                    Text(
                      text = monogram,
                      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                      color = tileAccent,
                    )
                  }
                  Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                      text = item.title,
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      textAlign = TextAlign.Center,
                    )
                    Text(
                      text = host,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      textAlign = TextAlign.Center,
                    )
                  }
                }
              }
            }
            repeat(3 - triple.size) {
              Spacer(modifier = Modifier.weight(1f))
            }
          }
        }
      }
    }
  }
}

private fun tileColorForHost(host: String, isLight: Boolean): Color {
  val darkPalette =
    listOf(
      Color(0xFFFF6347),
      Color(0xFF60A5FA),
      Color(0xFF34D399),
      Color(0xFFFBBF24),
      Color(0xFFA78BFA),
      Color(0xFFF472B6),
    )
  val lightPalette =
    listOf(
      Color(0xFFDC3D1E),
      Color(0xFF2563EB),
      Color(0xFF059669),
      Color(0xFFD97706),
      Color(0xFF7C3AED),
      Color(0xFFDB2777),
    )
  val idx = abs(host.hashCode()) % darkPalette.size
  return if (isLight) lightPalette[idx] else darkPalette[idx]
}
