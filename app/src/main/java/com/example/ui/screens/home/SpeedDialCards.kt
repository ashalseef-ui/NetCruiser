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
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.browser.FaviconCache
import com.example.data.BookmarkEntity
import com.example.ui.components.extractHost
import com.example.ui.theme.LocalNetCruiserColors
import kotlin.math.abs

/** Top NetCruiser workspace header with Private tab shortcut. */
@Composable
internal fun SpeedDialTopHeader(
  isIncognito: Boolean,
  onNewPrivateTab: () -> Unit,
) {
  val ncColors = LocalNetCruiserColors.current
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.weight(1f),
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isIncognito) ncColors.incognitoAccent else ncColors.brandAccent,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector =
              if (isIncognito) Icons.Outlined.VisibilityOff else Icons.Default.Explore,
            contentDescription = null,
            tint = if (isIncognito) Color.White else ncColors.onBrandAccent,
            modifier = Modifier.size(20.dp),
          )
        }
      }
      Column {
        Text(
          text = if (isIncognito) "NetCruiser Private" else "NetCruiser",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = if (isIncognito) "Ephemeral private session" else "Private, fast & ad-free",
          style = MaterialTheme.typography.labelSmall,
          color =
            if (isIncognito) ncColors.incognitoAccent
            else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    if (!isIncognito) {
      Surface(
        shape = RoundedCornerShape(100.dp),
        color = ncColors.incognitoAccent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, ncColors.incognitoAccent.copy(alpha = 0.4f)),
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onNewPrivateTab)
            .testTag("home_new_private_tab_button"),
      ) {
        Box(
          modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Outlined.VisibilityOff,
            contentDescription = stringResource(R.string.new_private_tab),
            tint = ncColors.incognitoAccent,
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
  liteModeEnabled: Boolean = false,
  haptics: HapticFeedback,
  onAddSpeedDialClick: () -> Unit,
  onPrewarmUrl: (String) -> Unit,
  onOpenUrl: (String) -> Unit,
  onLongPressTile: (BookmarkEntity) -> Unit,
) {
  val ncColors = LocalNetCruiserColors.current
  val context = LocalContext.current
  val faviconCacheVersion by FaviconCache.cacheVersion.collectAsStateWithLifecycle()
  val rows = remember(speedDialItems) { speedDialItems.chunked(3) }
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "PINNED SITES",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Surface(
        shape = RoundedCornerShape(100.dp),
        color = ncColors.brandAccent.copy(alpha = 0.14f),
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
            tint = ncColors.brandAccent,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = "Pin Site",
            style = MaterialTheme.typography.labelMedium,
            color = ncColors.brandAccent,
          )
        }
      }
    }

    if (speedDialItems.isEmpty()) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = ncColors.cardSurface,
        border = BorderStroke(1.dp, ncColors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Explore,
            contentDescription = null,
            tint = ncColors.brandAccent,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = "Pin your favorite sites for one-tap access, or enter a web address in the bar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
        }
      }
    } else {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { triple ->
          key(triple.first().id) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              triple.forEach { item ->
                key(item.id) {
                  val host = remember(item.url) { extractHost(item.url) }
                  val monogram =
                    remember(item.title, host) {
                      item.title.firstOrNull()?.uppercaseChar()?.toString()
                        ?: host.firstOrNull()?.uppercaseChar()?.toString()
                        ?: "N"
                    }
                  val tileAccent =
                    remember(host, ncColors.isLightTheme) {
                      tileColorForHost(host, ncColors.isLightTheme)
                    }
                  val tileShape = remember { RoundedCornerShape(20.dp) }

                  Surface(
                    shape = tileShape,
                    color = ncColors.cardSurface,
                    border = BorderStroke(1.dp, ncColors.cardBorder),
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
                      val cachedFile =
                        remember(item.url, faviconCacheVersion) {
                          FaviconCache.cachedFaviconFile(context, item.url)
                        }
                      val iconModel: Any? =
                        remember(cachedFile, item.url, liteModeEnabled) {
                          cachedFile ?: if (!liteModeEnabled) FaviconCache.fallbackFaviconUrl(item.url) else null
                        }
                  Box(
                    modifier =
                      Modifier.size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tileAccent.copy(alpha = 0.16f))
                        .border(1.dp, tileAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                  ) {
                    if (iconModel != null) {
                      SubcomposeAsyncImage(
                        model = iconModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)),
                        loading = {
                          PinnedTileMonogram(monogram = monogram, tint = tileAccent)
                        },
                        error = {
                          PinnedTileMonogram(monogram = monogram, tint = tileAccent)
                        },
                      )
                    } else {
                      PinnedTileMonogram(monogram = monogram, tint = tileAccent)
                    }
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
}

@Composable
private fun PinnedTileMonogram(monogram: String, tint: Color) {
  Text(
    text = monogram,
    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
    color = tint,
  )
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
