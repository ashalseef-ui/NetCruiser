package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BrowserTabState
import com.example.data.SearchEngine
import com.example.ui.theme.LocalVoltColors
import com.example.ui.theme.badgeAccentColor
import kotlin.math.abs

/**
 * Primary omnibox input capsule with security shield badge, swipeable search-engine pill,
 * URL/query field, reload/hard-reload controls, and trailing Media Studio pill trigger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RowScope.OmniboxAddressCapsule(
  tab: BrowserTabState,
  searchEngine: SearchEngine,
  adBlockerEnabled: Boolean,
  inputText: String,
  isFocused: Boolean,
  isEngineTrayOpen: Boolean,
  focusManager: FocusManager,
  haptics: HapticFeedback,
  onInputTextChange: (String) -> Unit,
  onFocusChange: (Boolean) -> Unit,
  onToggleEngineTray: () -> Unit,
  onCommitNavigate: (String) -> Unit,
  onQueryChange: (String) -> Unit,
  onCycleSearchEngine: (Int) -> Unit,
  onReloadOrStop: () -> Unit,
  onHardReload: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onOpenTabs: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  var swipeDirection by remember { mutableIntStateOf(1) }

  val latestOnCycleEngine by rememberUpdatedState(onCycleSearchEngine)
  val latestOnOpenTabs by rememberUpdatedState(onOpenTabs)
  val latestIsFocused by rememberUpdatedState(isFocused)

  val capsuleShape = RoundedCornerShape(18.dp)
  val engineAccent = searchEngine.badgeAccentColor(voltColors.isLightTheme)
  val capsuleBorderColor =
    when {
      isFocused -> voltColors.brandAccent.copy(alpha = 0.85f)
      isEngineTrayOpen -> engineAccent
      tab.isIncognito -> voltColors.incognitoAccent.copy(alpha = 0.55f)
      else -> voltColors.cardBorder
    }

  Row(
    modifier =
      Modifier.weight(1f)
        .heightIn(min = 48.dp)
        .clip(capsuleShape)
        .background(voltColors.omniboxSurface)
        .border(
          width = if (isFocused || isEngineTrayOpen) 1.5.dp else 1.dp,
          color = capsuleBorderColor,
          shape = capsuleShape,
        )
        .pointerInput(Unit) {
          var sumX = 0f
          var sumY = 0f
          detectDragGestures(
            onDragStart = {
              sumX = 0f
              sumY = 0f
            },
            onDrag = { change, dragAmount ->
              if (!latestIsFocused) {
                change.consume()
                sumX += dragAmount.x
                sumY += dragAmount.y
              }
            },
            onDragEnd = {
              if (latestIsFocused) return@detectDragGestures
              if (abs(sumX) > abs(sumY) && abs(sumX) > 42f) {
                val step = if (sumX < 0f) 1 else -1
                swipeDirection = step
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                latestOnCycleEngine(step)
              } else if (sumY < -44f && abs(sumY) > abs(sumX)) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnOpenTabs()
              }
            },
          )
        }
        .padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    // Security / uBlock Origin State Button
    val adShieldOff = !adBlockerEnabled || tab.isAdBlockPausedForSite
    val shieldTint =
      when {
        tab.isMediaCompatBypassEnabled || adShieldOff -> voltColors.amberAccent
        tab.isIncognito -> voltColors.incognitoAccent
        !tab.isSpeedDial && !tab.isSecure -> voltColors.amberAccent
        else -> voltColors.emeraldShield
      }
    Row(
      modifier =
        Modifier.minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(14.dp))
          .background(shieldTint.copy(alpha = 0.14f))
          .clickable(onClick = onOpenSecuritySheet)
          .padding(horizontal = 8.dp, vertical = 8.dp)
          .testTag("security_shield_button"),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector =
          when {
            tab.isMediaCompatBypassEnabled -> Icons.Default.Warning
            tab.isIncognito -> Icons.Outlined.VisibilityOff
            tab.isSpeedDial -> Icons.Default.Shield
            tab.isSecure -> Icons.Default.Lock
            else -> Icons.Default.Warning
          },
        contentDescription = stringResource(R.string.cd_security_shield),
        tint = shieldTint,
        modifier = Modifier.size(16.dp),
      )
      if (!tab.isSpeedDial && tab.trackersBlockedOnPage > 0) {
        Text(
          text = if (tab.trackersBlockedOnPage > 99) "99+" else "${tab.trackersBlockedOnPage}",
          style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
          color = shieldTint,
          maxLines = 1,
          softWrap = false,
        )
      }
    }

    // Search Engine Pill (Tap = open tray, Swipe = cycle engine)
    Box(
      modifier =
        Modifier.minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(12.dp))
          .pointerInput(Unit) {
            var dragSum = 0f
            detectHorizontalDragGestures(
              onDragStart = { dragSum = 0f },
              onHorizontalDrag = { change, dragAmount ->
                change.consume()
                dragSum += dragAmount
              },
              onDragEnd = {
                if (abs(dragSum) > 26f) {
                  val step = if (dragSum < 0f) 1 else -1
                  swipeDirection = step
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  latestOnCycleEngine(step)
                }
              },
            )
          }
          .combinedClickable(
            onClick = {
              haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onToggleEngineTray()
            },
            onLongClick = {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              swipeDirection = 1
              latestOnCycleEngine(1)
            },
          )
          .padding(horizontal = 3.dp, vertical = 4.dp)
          .testTag("omnibox_search_engine_button"),
      contentAlignment = Alignment.Center,
    ) {
      AnimatedContent(
        targetState = searchEngine,
        transitionSpec = {
          val dir = swipeDirection
          (slideInHorizontally { width -> dir * width / 2 } + fadeIn()) togetherWith
            (slideOutHorizontally { width -> -dir * width / 2 } + fadeOut())
        },
        label = "omnibox_engine_badge",
      ) { targetEngine ->
        val badgeColor = targetEngine.badgeAccentColor(voltColors.isLightTheme)
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
          modifier =
            Modifier.clip(RoundedCornerShape(10.dp))
              .background(badgeColor.copy(alpha = 0.14f))
              .padding(start = 6.dp, top = 5.dp, end = 3.dp, bottom = 5.dp),
        ) {
          Text(
            text = targetEngine.badgeCode,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold),
            color = badgeColor,
            maxLines = 1,
            softWrap = false,
          )
          Icon(
            imageVector =
              if (isEngineTrayOpen) Icons.Default.KeyboardArrowUp
              else Icons.Default.KeyboardArrowDown,
            contentDescription =
              stringResource(R.string.cd_search_engine_selector, targetEngine.displayName),
            tint = badgeColor,
            modifier = Modifier.size(13.dp),
          )
        }
      }
    }

    // Input / Address display
    Box(
      modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
      contentAlignment = Alignment.CenterStart,
    ) {
      if (inputText.isEmpty()) {
        Text(
          text = "Search ${searchEngine.shortLabel} or type URL",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      BasicTextField(
        value = inputText,
        onValueChange = { next ->
          onInputTextChange(next)
          onQueryChange(next)
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(voltColors.brandAccent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions =
          KeyboardActions(
            onGo = {
              focusManager.clearFocus()
              onCommitNavigate(inputText)
            }
          ),
        modifier =
          Modifier.fillMaxWidth()
            .onFocusChanged { state ->
              onFocusChange(state.isFocused)
              if (state.isFocused && !tab.isSpeedDial && inputText.isEmpty()) {
                onInputTextChange(tab.url)
              }
            }
            .testTag("omnibox_input"),
      )
    }

    if (isFocused && inputText.isNotEmpty()) {
      IconButton(
        onClick = { onInputTextChange("") },
        modifier = Modifier.minimumInteractiveComponentSize().testTag("omnibox_clear_button"),
      ) {
        Icon(
          imageVector = Icons.Default.Close,
          contentDescription = "Clear address",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(16.dp),
        )
      }
      IconButton(
        onClick = {
          focusManager.clearFocus()
          onCommitNavigate(inputText)
        },
        modifier = Modifier.minimumInteractiveComponentSize().testTag("omnibox_go_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Filled.ArrowForward,
          contentDescription = stringResource(R.string.cd_omnibox_go),
          tint = voltColors.brandAccent,
          modifier = Modifier.size(18.dp),
        )
      }
    } else if (!tab.isSpeedDial) {
      Box(
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
              onClick = onReloadOrStop,
              onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onHardReload()
              },
            )
            .testTag("omnibox_reload_button"),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (tab.isLoading) Icons.Default.Close else Icons.Default.Refresh,
          contentDescription =
            if (tab.isLoading) stringResource(R.string.cd_stop)
            else stringResource(R.string.cd_reload),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

/** Trailing Media Studio pill button displaying sniffed video count. */
@Composable
internal fun MediaStudioTriggerPill(
  detectedMediaCount: Int,
  onOpenMediaHub: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val hasSniffedMedia = detectedMediaCount > 0
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = if (hasSniffedMedia) voltColors.brandAccent else voltColors.cardSurface,
    border = if (hasSniffedMedia) null else BorderStroke(1.dp, voltColors.cardBorder),
    modifier =
      Modifier.minimumInteractiveComponentSize()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onOpenMediaHub)
        .testTag("media_detected_pill"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = if (hasSniffedMedia) 12.dp else 13.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = Icons.Default.PlayArrow,
        contentDescription = stringResource(R.string.cd_media_detected),
        tint = if (hasSniffedMedia) voltColors.onBrandAccent else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(19.dp),
      )
      if (hasSniffedMedia) {
        Text(
          text = "$detectedMediaCount",
          style = MaterialTheme.typography.labelLarge,
          color = voltColors.onBrandAccent,
        )
      }
    }
  }
}
