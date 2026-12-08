package com.example.vpn.coordinator

import com.example.browser.VoltSpeedEngine
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.vpn.PublicRelayManager
import com.example.vpn.VoltVpnService
import com.example.vpn.VpnTunnelState
import com.example.vpn.WireGuardManager
import com.example.vpn.WireGuardMode
import java.net.InetSocketAddress
import java.net.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class WireGuardTunnelController(
  private val repository: BrowserRepository,
  private val speedEngine: VoltSpeedEngine,
  private val relayManager: PublicRelayManager,
  private val wireGuardManager: WireGuardManager,
  private val scope: CoroutineScope,
  private val settingsFlow: StateFlow<BrowserSettings>,
  private val stateFlow: MutableStateFlow<VpnTunnelState>,
  private val onStopDnsVpn: (silent: Boolean) -> Unit,
  private val onRefreshExitIp: () -> Unit,
  private val onStopAllWebViewLoads: () -> Unit,
  private val onKillSwitchBlockingChanged: (Boolean) -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  private var wireGuardStatsJob: Job? = null
  @Volatile private var expectedWireGuardDisconnect = false

  fun toggleAutoWireGuardOnLaunch(enabled: Boolean) {
    scope.launch { repository.preferences.setAutoWireGuardOnLaunch(enabled) }
  }

  fun toggleWireGuardKillSwitch(enabled: Boolean) {
    scope.launch { repository.preferences.setWireGuardKillSwitch(enabled) }
    if (!enabled && stateFlow.value.isKillSwitchTripped) {
      resetKillSwitch()
    }
  }

  fun resetKillSwitch() {
    onKillSwitchBlockingChanged(false)
    speedEngine.setActiveProxy(null)
    if (stateFlow.value.activeRelay == null) {
      relayManager.clearWebViewProxy {}
    }
    stateFlow.update {
      it.copy(
        isKillSwitchTripped = false,
        statusMessage = "VPN Kill Switch cleared — direct browsing restored.",
      )
    }
    onShowMessage("Kill Switch cleared")
  }

  fun connectCloudflareWarp(silentStartup: Boolean = false) {
    if (stateFlow.value.isWireGuardConnecting) return
    scope.launch {
      if (VoltVpnService.runtimeStats.value.isRunning) {
        onStopDnsVpn(true)
      }
      if (stateFlow.value.activeRelay != null) {
        relayManager.clearWebViewProxy {}
        speedEngine.setActiveProxy(null)
      }
      stateFlow.update {
        it.copy(
          isWireGuardConnecting = true,
          activeRelay = null,
          statusMessage = "Connecting Cloudflare WARP (WireGuard)...",
        )
      }
      val existingConf = settingsFlow.value.savedWarpConf
      var warpSavedOnDisk = existingConf.isNotBlank()
      var cipherErrorMessage: String? = null
      val confResult =
        if (existingConf.isNotBlank()) {
          Result.success(existingConf)
        } else {
          wireGuardManager.registerCloudflareWarpConfig().also { result ->
            result.getOrNull()?.let { freshConf ->
              runCatching { repository.preferences.saveWarpConfig(freshConf) }
                .onSuccess { warpSavedOnDisk = true }
                .onFailure { err ->
                  warpSavedOnDisk = false
                  cipherErrorMessage =
                    "Android Keystore unavailable: WARP config could not be saved securely (${err.message ?: "cipher error"})"
                }
            }
          }
        }

      val confText = confResult.getOrElse { err ->
        stateFlow.update {
          it.copy(
            isWireGuardConnecting = false,
            statusMessage = "WARP setup error: ${err.message ?: "Network unreachable"}",
          )
        }
        if (!silentStartup) onShowMessage("Could not register Cloudflare WARP right now")
        return@launch
      }

      if (existingConf.isNotBlank()) {
        repository.preferences.setPreferredWireGuardMode(WireGuardMode.WARP_FREE)
      }

      var connectResult = wireGuardManager.connect(confText, "Cloudflare WARP")
      if (connectResult.isFailure && existingConf.isNotBlank()) {
        val fresh = wireGuardManager.registerCloudflareWarpConfig().getOrNull()
        if (fresh != null) {
          runCatching { repository.preferences.saveWarpConfig(fresh) }
            .onSuccess { warpSavedOnDisk = true }
            .onFailure { err ->
              warpSavedOnDisk = false
              cipherErrorMessage =
                "Android Keystore unavailable: WARP config could not be saved securely (${err.message ?: "cipher error"})"
            }
          connectResult = wireGuardManager.connect(fresh, "Cloudflare WARP")
        }
      }

      connectResult.fold(
        onSuccess = { info ->
          expectedWireGuardDisconnect = false
          if (stateFlow.value.isKillSwitchTripped) {
            onKillSwitchBlockingChanged(false)
            relayManager.clearWebViewProxy {}
            speedEngine.setActiveProxy(null)
          }
          stateFlow.update {
            it.copy(
              isWireGuardActive = true,
              isWireGuardConnecting = false,
              isKillSwitchTripped = false,
              wireGuardMode = WireGuardMode.WARP_FREE,
              wireGuardProfileName = info.profileName,
              wireGuardEndpoint = info.endpoint,
              hasSavedWarpConfig = warpSavedOnDisk,
              warpConfigDecryptFailed = false,
              statusMessage =
                cipherErrorMessage ?: "Cloudflare WARP WireGuard active (${info.endpoint})",
            )
          }
          startWireGuardStatsPolling()
          delay(350L)
          onRefreshExitIp()
          if (cipherErrorMessage != null) {
            onShowMessage(cipherErrorMessage!!)
          } else if (!silentStartup) {
            onShowMessage("Cloudflare WARP WireGuard connected")
          }
        },
        onFailure = { err ->
          stateFlow.update {
            it.copy(
              isWireGuardActive = false,
              isWireGuardConnecting = false,
              statusMessage =
                cipherErrorMessage ?: "WireGuard failed: ${err.message ?: "VPN permission needed"}",
            )
          }
          if (cipherErrorMessage != null) {
            onShowMessage(cipherErrorMessage!!)
          } else if (!silentStartup) {
            onShowMessage("Failed to start WireGuard tunnel")
          }
        },
      )
    }
  }

  fun connectSavedCustomWireGuard() {
    val saved = settingsFlow.value.savedCustomWgConf
    if (saved.isBlank()) {
      onShowMessage("Import or paste a WireGuard .conf first")
      return
    }
    val name = settingsFlow.value.savedCustomWgName.ifBlank { "Custom WireGuard" }
    connectCustomWireGuardConf(saved, name, persistConfig = false)
  }

  fun connectCustomWireGuardConf(
    rawConf: String,
    profileName: String = "Custom WireGuard",
    persistConfig: Boolean = true,
  ) {
    if (stateFlow.value.isWireGuardConnecting) return
    val validation = wireGuardManager.parseConfig(rawConf)
    if (validation.isFailure) {
      val msg = validation.exceptionOrNull()?.message ?: "Invalid WireGuard .conf format"
      stateFlow.update { it.copy(statusMessage = msg) }
      onShowMessage(msg)
      return
    }

    scope.launch {
      if (VoltVpnService.runtimeStats.value.isRunning) {
        onStopDnsVpn(true)
      }
      if (stateFlow.value.activeRelay != null) {
        relayManager.clearWebViewProxy {}
        speedEngine.setActiveProxy(null)
      }
      stateFlow.update {
        it.copy(
          isWireGuardConnecting = true,
          activeRelay = null,
          statusMessage = "Starting $profileName...",
        )
      }
      var customSavedOnDisk = settingsFlow.value.savedCustomWgConf.isNotBlank()
      var cipherErrorMessage: String? = null
      if (persistConfig) {
        runCatching {
          repository.preferences.saveCustomWireGuardConfig(rawConf.trim(), profileName.trim())
        }.onSuccess {
          customSavedOnDisk = true
        }.onFailure { err ->
          customSavedOnDisk = settingsFlow.value.savedCustomWgConf.isNotBlank()
          cipherErrorMessage =
            "Android Keystore unavailable: config could not be saved securely (${err.message ?: "cipher error"})"
        }
      } else {
        repository.preferences.setPreferredWireGuardMode(WireGuardMode.CUSTOM_CONF)
      }

      wireGuardManager.connect(rawConf, profileName).fold(
        onSuccess = { info ->
          expectedWireGuardDisconnect = false
          if (stateFlow.value.isKillSwitchTripped) {
            onKillSwitchBlockingChanged(false)
            relayManager.clearWebViewProxy {}
            speedEngine.setActiveProxy(null)
          }
          stateFlow.update {
            it.copy(
              isWireGuardActive = true,
              isWireGuardConnecting = false,
              isKillSwitchTripped = false,
              wireGuardMode = WireGuardMode.CUSTOM_CONF,
              wireGuardProfileName = info.profileName,
              wireGuardEndpoint = info.endpoint,
              hasSavedCustomWgConf = customSavedOnDisk,
              customWgConfigDecryptFailed = false,
              statusMessage = cipherErrorMessage ?: "$profileName active (${info.endpoint})",
            )
          }
          startWireGuardStatsPolling()
          delay(350L)
          onRefreshExitIp()
          onShowMessage(cipherErrorMessage ?: "$profileName connected")
        },
        onFailure = { err ->
          stateFlow.update {
            it.copy(
              isWireGuardActive = false,
              isWireGuardConnecting = false,
              statusMessage =
                cipherErrorMessage ?: "WireGuard error: ${err.message ?: "Unable to connect"}",
            )
          }
          onShowMessage(cipherErrorMessage ?: "WireGuard error: ${err.message ?: "Unable to connect"}")
        },
      )
    }
  }

  fun disconnectWireGuard(silent: Boolean = false) {
    expectedWireGuardDisconnect = true
    stopStatsPolling()
    scope.launch {
      wireGuardManager.disconnect()
      if (stateFlow.value.isKillSwitchTripped) {
        onKillSwitchBlockingChanged(false)
        relayManager.clearWebViewProxy {}
        speedEngine.setActiveProxy(null)
      }
      stateFlow.update {
        it.copy(
          isWireGuardActive = false,
          isWireGuardConnecting = false,
          isKillSwitchTripped = false,
          wireGuardMode = WireGuardMode.NONE,
          wireGuardProfileName = "",
          wireGuardEndpoint = "",
          wireGuardRxBytes = 0L,
          wireGuardTxBytes = 0L,
          statusMessage = if (silent) it.statusMessage else "WireGuard VPN disconnected.",
        )
      }
      if (!silent) {
        onRefreshExitIp()
        onShowMessage("WireGuard VPN disconnected")
      }
    }
  }

  suspend fun disconnectBeforeStartingDnsVpn() {
    if (stateFlow.value.isWireGuardActive) {
      expectedWireGuardDisconnect = true
      stopStatsPolling()
      wireGuardManager.disconnect()
      stateFlow.update {
        it.copy(
          isWireGuardActive = false,
          wireGuardMode = WireGuardMode.NONE,
          wireGuardProfileName = "",
          wireGuardEndpoint = "",
          wireGuardRxBytes = 0L,
          wireGuardTxBytes = 0L,
        )
      }
    }
  }

  fun markExpectedDisconnect() {
    expectedWireGuardDisconnect = true
  }

  fun stopStatsPolling() {
    wireGuardStatsJob?.cancel()
    wireGuardStatsJob = null
  }

  private fun tripWireGuardKillSwitch() {
    onKillSwitchBlockingChanged(true)
    onStopAllWebViewLoads()
    relayManager.applyKillSwitchDeadProxy {}
    speedEngine.setActiveProxy(
      Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9))
    )
    stateFlow.update {
      it.copy(
        isWireGuardActive = false,
        isKillSwitchTripped = true,
        wireGuardMode = WireGuardMode.NONE,
        statusMessage = "VPN tunnel dropped — Kill Switch blocking all browser traffic.",
      )
    }
    onShowMessage("VPN dropped! Kill Switch blocking traffic")
  }

  private fun startWireGuardStatsPolling() {
    wireGuardStatsJob?.cancel()
    wireGuardStatsJob =
      scope.launch {
        while (true) {
          val up = wireGuardManager.isTunnelActiveNow()
          if (!up) {
            val unexpectedDrop = !expectedWireGuardDisconnect && stateFlow.value.isWireGuardActive
            if (unexpectedDrop && settingsFlow.value.wireGuardKillSwitchEnabled) {
              tripWireGuardKillSwitch()
            } else {
              stateFlow.update {
                if (it.isWireGuardActive) {
                  it.copy(
                    isWireGuardActive = false,
                    wireGuardMode = WireGuardMode.NONE,
                    statusMessage = "WireGuard VPN disconnected.",
                  )
                } else {
                  it
                }
              }
            }
            break
          }
          val (rx, tx) = wireGuardManager.readStatistics()
          stateFlow.update {
            it.copy(wireGuardRxBytes = rx, wireGuardTxBytes = tx)
          }
          delay(1500L)
        }
      }
  }
}
