package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.browser.NetCruiserSpeedEngine
import com.example.data.AppDatabase
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.NetCruiserPreferences
import com.example.ui.screens.vpn.FreePublicVpnSheet
import com.example.ui.theme.NetCruiserTheme
import com.example.vpn.PublicRelayManager
import com.example.vpn.VpnProxyCoordinator
import com.example.vpn.VpnTunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase5PlayAndPolicyTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `preferences default to data saver OFF and https-only ON while preserving user changes and stripping public proxies when build flag is false`() =
    runBlocking {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val releasePrefs = NetCruiserPreferences(context, publicProxiesBuildEnabled = false)
      releasePrefs.clearAll()

      val defaults = releasePrefs.settings.first()
      assertFalse(defaults.liteModeEnabled)
      assertTrue(defaults.httpsOnlyEnabled)
      assertFalse(defaults.publicScrapedProxiesEnabled)
      assertFalse(defaults.autoProxyOnLaunchEnabled)

      // Attempts to opt into public scraped proxies must stay disabled when build flag is false
      releasePrefs.setPublicProxiesOptIn(true)
      releasePrefs.setAutoProxyOnLaunch(true)
      val afterAttempt = releasePrefs.settings.first()
      assertFalse(afterAttempt.publicScrapedProxiesEnabled)
      assertFalse(afterAttempt.autoProxyOnLaunchEnabled)

      // Explicit user changes for Data Saver and HTTPS-Only must be preserved across startup migration
      releasePrefs.setLiteMode(true)
      releasePrefs.setHttpsOnly(false)
      releasePrefs.ensureStartupVpnOffDefault()
      val preserved = releasePrefs.settings.first()
      assertTrue(preserved.liteModeEnabled)
      assertFalse(preserved.httpsOnlyEnabled)

      // Restore clean defaults for subsequent tests
      releasePrefs.clearAll()
    }

  @Test
  fun `relay coordinator blocks public scraped relays when build flag is false while keeping custom proxies functional`() {
    val customParsed = PublicRelayManager.parseSingleProxy("user:pass@198.51.100.10:8080", "HTTP")
    assertNotNull(customParsed)
    assertFalse(customParsed!!.isPublicFreeRelay)

    val scrapedRelay =
      PublicRelayManager.parsePlainProxyLines("203.0.113.5:8080", "HTTP", source = "ProxyScrape").first()
    assertTrue(scrapedRelay.isPublicFreeRelay)

    val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    val db = AppDatabase.getInstance(context)
    val prefs = NetCruiserPreferences(context, publicProxiesBuildEnabled = false)
    val repo = BrowserRepository(db, prefs)
    val speedEngine = NetCruiserSpeedEngine(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val settingsFlow = MutableStateFlow(BrowserSettings(publicScrapedProxiesEnabled = true))
    val messages = mutableListOf<String>()

    val coordinator =
      VpnProxyCoordinator(
        app = context,
        repository = repo,
        speedEngine = speedEngine,
        scope = scope,
        settingsFlow = settingsFlow,
        activeTabProvider = { BrowserTabState() },
        onReloadActiveTab = {},
        onStopAllWebViewLoads = {},
        onKillSwitchBlockingChanged = {},
        onShowMessage = { messages.add(it) },
        publicProxiesBuildEnabled = false,
      )

    coordinator.refreshPublicRelays()
    coordinator.autoConnectFastestRelay(reloadActiveTab = false, fastStartup = false)
    coordinator.connectRelay(scrapedRelay, reloadActiveTab = false)

    assertEquals(3, messages.size)
    assertTrue(messages.all { it.contains("disabled in this build", ignoreCase = true) })
    assertFalse(coordinator.vpnState.value.isFetchingRelays)
    assertFalse(coordinator.vpnState.value.isConnectingRelay)

    scope.cancel()
    speedEngine.shutdown()
  }

  @Test
  fun `vpn sheet removes public proxy controls when build flag is false and keeps WireGuard and Custom Proxy under Advanced`() {
    composeTestRule.setContent {
      NetCruiserTheme {
        FreePublicVpnSheet(
          state = VpnTunnelState(),
          settings = BrowserSettings(),
          onConnectWarp = {},
          onConnectSavedCustomWg = {},
          onConnectCustomWgConf = { _, _ -> },
          onDisconnectWireGuard = {},
          onToggleAutoWireGuardOnLaunch = {},
          onToggleWireGuardKillSwitch = {},
          onResetKillSwitch = {},
          onRefreshRelays = {},
          onAutoConnectFastestRelay = {},
          onRotateProxy = {},
          onConnectRelay = {},
          onDisconnectRelay = {},
          onToggleAutoProxyFailover = {},
          onToggleAutoProxyOnLaunch = {},
          onSetPublicProxiesOptIn = {},
          onSelectProtocolFilter = {},
          onSelectCountryFilter = {},
          onConnectCustomProxy = { _, _ -> },
          onDismiss = {},
          enablePublicProxiesFeature = false,
        )
      }
    }

    composeTestRule.onNodeWithTag("vpn_advanced_section_toggle").assertIsDisplayed()
    composeTestRule.onNodeWithText("Advanced").assertIsDisplayed()
    composeTestRule.onNodeWithText("WireGuard VPN").assertIsDisplayed()
    composeTestRule.onNodeWithText("Custom Proxy").assertIsDisplayed()

    // Expand Custom Proxy card and ensure custom proxy controls exist while public scraped proxies are absent
    composeTestRule.onNodeWithText("Custom Proxy").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("custom_proxy_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("public_proxies_opt_in_switch").assertDoesNotExist()
    composeTestRule.onNodeWithText("Public Scraped Proxies (Optional)").assertDoesNotExist()
  }
}
