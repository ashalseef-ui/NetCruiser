package com.netcruiser.benchmark

import android.content.Intent
import android.net.Uri
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end Macrobenchmark suite measuring:
 * 1) Cold Startup (CompilationMode.None vs Baseline Profile Partial)
 * 2) Start Page -> First Page Loaded (Omnibox + WebView + UBlockEngine interception)
 * 3) Tab Switch Deck interaction jank
 * 4) Opening the built-in Media3 Player
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class StartupAndJourneyBenchmark {

  @get:Rule
  val benchmarkRule = MacrobenchmarkRule()

  @Test
  fun coldStartupWithoutCompilation() = measureColdStartup(CompilationMode.None())

  @Test
  fun coldStartupWithBaselineProfile() = measureColdStartup(CompilationMode.Partial())

  private fun measureColdStartup(compilationMode: CompilationMode) {
    benchmarkRule.measureRepeated(
      packageName = PACKAGE_NAME,
      metrics = listOf(StartupTimingMetric()),
      compilationMode = compilationMode,
      iterations = 5,
      startupMode = StartupMode.COLD,
      setupBlock = { pressHome() },
    ) {
      startActivityAndWait()
      device.wait(Until.hasObject(By.res("omnibox_input")), 5_000)
    }
  }

  @Test
  fun startPageToFirstPageLoaded() {
    benchmarkRule.measureRepeated(
      packageName = PACKAGE_NAME,
      metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
      compilationMode = CompilationMode.Partial(),
      iterations = 5,
      startupMode = StartupMode.WARM,
      setupBlock = {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.res("omnibox_input")), 5_000)
      },
    ) {
      val omnibox = device.findObject(By.res("omnibox_input"))
      omnibox?.click()
      omnibox?.text = "data:text/html,<html><body><h1>NetCruiser Benchmark</h1></body></html>"
      device.findObject(By.res("omnibox_go_button"))?.click() ?: device.pressEnter()
      device.wait(Until.hasObject(By.res("active_webview_container")), 5_000)
    }
  }

  @Test
  fun tabSwitch() {
    benchmarkRule.measureRepeated(
      packageName = PACKAGE_NAME,
      metrics = listOf(FrameTimingMetric()),
      compilationMode = CompilationMode.Partial(),
      iterations = 5,
      startupMode = StartupMode.WARM,
      setupBlock = {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.res("nav_tabs_button")), 5_000)
      },
    ) {
      device.findObject(By.res("nav_tabs_button"))?.click()
      if (device.wait(Until.hasObject(By.res("new_tab_button")), 3_000)) {
        device.findObject(By.res("new_tab_button"))?.click()
      }
      device.wait(Until.hasObject(By.res("omnibox_input")), 3_000)
    }
  }

  @Test
  fun openMediaPlayer() {
    benchmarkRule.measureRepeated(
      packageName = PACKAGE_NAME,
      metrics = listOf(FrameTimingMetric()),
      compilationMode = CompilationMode.Partial(),
      iterations = 5,
      startupMode = StartupMode.WARM,
      setupBlock = {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.res("omnibox_input")), 5_000)
      },
    ) {
      val mediaIntent =
        Intent(Intent.ACTION_VIEW).apply {
          setPackage(PACKAGE_NAME)
          setDataAndType(
            Uri.parse("https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"),
            "video/mp4",
          )
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
      startActivityAndWait(mediaIntent)
      device.wait(Until.hasObject(By.res("media_player_overlay")), 5_000)
    }
  }

  companion object {
    const val PACKAGE_NAME = "com.netcruiser.browser"
  }
}
