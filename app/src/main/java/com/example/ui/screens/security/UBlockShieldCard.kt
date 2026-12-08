package com.example.ui.screens.security

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalVoltColors

/**
 * uBlock Origin power card displaying active filter telemetry, startup-enabled global toggle,
 * and an expandable custom My Filters rule editor.
 */
@Composable
internal fun UBlockShieldCard(
  tab: BrowserTabState,
  siteHost: String,
  settings: BrowserSettings,
  onToggleUBlock: (Boolean) -> Unit,
  onSaveCustomFilters: (String) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val isAdShieldActive = settings.ublockEnabled && !tab.isAdBlockPausedForSite
  val stats = remember(settings.ublockCustomFilters, settings.ublockEnabled) { UBlockEngine.getStats() }
  var showCustomEditor by rememberSaveable { mutableStateOf(false) }
  var customText by remember(settings.ublockCustomFilters) { mutableStateOf(settings.ublockCustomFilters) }

  val shieldCardTint =
    when {
      !settings.ublockEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
      tab.isAdBlockPausedForSite -> voltColors.amberAccent
      else -> voltColors.emeraldShield
    }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = voltColors.cardSurface,
    border =
      BorderStroke(
        1.dp,
        if (isAdShieldActive) voltColors.emeraldShield.copy(alpha = 0.45f)
        else voltColors.cardBorder,
      ),
    modifier = Modifier.fillMaxWidth().testTag("ad_remover_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(38.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(shieldCardTint.copy(alpha = 0.16f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.Shield,
            contentDescription = null,
            tint = shieldCardTint,
            modifier = Modifier.size(21.dp),
          )
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "uBlock Origin",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              when {
                !settings.ublockEnabled -> "Filter engine turned off globally"
                tab.isAdBlockPausedForSite && !tab.isSpeedDial ->
                  "Paused on $siteHost • ${settings.cumulativeTrackersBlocked} total blocked"
                else ->
                  "Enabled on startup • ${stats.totalRules} rules • ${settings.cumulativeTrackersBlocked} blocked"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Switch(
          checked = settings.ublockEnabled,
          onCheckedChange = onToggleUBlock,
          modifier = Modifier.testTag("ublock_power_switch"),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        RuleStatBadge(label = "${stats.networkRules} Network", modifier = Modifier.weight(1f))
        RuleStatBadge(label = "${stats.cosmeticRules} Cosmetic", modifier = Modifier.weight(1f))
        RuleStatBadge(label = "${stats.scriptletRules} Scriptlets", modifier = Modifier.weight(1f))
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text =
            if (stats.customRules > 0) "My Filters (${stats.customRules} active)"
            else "EasyList • EasyPrivacy • uBO Filters",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        TextButton(
          onClick = { showCustomEditor = !showCustomEditor },
          modifier = Modifier.testTag("ublock_custom_filters_toggle"),
        ) {
          Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (showCustomEditor) "Hide Rules" else "My Filters")
        }
      }

      AnimatedVisibility(visible = showCustomEditor) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = customText,
            onValueChange = { customText = it },
            label = { Text("Custom uBlock Origin Rules") },
            placeholder = { Text("||ads.example.com^\n@@||trusted.example.com^\nexample.com##.promo-banner") },
            minLines = 3,
            maxLines = 6,
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("ublock_custom_filters_input"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = {
                customText = ""
                onSaveCustomFilters("")
                showCustomEditor = false
              },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              Text("Clear")
            }
            Button(
              onClick = {
                onSaveCustomFilters(customText)
                showCustomEditor = false
              },
              shape = RoundedCornerShape(12.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = voltColors.emeraldShield,
                  contentColor = voltColors.onBrandAccent,
                ),
              modifier = Modifier.weight(1f).height(48.dp).testTag("ublock_apply_custom_filters_button"),
            ) {
              Text("Apply Rules")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RuleStatBadge(label: String, modifier: Modifier = Modifier) {
  val voltColors = LocalVoltColors.current
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = voltColors.omniboxSurface,
    border = BorderStroke(1.dp, voltColors.cardBorder),
    modifier = modifier,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
    )
  }
}
