package com.example.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalVoltColors

/** Start page workspace combining NetCruiser status header, inline search hero, telemetry, and pinned tiles. */
@Composable
fun SpeedDialHome(
  isIncognito: Boolean,
  settings: BrowserSettings,
  sessionDataUsedBytes: Long,
  isVpnActive: Boolean,
  speedDialItems: List<BookmarkEntity>,
  onOpenUrl: (String) -> Unit,
  onPrewarmUrl: (String) -> Unit,
  onNewPrivateTab: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onOpenVpnSheet: () -> Unit,
  onRequestExit: () -> Unit,
  onAddSpeedDialClick: () -> Unit,
  onLongPressTile: (BookmarkEntity) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalVoltColors.current
  val haptics = LocalHapticFeedback.current
  val focusManager = LocalFocusManager.current
  val isLight = settings.themeMode == AppThemeMode.ZEN_LIGHT
  var homeSearchQuery by remember { mutableStateOf("") }

  val backdropBrush =
    if (isLight) {
      Brush.verticalGradient(colors = listOf(Color(0xFFEBE4D7).copy(alpha = 0.55f), Color.Transparent))
    } else {
      Brush.verticalGradient(colors = listOf(voltColors.brandAccent.copy(alpha = 0.08f), Color.Transparent))
    }

  Box(
    modifier = modifier.fillMaxSize().background(backdropBrush),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 860.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        SpeedDialTopHeader(
          isIncognito = isIncognito,
          sessionDataUsedBytes = sessionDataUsedBytes,
          onOpenSecuritySheet = onOpenSecuritySheet,
          onNewPrivateTab = onNewPrivateTab,
          onRequestExit = onRequestExit,
        )
      }

      item {
        SpeedDialHeroCard(
          isIncognito = isIncognito,
          isLight = isLight,
          settings = settings,
          isVpnActive = isVpnActive,
          homeSearchQuery = homeSearchQuery,
          focusManager = focusManager,
          onQueryChange = { homeSearchQuery = it },
          onOpenVpnSheet = onOpenVpnSheet,
          onSubmitSearch = { query ->
            onOpenUrl(query)
            homeSearchQuery = ""
          },
        )
      }

      item {
        SpeedDialMetricsRow(
          settings = settings,
          onOpenSecuritySheet = onOpenSecuritySheet,
        )
      }

      item {
        SpeedDialPinnedSection(
          speedDialItems = speedDialItems,
          haptics = haptics,
          onAddSpeedDialClick = onAddSpeedDialClick,
          onPrewarmUrl = onPrewarmUrl,
          onOpenUrl = onOpenUrl,
          onLongPressTile = onLongPressTile,
        )
      }
    }
  }
}
