package com.example.vpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.example.browser.VoltSpeedEngine
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.vpn.coordinator.RelayTunnelController
import com.example.vpn.coordinator.WireGuardTunnelController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class VpnProxyCoordinator(
  private val app: Application,
  private val repository: BrowserRepository,
  private val speedEngine: VoltSpeedEngine,
  private val scope: CoroutineScope,
  private val settingsFlow: StateFlow<BrowserSettings>,
  private val activeTabProvider: () -> BrowserTabState,
  private val onReloadActiveTab: () -> Unit,
  private val onStopAllWebViewLoads: () -> Unit,
  private val onKillSwitchBlockingChanged: (Boolean) -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  val relayManager = PublicRelayManager()
  private val wireGuardManager = WireGuardManager(app)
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
      onStopDnsVpn = { silent -> stopDnsVpn(silent) },
      onRefreshExitIp = { relayController.refreshExitIp() },
      onStopAllWebViewLoads = onStopAllWebViewLoads,
      onKillSwitchBlockingChanged = onKillSwitchBlockingChanged,
      onShowMessage = onShowMessage,
    )

  val vpnState: StateFlow<VpnTunnelState> =
    combine(_vpnRelayState, VoltVpnService.runtimeStats) { local, runtime ->
        local.copy(
          isDnsVpnActive = runtime.isRunning,
          activeDohProvider = if (runtime.isRunning) runtime.activeProvider else local.activeDohProvider,
          queriesEncrypted = runtime.queriesEncrypted,
          lastDnsLatencyMs = runtime.lastLatencyMs,
          statusMessage = runtime.errorMessage ?: local.statusMessage,
        )
      }
      .stateIn(scope, SharingStarted.Eagerly, VpnTunnelState())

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
        activeDohProvider = initialSettings.preferredDohProvider,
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

    if (!startedWireGuardOnBoot && initialSettings.autoDnsVpnOnLaunchEnabled && VpnService.prepare(app) == null) {
      startDnsVpnService()
    }
    if (!startedWireGuardOnBoot && initialSettings.autoProxyOnLaunchEnabled) {
      autoConnectFastestRelay(fastStartup = true)
    }
  }

  fun handleMainFrameNetworkError(tabId: String, isProxyOrNetworkError: Boolean) =
    relayController.handleMainFrameNetworkError(tabId, isProxyOrNetworkError)

  fun toggleAutoWireGuardOnLaunch(enabled: Boolean) = wireGuardController.toggleAutoWireGuardOnLaunch(enabled)

  fun toggleWireGuardKillSwitch(enabled: Boolean) = wireGuardController.toggleWireGuardKillSwitch(enabled)

  fun resetKillSwitch() = wireGuardController.resetKillSwitch()

  fun markPublicProxyWarned() {
    scope.launch { repository.preferences.setPublicProxyWarned(true) }
  }

  fun toggleAutoProxyOnLaunch(enabled: Boolean) = relayController.toggleAutoProxyOnLaunch(enabled)

  fun toggleAutoProxyFailover(enabled: Boolean) {
    scope.launch { repository.preferences.setAutoProxyFailover(enabled) }
  }

  fun toggleAutoDnsVpnOnLaunch(enabled: Boolean) {
    scope.launch { repository.preferences.setAutoDnsVpnOnLaunch(enabled) }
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
    if (_vpnRelayState.value.activeRelay != null) disconnectRelay() else autoConnectFastestRelay()
  }

  fun prepareVpnConsentIntent(): Intent? = VpnService.prepare(app)

  fun startDnsVpnService() {
    scope.launch {
      wireGuardController.disconnectBeforeStartingDnsVpn()
      if (_vpnRelayState.value.isKillSwitchTripped) {
        onKillSwitchBlockingChanged(false)
        relayManager.clearWebViewProxy {}
        speedEngine.setActiveProxy(null)
        _vpnRelayState.update { it.copy(isKillSwitchTripped = false) }
      }
      val provider = _vpnRelayState.value.activeDohProvider
      val intent =
        Intent(app, VoltVpnService::class.java).apply {
          action = VoltVpnService.ACTION_START
          putExtra(VoltVpnService.EXTRA_DOH_PROVIDER, provider.name)
        }
      ContextCompat.startForegroundService(app, intent)
      onShowMessage("Encrypted DNS VPN active (${provider.displayName})")
    }
  }

  fun stopDnsVpn(silent: Boolean = false) {
    val intent =
      Intent(app, VoltVpnService::class.java).apply {
        action = VoltVpnService.ACTION_STOP
      }
    app.startService(intent)
    if (!silent) onShowMessage("Encrypted DNS VPN disconnected")
  }

  fun selectDohProvider(provider: DohProvider) {
    _vpnRelayState.update { it.copy(activeDohProvider = provider) }
    scope.launch { repository.preferences.setPreferredDohProvider(provider) }
    if (VoltVpnService.runtimeStats.value.isRunning) {
      startDnsVpnService()
    }
  }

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
    if (VoltVpnService.runtimeStats.value.isRunning) {
      runCatching {
        app.startService(Intent(app, VoltVpnService::class.java).apply { action = VoltVpnService.ACTION_STOP })
      }
      runCatching { app.stopService(Intent(app, VoltVpnService::class.java)) }
    }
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
