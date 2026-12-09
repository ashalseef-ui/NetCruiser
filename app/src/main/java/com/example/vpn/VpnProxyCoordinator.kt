package com.example.vpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import com.example.BuildConfig
import com.example.browser.NetCruiserSpeedEngine
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.vpn.coordinator.RelayTunnelController
import com.example.vpn.coordinator.WireGuardTunnelController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class VpnProxyCoordinator(
  private val app: Application,
  private val repository: BrowserRepository,
  private val speedEngine: NetCruiserSpeedEngine,
  private val scope: CoroutineScope,
  private val settingsFlow: StateFlow<BrowserSettings>,
  private val activeTabProvider: () -> BrowserTabState,
  private val onReloadActiveTab: () -> Unit,
  private val onStopAllWebViewLoads: () -> Unit,
  private val onKillSwitchBlockingChanged: (Boolean) -> Unit,
  private val onShowMessage: (String) -> Unit,
  private val publicProxiesBuildEnabled: Boolean = BuildConfig.ENABLE_PUBLIC_PROXIES,
) {
  val relayManager = PublicRelayManager(isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking })
  private val wireGuardManager =
    WireGuardManager(app, isKillSwitchBlocking = { speedEngine.isKillSwitchBlocking })
  private val _vpnRelayState = MutableStateFlow(VpnTunnelState())

  private val relayController =
    RelayTunnelController(
      repository = repository,
      speedEngine = speedEngine,
      relayManager = relayManager,
      scope = scope,
      settingsFlow = settingsFlow,
      stateFlow = _vpnRelayState,
      activeTabProvider = activeTabProvider,
      onReloadActiveTab = onReloadActiveTab,
      onShowMessage = onShowMessage,
      publicProxiesBuildEnabled = publicProxiesBuildEnabled,
    )

  private val wireGuardController =
    WireGuardTunnelController(
      repository = repository,
      speedEngine = speedEngine,
      relayManager = relayManager,
      wireGuardManager = wireGuardManager,
      scope = scope,
      settingsFlow = settingsFlow,
      stateFlow = _vpnRelayState,
      onRefreshExitIp = { relayController.refreshExitIp() },
      onStopAllWebViewLoads = onStopAllWebViewLoads,
      onKillSwitchBlockingChanged = onKillSwitchBlockingChanged,
      onShowMessage = onShowMessage,
    )

  val vpnState: StateFlow<VpnTunnelState> = _vpnRelayState.asStateFlow()

  fun syncSavedConfigs(currentSettings: BrowserSettings) {
    val decryptFailed = currentSettings.warpConfigDecryptFailed || currentSettings.customWgConfigDecryptFailed
    _vpnRelayState.update { state ->
      state.copy(
        hasSavedWarpConfig = currentSettings.savedWarpConf.isNotBlank(),
        hasSavedCustomWgConf = currentSettings.savedCustomWgConf.isNotBlank(),
        warpConfigDecryptFailed = currentSettings.warpConfigDecryptFailed,
        customWgConfigDecryptFailed = currentSettings.customWgConfigDecryptFailed,
        statusMessage =
          if (decryptFailed && state.statusMessage == null) {
            "Saved WireGuard config could not be decrypted — please re-import"
          } else {
            state.statusMessage
          },
      )
    }
  }

  fun initializeOnStartup(initialSettings: BrowserSettings) {
    val decryptFailed = initialSettings.warpConfigDecryptFailed || initialSettings.customWgConfigDecryptFailed
    _vpnRelayState.update {
      it.copy(
        hasSavedWarpConfig = initialSettings.savedWarpConf.isNotBlank(),
        hasSavedCustomWgConf = initialSettings.savedCustomWgConf.isNotBlank(),
        warpConfigDecryptFailed = initialSettings.warpConfigDecryptFailed,
        customWgConfigDecryptFailed = initialSettings.customWgConfigDecryptFailed,
        statusMessage =
          if (decryptFailed) "Saved WireGuard config could not be decrypted — please re-import"
          else it.statusMessage,
      )
    }

    var startedWireGuardOnBoot = false
    if (initialSettings.autoWireGuardOnLaunchEnabled && VpnService.prepare(app) == null) {
      when {
        initialSettings.preferredWireGuardMode == WireGuardMode.CUSTOM_CONF &&
          initialSettings.savedCustomWgConf.isNotBlank() -> {
          startedWireGuardOnBoot = true
          connectCustomWireGuardConf(
            rawConf = initialSettings.savedCustomWgConf,
            profileName = initialSettings.savedCustomWgName.ifBlank { "Custom WireGuard" },
            persistConfig = false,
          )
        }
        initialSettings.savedWarpConf.isNotBlank() -> {
          startedWireGuardOnBoot = true
          connectCloudflareWarp(silentStartup = true)
        }
      }
    }

    if (!startedWireGuardOnBoot &&
      publicProxiesBuildEnabled &&
      initialSettings.publicScrapedProxiesEnabled &&
      initialSettings.autoProxyOnLaunchEnabled
    ) {
      autoConnectFastestRelay(fastStartup = true)
    }
  }

  fun handleMainFrameNetworkError(tabId: String, isProxyOrNetworkError: Boolean) =
    relayController.handleMainFrameNetworkError(tabId, isProxyOrNetworkError)

  fun toggleAutoWireGuardOnLaunch(enabled: Boolean) = wireGuardController.toggleAutoWireGuardOnLaunch(enabled)

  fun toggleWireGuardKillSwitch(enabled: Boolean) = wireGuardController.toggleWireGuardKillSwitch(enabled)

  fun resetKillSwitch() = wireGuardController.resetKillSwitch()

  fun setPublicProxiesOptIn(enabled: Boolean) {
    val effective = publicProxiesBuildEnabled && enabled
    scope.launch { repository.preferences.setPublicProxiesOptIn(effective) }
    if (!effective) {
      if (_vpnRelayState.value.activeRelay?.isPublicFreeRelay == true) {
        disconnectRelay()
      }
      _vpnRelayState.update { state ->
        state.copy(
          availableRelays = state.availableRelays.filterNot { it.isPublicFreeRelay },
          statusMessage =
            if (state.activeRelay?.isPublicFreeRelay == true) "Public proxies disabled."
            else state.statusMessage,
        )
      }
    }
  }

  fun markPublicProxyWarned() {
    scope.launch { repository.preferences.setPublicProxyWarned(true) }
  }

  fun toggleAutoProxyOnLaunch(enabled: Boolean) = relayController.toggleAutoProxyOnLaunch(enabled)

  fun toggleAutoProxyFailover(enabled: Boolean) {
    scope.launch { repository.preferences.setAutoProxyFailover(enabled) }
  }

  fun setProxyProtocolFilter(filter: ProxyProtocolFilter) {
    _vpnRelayState.update { it.copy(selectedProtocolFilter = filter) }
  }

  fun setProxyCountryFilter(countryCode: String) {
    _vpnRelayState.update { it.copy(selectedCountryFilter = countryCode) }
  }

  fun connectCustomProxy(rawAddress: String, protocol: String) =
    relayController.connectCustomProxy(rawAddress, protocol)

  fun connectCloudflareWarp(silentStartup: Boolean = false) =
    wireGuardController.connectCloudflareWarp(silentStartup)

  fun connectSavedCustomWireGuard() = wireGuardController.connectSavedCustomWireGuard()

  fun connectCustomWireGuardConf(
    rawConf: String,
    profileName: String = "Custom WireGuard",
    persistConfig: Boolean = true,
  ) = wireGuardController.connectCustomWireGuardConf(rawConf, profileName, persistConfig)

  fun disconnectWireGuard(silent: Boolean = false) = wireGuardController.disconnectWireGuard(silent)

  fun stopWireGuardStatsPolling() = wireGuardController.stopStatsPolling()

  fun toggleFreeAutoProxy() {
    if (_vpnRelayState.value.activeRelay != null) {
      disconnectRelay()
    } else if (publicProxiesBuildEnabled) {
      autoConnectFastestRelay()
    } else {
      onShowMessage("Public scraped proxies are disabled in this build.")
    }
  }

  fun prepareVpnConsentIntent(): Intent? = VpnService.prepare(app)

  fun refreshExitIp() = relayController.refreshExitIp()

  fun refreshPublicRelays() = relayController.refreshPublicRelays()

  fun autoConnectFastestRelay(reloadActiveTab: Boolean = false, fastStartup: Boolean = false) =
    relayController.autoConnectFastestRelay(reloadActiveTab, fastStartup)

  fun rotateToNextProxy(reloadActiveTab: Boolean = false) =
    relayController.rotateToNextProxy(reloadActiveTab)

  fun connectRelay(relay: PublicRelayNode, reloadActiveTab: Boolean = false) =
    relayController.connectRelay(relay, reloadActiveTab)

  fun disconnectRelay() = relayController.disconnectRelay()

  fun shutdownAndWipeState() {
    wireGuardController.markExpectedDisconnect()
    wireGuardController.stopStatsPolling()
    onKillSwitchBlockingChanged(false)
    speedEngine.setActiveProxy(null)
    relayManager.clearWebViewProxy {}
    relayController.clearSkippedRelays()
    _vpnRelayState.value = VpnTunnelState()
  }

  suspend fun disconnectWireGuardBlocking() {
    wireGuardController.markExpectedDisconnect()
    runCatching { wireGuardManager.disconnect() }
  }
}
