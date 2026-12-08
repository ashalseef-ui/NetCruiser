package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import com.example.browser.SocialHubHelper
import com.example.browser.WebViewTabPool
import com.example.data.BrowserTabState
import com.example.data.SocialAppShortcut
import kotlinx.coroutines.flow.MutableStateFlow

/** Handles the Social Hub quick-launch sidebar and Android Autofill framework triggers. */
internal class SocialHubActions(
  private val app: Application,
  private val webViewPool: WebViewTabPool,
  private val socialSidebarOpen: MutableStateFlow<Boolean>,
  private val socialApps: MutableStateFlow<List<SocialAppShortcut>>,
  private val hasSystemAutofill: MutableStateFlow<Boolean>,
  private val activeTabProvider: () -> BrowserTabState,
  private val onNavigate: (String) -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  fun refreshSocialAppStates() {
    socialApps.value = SocialHubHelper.buildShortcuts(app)
    hasSystemAutofill.value = SocialHubHelper.isAutofillEnabled(app)
  }

  fun toggleSocialSidebar() {
    val next = !socialSidebarOpen.value
    if (next) refreshSocialAppStates()
    socialSidebarOpen.value = next
  }

  fun closeSocialSidebar() {
    socialSidebarOpen.value = false
  }

  fun openSocialInBrowser(shortcut: SocialAppShortcut) {
    socialSidebarOpen.value = false
    onNavigate(shortcut.webUrl)
  }

  fun launchInstalledSocialApp(shortcut: SocialAppShortcut) {
    val launchIntent = app.packageManager.getLaunchIntentForPackage(shortcut.packageName)
    if (launchIntent != null) {
      launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      runCatching { app.startActivity(launchIntent) }
        .onFailure { onNavigate(shortcut.webUrl) }
      socialSidebarOpen.value = false
    } else {
      onShowMessage("${shortcut.name} app not installed — opening web version")
      openSocialInBrowser(shortcut)
    }
  }

  fun triggerSocialAutofill() {
    val tab = activeTabProvider()
    if (tab.isSpeedDial) {
      onShowMessage("Open Instagram or Facebook first, then tap Autofill Login")
      return
    }
    refreshSocialAppStates()
    val requested = webViewPool.requestAutofill(tab.id)
    if (requested) {
      socialSidebarOpen.value = false
      onShowMessage("System Autofill triggered — tap email or password box to fill saved login")
    } else if (!hasSystemAutofill.value) {
      openDeviceAutofillSettings()
    } else {
      onShowMessage("Tap the username or password box on the page to trigger device Autofill")
    }
  }

  fun openDeviceAutofillSettings() {
    if (!SocialHubHelper.openAutofillSettings(app)) {
      onShowMessage("Open Android Settings > Passwords & accounts to enable Autofill")
    }
  }
}
