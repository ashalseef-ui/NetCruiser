package com.example.ui.screens.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BookmarkEntity
import com.example.data.BrowserTabState
import com.example.ui.components.extractHost
import com.example.ui.theme.LocalNetCruiserColors

/** Compact metric tile used in the Security & Privacy telemetry header. */
@Composable
fun TelemetryCard(
  label: String,
  value: String,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = voltColors.cardSurface,
    border = BorderStroke(1.dp, voltColors.cardBorder),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Standard icon + title + subtitle + Switch row shared across Settings and Site Controls. */
@Composable
fun SettingToggleRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  enabled: Boolean = true,
  switchTag: String? = null,
) {
  val voltColors = LocalNetCruiserColors.current
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(imageVector = icon, contentDescription = null, tint = voltColors.brandAccent)
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      enabled = enabled,
      onCheckedChange = onCheckedChange,
      modifier = if (switchTag != null) Modifier.testTag(switchTag) else Modifier,
    )
  }
}

/** Modal dialog for pinning a custom website tile, current tab, or bookmark to the Start Page. */
@Composable
fun AddSpeedDialDialog(
  activeTab: BrowserTabState? = null,
  bookmarks: List<BookmarkEntity> = emptyList(),
  speedDialUrls: Set<String> = emptySet(),
  onConfirm: (url: String, title: String) -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = LocalNetCruiserColors.current
  var title by remember { mutableStateOf("") }
  var url by remember { mutableStateOf("") }
  val canPinCurrentTab =
    activeTab != null &&
      !activeTab.isSpeedDial &&
      activeTab.url.isNotBlank() &&
      activeTab.url !in speedDialUrls
  val availableBookmarks =
    remember(bookmarks, speedDialUrls) {
      bookmarks.filter { !it.isSpeedDial && it.url.isNotBlank() && it.url !in speedDialUrls }
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pin to Start Page") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (canPinCurrentTab && activeTab != null) {
          OutlinedButton(
            onClick = { onConfirm(activeTab.url, activeTab.title) },
            shape = RoundedCornerShape(12.dp),
            modifier =
              Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pin_current_tab_button"),
          ) {
            Icon(
              imageVector = Icons.Default.PushPin,
              contentDescription = null,
              tint = colors.brandAccent,
              modifier = Modifier.size(16.dp),
            )
            Column(
              modifier = Modifier.weight(1f).padding(start = 8.dp),
              verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
              Text(
                text = "Pin current tab",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = activeTab.title.ifBlank { extractHost(activeTab.url) },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Site name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("pin_title_input"),
        )
        OutlinedTextField(
          value = url,
          onValueChange = { url = it },
          label = { Text("Website URL (e.g. wikipedia.org)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("pin_url_input"),
        )

        if (availableBookmarks.isNotEmpty()) {
          HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.6f))
          Text(
            text = "From bookmarks",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.brandAccent,
          )
          Column(
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            availableBookmarks.forEach { bm ->
              val shape = RoundedCornerShape(12.dp)
              Surface(
                shape = shape,
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier =
                  Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(shape)
                    .clickable { onConfirm(bm.url, bm.title) }
                    .testTag("pin_from_bookmark_${bm.id}"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.Bookmark,
                    contentDescription = null,
                    tint = colors.brandAccent,
                    modifier = Modifier.size(16.dp),
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = bm.title.ifBlank { extractHost(bm.url) },
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = extractHost(bm.url),
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(url, title) },
        enabled = url.isNotBlank(),
        modifier = Modifier.testTag("confirm_pin_button"),
      ) {
        Text("Pin Site")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

/** Confirmation dialog executing either a session trace wipe or an opt-in full data reset before exiting. */
@Composable
fun ExitConfirmDialog(
  isErasing: Boolean,
  onConfirm: (eraseAllSavedData: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var eraseAllSavedData by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = { if (!isErasing) onDismiss() },
    icon = {
      Icon(
        imageVector = Icons.Default.PowerSettingsNew,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
      )
    },
    title = {
      Text(if (eraseAllSavedData) "Erase Everything & Exit?" else "Exit & Erase Session?")
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text =
            if (eraseAllSavedData) {
              "Closes all tabs, stops downloads, playback, and tunnels, and permanently deletes ALL saved bookmarks, pinned sites, settings, VPN configs, site overrides, and in-app downloads."
            } else {
              "Closes all tabs, stops downloads, playback, and tunnels, and erases cookies, cache, and temporary WebView storage. Your saved bookmarks, pinned sites, settings, and completed downloads remain on your device."
            },
          style = MaterialTheme.typography.bodyMedium,
        )
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Also delete saved data",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Bookmarks, pins, settings & in-app downloads",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = eraseAllSavedData,
              enabled = !isErasing,
              onCheckedChange = { eraseAllSavedData = it },
              modifier = Modifier.testTag("exit_wipe_all_toggle"),
            )
          }
        }
        if (isErasing) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Erasing caches & device traces...", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(eraseAllSavedData) },
        enabled = !isErasing,
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
        modifier = Modifier.testTag("confirm_exit_erase_button"),
      ) {
        Text(
          when {
            isErasing -> "Erasing..."
            eraseAllSavedData -> "Erase Everything"
            else -> "Exit & Erase"
          }
        )
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isErasing) {
        Text("Cancel")
      }
    },
  )
}
