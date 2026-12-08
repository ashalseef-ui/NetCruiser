package com.example.ui.viewmodel

import android.app.Application
import com.example.browser.SocialHubHelper
import com.example.browser.WebViewTabPool
import com.example.data.BrowserTabState
import kotlinx.coroutines.flow.MutableStateFlow

/** Handles Android system Password Manager / Autofill framework triggers for active tabs. */
internal class SocialHubActions(
  private val app: Application,
  private val webViewPool: WebViewTabPool,
  private val hasSystemAutofill: MutableStateFlow<Boolean>,
  private val activeTabProvider: () -> BrowserTabState,
  private val onCloseSheet: () -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  fun refreshSocialAppStates() {
    hasSystemAutofill.value = SocialHubHelper.isAutofillEnabled(app)
  }

  fun triggerSocialAutofill() {
    val tab = activeTabProvider()
    if (tab.isSpeedDial) {
      onShowMessage("Open a website login page first, then tap Autofill Login")
      return
    }
    refreshSocialAppStates()
    val requested = webViewPool.requestAutofill(tab.id)
    if (requested) {
      onCloseSheet()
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
