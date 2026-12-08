package com.example.ui.screens.media

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DetectedMediaItem
import com.example.ui.theme.LocalVoltColors

/**
 * Sniffer tab inside Media Studio rendering playlist resolution input, per-host media compatibility
 * bypass toggle, and detected playable/downloadable video items (> 1 MB).
 */
@Composable
internal fun MediaHubSnifferTab(
  playlistInput: String,
  onPlaylistInputChange: (String) -> Unit,
  onResolvePlaylistUrl: (String) -> Unit,
  currentHost: String,
  isSiteBypassEnabled: Boolean,
  onToggleSiteBypass: () -> Unit,
  isScanningMedia: Boolean,
  detectedMedia: List<DetectedMediaItem>,
  clipboard: ClipboardManager,
  onCopyUrlToast: () -> Unit,
  onPlayDetected: (DetectedMediaItem) -> Unit,
  onDownloadDetected: (DetectedMediaItem) -> Unit,
  onOpenExternalDetected: (DetectedMediaItem) -> Unit,
  onLongPressDetectedMedia: (DetectedMediaItem) -> Unit,
) {
  val voltColors = LocalVoltColors.current

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = playlistInput,
          onValueChange = onPlaylistInputChange,
          label = { Text("Resolve .m3u8, .mpd, .m3u, .pls, .xspf or .mp4 URL") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("playlist_resolver_input"),
        )
        Button(
          onClick = {
            onResolvePlaylistUrl(playlistInput)
            onPlaylistInputChange("")
          },
          enabled = playlistInput.trim().startsWith("http", ignoreCase = true),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.height(52.dp).testTag("playlist_resolve_button"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = voltColors.brandAccent,
              contentColor = voltColors.onBrandAccent,
            ),
        ) {
          Text("Resolve")
        }
      }
    }

    if (currentHost.isNotBlank()) {
      item {
        val bypassTint = if (isSiteBypassEnabled) voltColors.amberAccent else voltColors.brandAccent
        Surface(
          shape = RoundedCornerShape(16.dp),
          color =
            if (isSiteBypassEnabled) voltColors.amberAccent.copy(alpha = 0.14f)
            else voltColors.cardSurface,
          border = BorderStroke(1.dp, bypassTint.copy(alpha = 0.45f)),
          modifier =
            Modifier.fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(16.dp))
              .clickable(onClick = onToggleSiteBypass)
              .testTag("media_hub_site_bypass_chip"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Shield,
              contentDescription = null,
              tint = bypassTint,
              modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "$currentHost • Media Compatibility Bypass",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text =
                  if (isSiteBypassEnabled) "Data Saver paused & protected HTML5 players enabled"
                  else "Tap if strict site optimization stops video playback",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Surface(
              shape = RoundedCornerShape(100.dp),
              color = bypassTint.copy(alpha = 0.2f),
            ) {
              Text(
                text = if (isSiteBypassEnabled) "ACTIVE" else "ENABLE",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = bypassTint,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }
    }

    if (isScanningMedia) {
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = voltColors.brandAccent.copy(alpha = 0.12f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(16.dp),
              strokeWidth = 2.dp,
              color = voltColors.brandAccent,
            )
            Text(
              text = "Resolving video links & checking sizes (> 1 MB only)...",
              style = MaterialTheme.typography.labelMedium,
              color = voltColors.brandAccent,
            )
          }
        }
      }
    }

    if (detectedMedia.isEmpty()) {
      item {
        EmptyMediaState(
          title = if (isScanningMedia) "Checking videos (> 1 MB) on this page..." else "No downloadable videos > 1 MB found yet",
          subtitle =
            "Only verified downloadable videos larger than 1 MB appear here. Browse any video page or paste a .m3u8, .mpd, .m3u, .pls, or .mp4 URL above.",
        )
      }
    } else {
      items(detectedMedia, key = { it.url }) { item ->
        DetectedMediaCard(
          item = item,
          clipboard = clipboard,
          onCopyUrlToast = onCopyUrlToast,
          onPlayDetected = onPlayDetected,
          onDownloadDetected = onDownloadDetected,
          onOpenExternalDetected = onOpenExternalDetected,
          onLongPressDetectedMedia = onLongPressDetectedMedia,
        )
      }
    }
  }
}
