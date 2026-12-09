package com.example.ui.screens.security

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.ublock.AdBlockLevel
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalNetCruiserColors

/**
 * Unified NetCruiser Shield card exposing a single protection level selector (Off / Standard /
 * Strict) and a collapsed Advanced section for custom filter rules.
 */
@Composable
internal fun UBlockShieldCard(
  tab: BrowserTabState,
  siteHost: String,
  settings: BrowserSettings,
  isUpdatingFilters: Boolean = false,
  onSelectLevel: (AdBlockLevel) -> Unit,
  onSaveCustomFilters: (String) -> Unit,
  onUpdateFilterLists: (String) -> Unit = {},
) {
  val ncColors = LocalNetCruiserColors.current
  val isAdShieldActive = settings.ublockEnabled && !tab.isAdBlockPausedForSite
  val stats =
    remember(settings.ublockCustomFilters, settings.adBlockLevel, settings.filterListVersion) {
      UBlockEngine.getStats()
    }
  var showAdvanced by rememberSaveable { mutableStateOf(false) }
  var customText by remember(settings.ublockCustomFilters) { mutableStateOf(settings.ublockCustomFilters) }
  var manifestUrlText by remember(settings.filterListManifestUrl) {
    mutableStateOf(settings.filterListManifestUrl)
  }

  val shieldCardTint =
    when {
      settings.adBlockLevel == AdBlockLevel.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
      tab.isAdBlockPausedForSite -> ncColors.amberAccent
      else -> ncColors.emeraldShield
    }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = ncColors.cardSurface,
    border =
      BorderStroke(
        1.dp,
        if (isAdShieldActive) ncColors.emeraldShield.copy(alpha = 0.45f)
        else ncColors.cardBorder,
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
            text = "NetCruiser AdBlocker",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              when {
                settings.adBlockLevel == AdBlockLevel.OFF -> settings.adBlockLevel.summary
                tab.isAdBlockPausedForSite && !tab.isSpeedDial ->
                  "Paused on $siteHost • ${settings.cumulativeTrackersBlocked} total blocked"
                else ->
                  "${settings.adBlockLevel.displayName} • ${stats.totalRules} active rules"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(14.dp),
        color = ncColors.omniboxSurface,
        border = BorderStroke(1.dp, ncColors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          AdBlockLevel.entries.forEach { level ->
            val selected = settings.adBlockLevel == level
            val activeColor =
              if (level == AdBlockLevel.OFF) MaterialTheme.colorScheme.onSurfaceVariant
              else ncColors.emeraldShield
            val pillShape = RoundedCornerShape(10.dp)
            Surface(
              shape = pillShape,
              color = if (selected) activeColor.copy(alpha = 0.18f) else Color.Transparent,
              border =
                if (selected) BorderStroke(1.dp, activeColor.copy(alpha = 0.5f))
                else null,
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .minimumInteractiveComponentSize()
                  .clip(pillShape)
                  .clickable { onSelectLevel(level) }
                  .testTag("adblock_level_${level.name.lowercase()}"),
            ) {
              Box(
                modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = level.displayName,
                  style =
                    MaterialTheme.typography.labelLarge.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                  color =
                    if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                )
              }
            }
          }
        }
      }

      Text(
        text = settings.adBlockLevel.summary,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      TextButton(
        onClick = { showAdvanced = !showAdvanced },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ublock_advanced_toggle"),
      ) {
        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text =
            if (stats.customRules > 0) "Advanced (${stats.customRules} custom)"
            else "Advanced",
          modifier = Modifier.weight(1f),
        )
        Icon(
          imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
      }

      AnimatedVisibility(visible = showAdvanced) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            RuleStatBadge(label = "${stats.networkRules} Network", modifier = Modifier.weight(1f))
            RuleStatBadge(label = "${stats.cosmeticRules} Cosmetic", modifier = Modifier.weight(1f))
            RuleStatBadge(label = "${stats.scriptletRules} Scriptlets", modifier = Modifier.weight(1f))
          }

          OutlinedTextField(
            value = customText,
            onValueChange = { customText = it },
            label = { Text("Custom Filter Rules (uBO / ABP Syntax)") },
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
                showAdvanced = false
              },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              Text("Clear")
            }
            Button(
              onClick = {
                onSaveCustomFilters(customText)
                showAdvanced = false
              },
              shape = RoundedCornerShape(12.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = ncColors.emeraldShield,
                  contentColor = ncColors.onBrandAccent,
                ),
              modifier = Modifier.weight(1f).height(48.dp).testTag("ublock_apply_custom_filters_button"),
            ) {
              Text("Apply Rules")
            }
          }

          OutlinedTextField(
            value = manifestUrlText,
            onValueChange = { manifestUrlText = it },
            label = { Text("Filter Manifest URL (HTTPS, SHA-256 verified)") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("filter_manifest_url_input"),
          )

          OutlinedButton(
            onClick = { onUpdateFilterLists(manifestUrlText) },
            enabled = !isUpdatingFilters,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("update_filter_lists_button"),
          ) {
            if (isUpdatingFilters) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text("Verifying & Updating Lists...")
            } else {
              Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Update Filter Lists (${settings.filterListVersion})")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RuleStatBadge(label: String, modifier: Modifier = Modifier) {
  val ncColors = LocalNetCruiserColors.current
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = ncColors.omniboxSurface,
    border = BorderStroke(1.dp, ncColors.cardBorder),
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
