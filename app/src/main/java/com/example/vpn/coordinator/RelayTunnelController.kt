package com.example.vpn.coordinator

import com.example.BuildConfig
import com.example.browser.NetCruiserSpeedEngine
import com.example.data.BrowserRepository
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.vpn.ProxyProtocolFilter
import com.example.vpn.PublicRelayManager
import com.example.vpn.PublicRelayNode
import com.example.vpn.VpnTunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class RelayTunnelController(
  private val repository: BrowserRepository,
  private val speedEngine: NetCruiserSpeedEngine,
  private val relayManager: PublicRelayManager,
  private val scope: CoroutineScope,
  private val settingsFlow: StateFlow<BrowserSettings>,
  private val stateFlow: MutableStateFlow<VpnTunnelState>,
  private val activeTabProvider: () -> BrowserTabState,
  private val onReloadActiveTab: () -> Unit,
  private val onShowMessage: (String) -> Unit,
  private val publicProxiesBuildEnabled: Boolean = BuildConfig.ENABLE_PUBLIC_PROXIES,
) {
  private val skippedRelayIds = mutableSetOf<String>()
  private var lastFailoverTimestamp = 0L

  fun handleMainFrameNetworkError(tabId: String, isProxyOrNetworkError: Boolean) {
    val relay = stateFlow.value.activeRelay ?: return
    if (!settingsFlow.value.autoProxyFailoverEnabled || !isProxyOrNetworkError) return

    val now = System.currentTimeMillis()
    if (now - lastFailoverTimestamp < 5_000L || stateFlow.value.isConnectingRelay) return
    lastFailoverTimestamp = now
    skippedRelayIds.add(relay.id)
    stateFlow.update { it.copy(autoFailoversCount = it.autoFailoversCount + 1) }
    rotateToNextProxy(reloadActiveTab = tabId == activeTabProvider().id)
  }

  fun toggleAutoProxyOnLaunch(enabled: Boolean) {
    if (!publicProxiesBuildEnabled) {
      scope.launch { repository.preferences.setAutoProxyOnLaunch(false) }
      return
    }
    if (enabled && !settingsFlow.value.publicScrapedProxiesEnabled) {
      onShowMessage("Enable the Public Proxies opt-in first")
      return
    }
    scope.launch { repository.preferences.setAutoProxyOnLaunch(enabled) }
    if (enabled && stateFlow.value.activeRelay == null && !stateFlow.value.isWireGuardActive) {
      autoConnectFastestRelay(fastStartup = true)
    }
  }

  fun connectCustomProxy(rawAddress: String, protocol: String) {
    val parsed = PublicRelayManager.parseSingleProxy(rawAddress, protocol)
    if (parsed == null) {
      onShowMessage("Enter ip:port or user:pass@ip:port (public IPv4)")
      return
    }
    connectRelay(parsed, reloadActiveTab = false)
  }

  fun refreshExitIp() {
    val relay = stateFlow.value.activeRelay
    scope.launch {
      val info = relayManager.fetchCurrentExitIp(relay)
      stateFlow.update {
        it.copy(
          currentExitIp = info?.ip ?: "Unavailable",
          currentExitCountry = info?.country.orEmpty(),
        )
      }
    }
  }

  fun refreshPublicRelays() {
    if (!publicProxiesBuildEnabled) {
      onShowMessage("Public scraped proxies are disabled in this build.")
      return
    }
    if (!settingsFlow.value.publicScrapedProxiesEnabled) {
      onShowMessage("Public scraped proxies are off. Opt in to scan relays.")
      return
    }
    if (stateFlow.value.isFetchingRelays) return
    stateFlow.update {
      it.copy(
        isFetchingRelays = true,
        statusMessage = "Scanning 9 global feeds & benchmarking HTTPS/SOCKS5 proxies...",
      )
    }
    scope.launch {
      val summary = relayManager.fetchAndProbePublicRelays(excludeIds = skippedRelayIds)
      val relays = summary.relays
      val reachableCount = relays.count { it.isReachable == true }
      stateFlow.update {
        it.copy(
          availableRelays = relays,
          totalCandidatesScanned = summary.totalCandidatesScanned,
          isFetchingRelays = false,
          statusMessage =
            when {
              relays.isEmpty() -> "Could not reach public proxy feeds right now."
              reachableCount == 0 ->
                "Scanned ${summary.totalCandidatesScanned} proxies; none responded cleanly. Tap Refresh to try a fresh batch."
              else ->
                "$reachableCount live relays verified from ${summary.totalCandidatesScanned} scanned."
            },
        )
      }
    }
  }

  fun autoConnectFastestRelay(reloadActiveTab: Boolean = false, fastStartup: Boolean = false) {
    if (!publicProxiesBuildEnabled) {
      if (!fastStartup) {
        onShowMessage("Public scraped proxies are disabled in this build.")
      }
      return
    }
    if (!settingsFlow.value.publicScrapedProxiesEnabled) {
      if (!fastStartup) {
        onShowMessage("Public scraped proxies are off. Opt in to connect.")
      }
      return
    }
    if (stateFlow.value.isFetchingRelays || stateFlow.value.isConnectingRelay) return
    scope.launch {
      val stateSnapshot = stateFlow.value
      val existingCandidates =
        filterRelays(
          relays = stateSnapshot.availableRelays,
          protocolFilter = stateSnapshot.selectedProtocolFilter,
          countryFilter = stateSnapshot.selectedCountryFilter,
        ).filter { it.isReachable == true && it.id !in skippedRelayIds }

      val candidates =
        if (existingCandidates.isNotEmpty()) {
          existingCandidates
        } else {
          stateFlow.update {
            it.copy(
              isFetchingRelays = true,
              statusMessage =
                if (fastStartup) "Auto-loading fastest free proxy on startup..."
                else "Scanning global feeds & benchmarking fastest free proxies...",
            )
          }
          val summary =
            if (fastStartup) relayManager.findFastestStartupBatch(excludeIds = skippedRelayIds)
            else relayManager.fetchAndProbePublicRelays(excludeIds = skippedRelayIds)
          stateFlow.update {
            it.copy(
              availableRelays = summary.relays,
              totalCandidatesScanned = summary.totalCandidatesScanned,
              isFetchingRelays = false,
            )
          }
          val filtered =
            filterRelays(
              relays = summary.relays,
              protocolFilter = stateFlow.value.selectedProtocolFilter,
              countryFilter = stateFlow.value.selectedCountryFilter,
            ).filter { it.isReachable == true && it.id !in skippedRelayIds }
          filtered.ifEmpty {
            summary.relays.filter { it.isReachable == true && it.id !in skippedRelayIds }
          }
        }

      val ordered = candidates.sortedWith(PublicRelayManager.relayRankingComparator)
      val selected =
        if (fastStartup) {
          val fastDeOrIn =
            ordered.firstOrNull { it.isPreferredRegion && (it.latencyMs ?: Long.MAX_VALUE) <= 1200L }
          fastDeOrIn ?: ordered.firstOrNull { (it.latencyMs ?: Long.MAX_VALUE) <= 1200L }
        } else {
          ordered.firstOrNull()
        }

      if (selected != null) {
        connectRelay(selected, reloadActiveTab = reloadActiveTab)
      } else {
        skippedRelayIds.clear()
        stateFlow.update {
          it.copy(
            statusMessage =
              if (fastStartup && ordered.isNotEmpty())
                "Public proxies too slow right now (>1.2s) — staying direct for max speed."
              else
                "No responsive free proxies found in this batch. Tap Auto-Connect to retry.",
          )
        }
      }
    }
  }

  private fun filterRelays(
    relays: List<PublicRelayNode>,
    protocolFilter: ProxyProtocolFilter,
    countryFilter: String,
  ): List<PublicRelayNode> =
    relays.filter { relay ->
      val protoOk =
        when (protocolFilter) {
          ProxyProtocolFilter.ALL -> true
          ProxyProtocolFilter.HTTP -> relay.protocol.equals("HTTP", ignoreCase = true)
          ProxyProtocolFilter.SOCKS5 -> relay.protocol.equals("SOCKS5", ignoreCase = true)
        }
      val countryOk =
        countryFilter == "ALL" || relay.countryCode.equals(countryFilter, ignoreCase = true)
      protoOk && countryOk
    }

  fun rotateToNextProxy(reloadActiveTab: Boolean = false) {
    if (!publicProxiesBuildEnabled) return
    stateFlow.value.activeRelay?.let { skippedRelayIds.add(it.id) }
    autoConnectFastestRelay(reloadActiveTab = reloadActiveTab)
  }

  fun connectRelay(relay: PublicRelayNode, reloadActiveTab: Boolean = false) {
    if (relay.isPublicFreeRelay && (!publicProxiesBuildEnabled || !settingsFlow.value.publicScrapedProxiesEnabled)) {
      onShowMessage(
        if (!publicProxiesBuildEnabled) "Public scraped proxies are disabled in this build."
        else "Public scraped proxies are off. Opt in to connect."
      )
      return
    }
    stateFlow.update {
      it.copy(
        isConnectingRelay = true,
        statusMessage = "Connecting auto proxy ${relay.country} (${relay.protocol})...",
      )
    }
    relayManager.applyWebViewProxy(relay) { applied ->
      scope.launch {
        if (!applied) {
          stateFlow.update {
            it.copy(
              isConnectingRelay = false,
              statusMessage = "WebView proxy override not supported on this device.",
            )
          }
          return@launch
        }
        speedEngine.setActiveProxy(
          proxy = PublicRelayManager.toJavaNetProxy(relay),
          username = relay.username,
          password = relay.password,
        )
        val ipInfo =
          if (relay.resolvedExitIp != null) null
          else relayManager.fetchCurrentExitIp(relay)
        val resolvedIp = relay.resolvedExitIp ?: ipInfo?.ip ?: relay.ip
        val resolvedCountry = ipInfo?.country?.ifBlank { relay.country } ?: relay.country
        val updatedRelay = relay.copy(country = resolvedCountry, resolvedExitIp = resolvedIp)
        stateFlow.update {
          it.copy(
            activeRelay = updatedRelay,
            isConnectingRelay = false,
            currentExitIp = resolvedIp,
            currentExitCountry = resolvedCountry,
            statusMessage =
              "Optional Proxy active: $resolvedCountry (${relay.protocol} • ${relay.latencyMs ?: 0}ms)",
          )
        }
        if (reloadActiveTab && !activeTabProvider().isSpeedDial) {
          onReloadActiveTab()
        }
        onShowMessage("Proxy connected ($resolvedCountry)")
      }
    }
  }

  fun disconnectRelay() {
    relayManager.clearWebViewProxy {
      speedEngine.setActiveProxy(null)
      scope.launch {
        stateFlow.update {
          it.copy(
            activeRelay = null,
            isConnectingRelay = false,
            statusMessage = "Optional Proxy disconnected (direct connection).",
          )
        }
        refreshExitIp()
        onShowMessage("Proxy disconnected")
      }
    }
  }

  fun clearSkippedRelays() {
    skippedRelayIds.clear()
  }
}
