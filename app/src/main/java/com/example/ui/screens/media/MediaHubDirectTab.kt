package com.example.ui.screens.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalVoltColors

@Composable
internal fun DirectUrlAndLocalMediaTab(
  directUrlInput: String,
  onDirectUrlChange: (String) -> Unit,
  onStreamDirectUrl: (String) -> Unit,
  onDownloadDirectUrl: (String) -> Unit,
  onOpenExternalDirectUrl: (String) -> Unit,
  onPickVideo: () -> Unit,
  onPickAudioOrMedia: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  LazyColumn(
    contentPadding = PaddingValues(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Text(
        text = "Direct File / Stream URL",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      OutlinedTextField(
        value = directUrlInput,
        onValueChange = onDirectUrlChange,
        label = { Text("Paste any file (.pdf, .zip, .apk) or media URL") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("direct_media_url_input"),
      )
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = {
            val trimmed = directUrlInput.trim()
            if (trimmed.startsWith("http")) onStreamDirectUrl(trimmed)
          },
          enabled = directUrlInput.trim().startsWith("http"),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1f).height(46.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = voltColors.brandAccent,
              contentColor = voltColors.onBrandAccent,
            ),
        ) {
          Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Stream")
        }
        OutlinedButton(
          onClick = {
            val trimmed = directUrlInput.trim()
            if (trimmed.startsWith("http") || trimmed.startsWith("data:", ignoreCase = true)) {
              onDownloadDirectUrl(trimmed)
            }
          },
          enabled =
            directUrlInput.trim().startsWith("http") ||
              directUrlInput.trim().startsWith("data:", ignoreCase = true),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1f).height(46.dp).testTag("direct_url_download_button"),
        ) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Download")
        }
      }
      Spacer(modifier = Modifier.height(8.dp))
      OutlinedButton(
        onClick = {
          val trimmed = directUrlInput.trim()
          if (trimmed.startsWith("http")) onOpenExternalDirectUrl(trimmed)
        },
        enabled = directUrlInput.trim().startsWith("http"),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(44.dp).testTag("direct_external_player_button"),
      ) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Play in External Player")
      }
    }

    item {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = "Device Media (Zero-Permission Picker)",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Button(
        onClick = onPickVideo,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("pick_local_video_button"),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = voltColors.brandAccent,
            contentColor = voltColors.onBrandAccent,
          ),
      ) {
        Icon(imageVector = Icons.Default.VideoLibrary, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Pick Video from Gallery")
      }
      Spacer(modifier = Modifier.height(8.dp))
      OutlinedButton(
        onClick = onPickAudioOrMedia,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("pick_local_audio_button"),
      ) {
        Icon(imageVector = Icons.Default.FolderOpen, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Open Audio / Media File")
      }
    }
  }
}

internal fun queryDisplayName(context: Context, uri: Uri): String? {
  return runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
      ?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) cursor.getString(idx) else null
        } else null
      }
  }.getOrNull()
}
