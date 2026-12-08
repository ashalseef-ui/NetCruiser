package com.example.browser

import android.app.Application
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.core.net.toUri

/**
 * Encapsulates system Autofill availability queries and Android Autofill settings delegation.
 */
object SocialHubHelper {

  fun isAutofillEnabled(app: Application): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return runCatching {
      val manager = app.getSystemService(AutofillManager::class.java)
      manager != null && manager.isEnabled && manager.hasEnabledAutofillServices()
    }.getOrDefault(false)
  }

  fun openAutofillSettings(app: Application): Boolean {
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
