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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import com.example.browser.ublock.AdBlockSolution
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalVoltColors

/**
 * Multi-solution NetCruiser AdBlocker card combining uBlock Origin, Ghostery, and Adblock
 * (all enabled on startup and independently toggleable), plus an expandable My Filters editor.
 */
@Composable
internal fun UBlockShieldCard(
  tab: BrowserTabState,
  siteHost: String,
  settings: BrowserSettings,
  onToggleUBlock: (Boolean) -> Unit,
  onToggleSolution: (AdBlockSolution, Boolean) -> Unit,
  onSaveCustomFilters: (String) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val isAdShieldActive =
    settings.ublockEnabled &&
      !tab.isAdBlockPausedForSite &&
      (settings.activeAdBlockSolutionsCount > 0 || settings.ublockCustomFilters.isNotBlank())
  val stats =
    remember(
      settings.ublockCustomFilters,
      settings.ublockEnabled,
      settings.ublockOriginSolutionEnabled,
      settings.ghosterySolutionEnabled,
      settings.adblockSolutionEnabled,
    ) {
      UBlockEngine.getStats()
    }
  var showEngineDetails by rememberSaveable { mutableStateOf(false) }
  var showCustomEditor by rememberSaveable { mutableStateOf(false) }
  var customText by remember(settings.ublockCustomFilters) { mutableStateOf(settings.ublockCustomFilters) }

  val shieldCardTint =
    when {
      !settings.ublockEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
      tab.isAdBlockPausedForSite -> voltColors.amberAccent
      settings.activeAdBlockSolutionsCount == 0 && stats.customRules == 0 -> voltColors.amberAccent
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
            text = "NetCruiser AdBlocker",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              when {
                !settings.ublockEnabled -> "Ad & tracker blocking is turned off"
                tab.isAdBlockPausedForSite && !tab.isSpeedDial ->
                  "Paused on $siteHost • ${settings.cumulativeTrackersBlocked} total blocked"
                else ->
                  "Active (${stats.totalRules} rules • ${settings.activeAdBlockSolutionsCount}/3 engines)"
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
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = { showEngineDetails = !showEngineDetails },
          modifier = Modifier.testTag("ublock_engines_toggle"),
        ) {
          Icon(
            imageVector = if (showEngineDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (showEngineDetails) "Hide Engines" else "Filter Engines (${settings.activeAdBlockSolutionsCount}/3)")
        }
        TextButton(
          onClick = { showCustomEditor = !showCustomEditor },
          modifier = Modifier.testTag("ublock_custom_filters_toggle"),
        ) {
          Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            if (showCustomEditor) "Hide Rules"
            else if (stats.customRules > 0) "My Filters (${stats.customRules})"
            else "My Filters"
          )
        }
      }

      AnimatedVisibility(visible = showEngineDetails) {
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

          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            SolutionToggleCard(
              solution = AdBlockSolution.UBLOCK_ORIGIN,
              checked = settings.ublockOriginSolutionEnabled,
              masterEnabled = settings.ublockEnabled,
              activeRuleCount = stats.ublockOriginRules,
              catalogRuleCount = stats.catalogUblockRules,
              testTag = "solution_switch_ublock_origin",
              onCheckedChange = { enabled -> onToggleSolution(AdBlockSolution.UBLOCK_ORIGIN, enabled) },
            )
            SolutionToggleCard(
              solution = AdBlockSolution.GHOSTERY,
              checked = settings.ghosterySolutionEnabled,
              masterEnabled = settings.ublockEnabled,
              activeRuleCount = stats.ghosteryRules,
              catalogRuleCount = stats.catalogGhosteryRules,
              testTag = "solution_switch_ghostery",
              onCheckedChange = { enabled -> onToggleSolution(AdBlockSolution.GHOSTERY, enabled) },
            )
            SolutionToggleCard(
              solution = AdBlockSolution.ADBLOCK,
              checked = settings.adblockSolutionEnabled,
              masterEnabled = settings.ublockEnabled,
              activeRuleCount = stats.adblockRules,
              catalogRuleCount = stats.catalogAdblockRules,
              testTag = "solution_switch_adblock",
              onCheckedChange = { enabled -> onToggleSolution(AdBlockSolution.ADBLOCK, enabled) },
            )
          }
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
            label = { Text("Custom AdBlocker Rules (uBO / ABP Syntax)") },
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
private fun SolutionToggleCard(
  solution: AdBlockSolution,
  checked: Boolean,
  masterEnabled: Boolean,
  activeRuleCount: Int,
  catalogRuleCount: Int,
  testTag: String,
  onCheckedChange: (Boolean) -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val isRunning = masterEnabled && checked
  val countLabel =
    when {
      isRunning && activeRuleCount > 0 -> "$activeRuleCount rules"
      catalogRuleCount > 0 -> "$catalogRuleCount rules"
      else -> ""
    }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = voltColors.omniboxSurface,
    border =
      BorderStroke(
        1.dp,
        if (isRunning) voltColors.emeraldShield.copy(alpha = 0.35f) else voltColors.cardBorder,
      ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = solution.displayName,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color =
              if (isRunning) MaterialTheme.colorScheme.onSurface
              else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (countLabel.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color =
                if (isRunning) voltColors.emeraldShield.copy(alpha = 0.14f)
                else voltColors.cardSurface,
            ) {
              Text(
                text = countLabel,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (isRunning) voltColors.emeraldShield
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
        }
        Text(
          text = solution.focusSummary,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Switch(
        checked = checked,
        enabled = masterEnabled,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.testTag(testTag),
      )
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
