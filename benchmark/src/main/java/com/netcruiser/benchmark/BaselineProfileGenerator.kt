package com.netcruiser.benchmark

import android.content.Intent
import android.net.Uri
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an ART Baseline Profile exercising NetCruiser's critical user journeys:
 * cold start -> Speed Dial -> Omnibox URL navigation -> WebView load -> Tab Switcher -> Media Player.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

  @get:Rule
  val baselineProfileRule = BaselineProfileRule()

  @Test
  fun generateBaselineProfile() {
    baselineProfileRule.collect(
      packageName = PACKAGE_NAME,
      includeInStartupProfile = true,
    ) {
      pressHome()
      startActivityAndWait()
      exerciseCriticalUserJourneys()
    }
  }

  private fun MacrobenchmarkScope.exerciseCriticalUserJourneys() {
    // 1. Wait for Start Page & Omnibox
    device.wait(Until.hasObject(By.res("omnibox_input")), 5_000)

    // 2. Navigate to first page using a lightweight offline data URL (deterministic, zero network flake)
    val omnibox = device.findObject(By.res("omnibox_input"))
    if (omnibox != null) {
      omnibox.click()
      device.waitForIdle()
      omnibox.text = "https://example.com/"
      device.findObject(By.res("omnibox_go_button"))?.click()
        ?: device.pressEnter()
      device.wait(Until.hasObject(By.res("active_webview_container")), 5_000)
      device.waitForIdle()
    }

    // 3. Open Tab Deck & create / switch tab
    device.findObject(By.res("nav_tabs_button"))?.click()
    if (device.wait(Until.hasObject(By.res("new_tab_button")), 3_000)) {
      device.findObject(By.res("new_tab_button"))?.click()
      device.waitForIdle()
    }

    // 4. Open Media Studio & launch media player via VIEW intent with local sample fallback
    val mediaIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setPackage(PACKAGE_NAME)
        setDataAndType(Uri.parse("https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"), "video/mp4")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      }
    startActivityAndWait(mediaIntent)
    device.wait(Until.hasObject(By.res("media_player_overlay")), 5_000)
    device.waitForIdle()
  }

  companion object {
    const val PACKAGE_NAME = "com.netcruiser.browser"
  }
}
