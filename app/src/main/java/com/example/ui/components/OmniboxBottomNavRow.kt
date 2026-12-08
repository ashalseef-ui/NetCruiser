package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BrowserTabState
import com.example.ui.theme.LocalVoltColors
import kotlin.math.abs

/** Top gesture drag pill handle for the phone bottom omnibox deck. */
@Composable
internal fun OmniboxDragHandle(
  tabCount: Int,
  tabSwipeDragX: Float,
  focusManager: FocusManager,
  haptics: HapticFeedback,
  onTabSwipeDragXChange: (Float) -> Unit,
  onSwipeLeft: () -> Unit,
  onSwipeRight: () -> Unit,
  onOpenTabs: () -> Unit,
  onDismissTrayAndFocus: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val latestOnSwipeLeft by rememberUpdatedState(onSwipeLeft)
  val latestOnSwipeRight by rememberUpdatedState(onSwipeRight)
  val latestOnOpenTabs by rememberUpdatedState(onOpenTabs)

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .height(18.dp)
        .pointerInput(tabCount) {
          var sumX = 0f
          var sumY = 0f
          detectDragGestures(
            onDragStart = {
              sumX = 0f
              sumY = 0f
              onTabSwipeDragXChange(0f)
            },
            onDrag = { change, dragAmount ->
              change.consume()
              sumX += dragAmount.x
              sumY += dragAmount.y
              if (tabCount > 1 && abs(sumX) > abs(sumY)) {
                onTabSwipeDragXChange(sumX)
              }
            },
            onDragEnd = {
              if (abs(sumX) > abs(sumY)) {
                if (tabCount > 1) {
                  if (sumX > 48f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnSwipeRight()
                  } else if (sumX < -48f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnSwipeLeft()
                  }
                }
              } else if (sumY < -28f) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnOpenTabs()
              } else if (sumY > 28f) {
                onDismissTrayAndFocus()
                focusManager.clearFocus()
              }
              onTabSwipeDragXChange(0f)
            },
            onDragCancel = { onTabSwipeDragXChange(0f) },
          )
        }
        .testTag("omnibox_gesture_handle"),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier =
        Modifier.width(36.dp)
          .height(3.5.dp)
          .clip(CircleShape)
          .background(
            if (abs(tabSwipeDragX) >= 48f) voltColors.brandAccent else voltColors.cardBorder
          )
    )
  }
}

/** Live pill previewing the adjacent tab title during horizontal swipe gestures. */
@Composable
internal fun OmniboxTabPeekBanner(
  visible: Boolean,
  tabSwipeDragX: Float,
  previousTabTitle: String,
  nextTabTitle: String,
) {
  val voltColors = LocalVoltColors.current
  AnimatedVisibility(visible = visible) {
    val isSwipingNext = tabSwipeDragX < 0f
    val peekTitle =
      if (isSwipingNext) nextTabTitle.ifBlank { "Next Tab" }
      else previousTabTitle.ifBlank { "Previous Tab" }
    val armed = abs(tabSwipeDragX) >= 48f
    Box(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
      contentAlignment = Alignment.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(100.dp),
        color = if (armed) voltColors.brandAccent.copy(alpha = 0.18f) else voltColors.cardSurface,
        border = BorderStroke(1.dp, if (armed) voltColors.brandAccent else voltColors.cardBorder),
      ) {
        Text(
          text = if (isSwipingNext) "$peekTitle  →" else "←  $peekTitle",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = if (armed) voltColors.brandAccent else MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
      }
    }
  }
}

