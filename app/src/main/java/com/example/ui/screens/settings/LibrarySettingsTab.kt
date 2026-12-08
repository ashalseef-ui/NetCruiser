package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.BrowserSettings
import com.example.data.SearchEngine
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlabasterCanvas
import com.example.ui.theme.AlabasterCoral
import com.example.ui.theme.EmberCoral
import com.example.ui.theme.GraphiteCanvas
import com.example.ui.theme.LocalVoltColors
import com.example.ui.theme.badgeAccentColor

@Composable
internal fun LibrarySettingsTab(
  settings: BrowserSettings,
  onToggleLiteMode: (Boolean) -> Unit,
  onSelectThemeMode: (AppThemeMode) -> Unit,
  onSelectSearchEngine: (SearchEngine) -> Unit,
) {
  val voltColors = LocalVoltColors.current

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = voltColors.emeraldShield.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, voltColors.emeraldShield.copy(alpha = 0.35f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = "Zero-History & Ephemeral Storage",
            style = MaterialTheme.typography.titleSmall,
            color = voltColors.emeraldShield,
          )
          Text(
            text =
              "Browsing history is never saved, Private tabs stay strictly off-disk, and session cookies/storage are cleared on Exit & Erase.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = voltColors.brandAccent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, voltColors.brandAccent.copy(alpha = 0.35f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Super Data Saver Mode",
                style = MaterialTheme.typography.titleMedium,
                color = voltColors.brandAccent,
              )
              Text(
                text = "Saved so far: ${formatBytes(settings.cumulativeBytesSaved)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Switch(
              checked = settings.liteModeEnabled,
              onCheckedChange = onToggleLiteMode,
              modifier = Modifier.testTag("data_saver_switch"),
            )
          }
          Text(
            text = "Skips remote images and webfonts to dramatically reduce mobile data consumption.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item {
      Text(
        text = "Appearance",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        AppThemeMode.entries.forEach { mode ->
          val selected = settings.themeMode == mode
          val bgSwatch =
            if (mode == AppThemeMode.CYBER_OBSIDIAN) GraphiteCanvas else AlabasterCanvas
          val accentSwatch =
            if (mode == AppThemeMode.CYBER_OBSIDIAN) EmberCoral else AlabasterCoral
          val cardShape = RoundedCornerShape(16.dp)

          Surface(
            shape = cardShape,
            color =
              if (selected) voltColors.brandAccent.copy(alpha = 0.14f)
              else voltColors.cardSurface,
            border =
              BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) voltColors.brandAccent else voltColors.cardBorder,
              ),
            modifier =
              Modifier.weight(1f)
                .clip(cardShape)
                .clickable { onSelectThemeMode(mode) }
                .testTag("settings_theme_${mode.name.lowercase()}"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(22.dp)
                    .clip(CircleShape)
                    .background(bgSwatch),
                contentAlignment = Alignment.Center,
              ) {
                Box(
                  modifier =
                    Modifier.size(10.dp)
                      .clip(CircleShape)
                      .background(accentSwatch)
                )
              }
              Text(
                text = mode.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              if (selected) {
                Icon(
                  imageVector = Icons.Default.Check,
                  contentDescription = "Selected",
                  tint = voltColors.brandAccent,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }
        }
      }
    }

    item {
      Text(
        text = "Default Search Engine",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      SearchEngine.entries.forEach { engine ->
        val selected = settings.searchEngine == engine
        val engineAccent = engine.badgeAccentColor(voltColors.isLightTheme)
        val cardShape = RoundedCornerShape(14.dp)
        Surface(
          shape = cardShape,
          color =
            if (selected) voltColors.brandAccent.copy(alpha = 0.12f)
            else voltColors.cardSurface,
          border =
            BorderStroke(
              1.dp,
              if (selected) voltColors.brandAccent.copy(alpha = 0.55f)
              else voltColors.cardBorder,
            ),
          modifier =
            Modifier.fillMaxWidth()
              .padding(vertical = 3.dp)
              .clip(cardShape)
              .clickable { onSelectSearchEngine(engine) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier =
                Modifier.size(28.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(engineAccent.copy(alpha = 0.18f)),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = engine.badgeCode,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = engineAccent,
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = engine.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = engine.domain,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (selected) {
              Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = voltColors.brandAccent,
              )
            }
          }
        }
      }
    }
  }
}
