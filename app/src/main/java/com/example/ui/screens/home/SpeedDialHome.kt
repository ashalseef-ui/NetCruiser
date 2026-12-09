package com.example.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.BookmarkEntity
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalNetCruiserColors

/** Clean Start Page workspace combining NetCruiser status banner and pinned site tiles. */
@Composable
fun SpeedDialHome(
  isIncognito: Boolean,
  isWideScreen: Boolean = false,
  settings: BrowserSettings,
  isVpnActive: Boolean,
  speedDialItems: List<BookmarkEntity>,
  onOpenUrl: (String) -> Unit,
  onPrewarmUrl: (String) -> Unit,
  onNewPrivateTab: () -> Unit,
  onOpenSecuritySheet: () -> Unit,
  onOpenVpnSheet: () -> Unit,
  onAddSpeedDialClick: () -> Unit,
  onLongPressTile: (BookmarkEntity) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val voltColors = LocalNetCruiserColors.current
  val haptics = LocalHapticFeedback.current
  val isLight = settings.themeMode == AppThemeMode.ZEN_LIGHT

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
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        SpeedDialTopHeader(
          isIncognito = isIncognito,
          onNewPrivateTab = onNewPrivateTab,
        )
      }

      item {
        SpeedDialHeroCard(
          isIncognito = isIncognito,
          isLight = isLight,
          isWideScreen = isWideScreen,
          settings = settings,
          isVpnActive = isVpnActive,
          onOpenSecuritySheet = onOpenSecuritySheet,
          onOpenVpnSheet = onOpenVpnSheet,
        )
      }

      item {
        SpeedDialPinnedSection(
          speedDialItems = speedDialItems,
          liteModeEnabled = settings.liteModeEnabled,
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