/** 6-slot ergonomic bottom action bar (Back, Forward, Home/Private, Tabs counter, VPN, Menu). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OmniboxBottomNavRow(
  tab: BrowserTabState,
  tabCount: Int,
  isVpnActive: Boolean,
  haptics: HapticFeedback,
  onBack: () -> Unit,
  onForward: () -> Unit,
  onHome: () -> Unit,
  onNewPrivateTab: () -> Unit,
  onOpenTabs: () -> Unit,
  onOpenVpnSheet: () -> Unit,
  onOpenMenu: () -> Unit,
  onTabSwipeDragXChange: (Float) -> Unit,
  onSwipeLeft: () -> Unit,
  onSwipeRight: () -> Unit,
) {
  val voltColors = LocalVoltColors.current
  val latestOnSwipeLeft by rememberUpdatedState(onSwipeLeft)
  val latestOnSwipeRight by rememberUpdatedState(onSwipeRight)

  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(
      onClick = onBack,
      enabled = !tab.isSpeedDial,
      modifier = Modifier.weight(1f).testTag("nav_back_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = stringResource(R.string.cd_back),
        tint =
          if (!tab.isSpeedDial) MaterialTheme.colorScheme.onSurface
          else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
      )
    }

    IconButton(
      onClick = onForward,
      enabled = tab.canGoForward || (tab.isSpeedDial && tab.url.isNotBlank()),
      modifier = Modifier.weight(1f).testTag("nav_forward_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
        contentDescription = stringResource(R.string.cd_forward),
        tint =
          if (tab.canGoForward || (tab.isSpeedDial && tab.url.isNotBlank()))
            MaterialTheme.colorScheme.onSurface
          else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
      )
    }

    // Home (Tap = Start Page, Long-press = New Private Tab)
    Box(
      modifier =
        Modifier.weight(1f)
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(12.dp))
          .combinedClickable(
            onClick = onHome,
            onLongClick = {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              onNewPrivateTab()
            },
          )
          .testTag("nav_home_button"),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Default.Home,
        contentDescription = stringResource(R.string.cd_home),
        tint = if (tab.isSpeedDial) voltColors.brandAccent else MaterialTheme.colorScheme.onSurface,
      )
    }

    // Tabs Switcher Counter (Tap = open Tab Deck, Swipe L/R = switch tabs)
    Box(
      modifier =
        Modifier.weight(1f)
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(12.dp))
          .pointerInput(Unit) {
            var horizontalSum = 0f
            detectHorizontalDragGestures(
              onDragStart = {
                horizontalSum = 0f
                onTabSwipeDragXChange(0f)
              },
              onHorizontalDrag = { change, dragAmount ->
                change.consume()
                horizontalSum += dragAmount
                onTabSwipeDragXChange(horizontalSum)
              },
              onDragEnd = {
                if (horizontalSum > 48f) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  latestOnSwipeRight()
                } else if (horizontalSum < -48f) {
                  haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  latestOnSwipeLeft()
                }
                onTabSwipeDragXChange(0f)
              },
              onDragCancel = { onTabSwipeDragXChange(0f) },
            )
          }
          .clickable(onClick = onOpenTabs)
          .padding(vertical = 8.dp)
          .testTag("nav_tabs_button"),
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier =
          Modifier.size(23.dp)
            .border(
              width = 1.8.dp,
              color =
                if (tab.isIncognito) voltColors.incognitoAccent
                else MaterialTheme.colorScheme.onSurface,
              shape = RoundedCornerShape(7.dp),
            ),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = if (tabCount > 99) "∞" else "$tabCount",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
          color =
            if (tab.isIncognito) voltColors.incognitoAccent
            else MaterialTheme.colorScheme.onSurface,
        )
      }
    }

    // Tunnel / VPN / Proxy Control Button with Live Status Dot
    Box(
      modifier =
        Modifier.weight(1f)
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(12.dp))
          .clickable(onClick = onOpenVpnSheet)
          .testTag("omnibox_vpn_button"),
      contentAlignment = Alignment.Center,
    ) {
      Box {
        Icon(
          imageVector = Icons.Default.Public,
          contentDescription = stringResource(R.string.cd_vpn_status),
          tint = if (isVpnActive) voltColors.emeraldShield else MaterialTheme.colorScheme.onSurface,
        )
        if (isVpnActive) {
          Box(
            modifier =
              Modifier.align(Alignment.TopEnd)
                .offset(x = 3.dp, y = (-2).dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(voltColors.emeraldShield)
          )
        }
      }
    }

    // Command Menu
    IconButton(
      onClick = onOpenMenu,
      modifier = Modifier.weight(1f).testTag("nav_menu_button"),
    ) {
      Icon(
        imageVector = Icons.Default.Menu,
        contentDescription = stringResource(R.string.cd_menu),
        tint = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
