package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.core.net.toUri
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
    hasSystemAutofill.value = isSystemAutofillEnabled(app)
  }

  fun triggerSocialAutofill() {
    val tab = activeTabProvider()
    if (tab.isSpeedDial) {
      onShowMessage("Open a website login page first, then tap Fill login")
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
    if (!openSystemAutofillSettings(app)) {
      onShowMessage("Open Android Settings > Passwords & accounts to enable Autofill")
    }
  }

  private fun isSystemAutofillEnabled(app: Application): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return runCatching {
      val manager = app.getSystemService(AutofillManager::class.java)
      manager != null && manager.isEnabled && manager.hasEnabledAutofillServices()
    }.getOrDefault(false)
  }

  private fun openSystemAutofillSettings(app: Application): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val opened =
        runCatching {
          val intent =
            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
              data = "package:${app.packageName}".toUri()
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
          app.startActivity(intent)
          true
        }.getOrDefault(false)
      if (opened) return true
    }
    return runCatching {
      app.startActivity(
        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
      true
    }.getOrDefault(false)
  }
}
