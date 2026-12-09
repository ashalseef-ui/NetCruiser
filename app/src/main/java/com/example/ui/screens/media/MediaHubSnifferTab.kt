package com.example.ui.screens.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.unit.dp
import com.example.data.DetectedMediaItem
import com.example.ui.theme.LocalNetCruiserColors

/**
 * Sniffer tab inside Media Studio rendering detected playable/downloadable video items (> 1 MB).
 */
@Composable
internal fun MediaHubSnifferTab(
  isScanningMedia: Boolean,
  detectedMedia: List<DetectedMediaItem>,
  clipboard: ClipboardManager,
  onCopyUrlToast: () -> Unit,
  onPlayDetected: (DetectedMediaItem) -> Unit,
  onDownloadDetected: (DetectedMediaItem) -> Unit,
  onOpenExternalDetected: (DetectedMediaItem) -> Unit,
  onLongPressDetectedMedia: (DetectedMediaItem) -> Unit,
) {
  val voltColors = LocalNetCruiserColors.current

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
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
              text = "Scanning page for playable videos...",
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
          title = if (isScanningMedia) "Scanning videos on this page..." else "No full videos found yet",
          subtitle =
            "Play a video on the page to detect it (> 1 MB), paste a link in URL & Local, or toggle Media Compatibility Mode in Settings if a player won't load.",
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
