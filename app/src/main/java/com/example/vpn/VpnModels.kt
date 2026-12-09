package com.example.vpn

import androidx.compose.runtime.Immutable

enum class ProxyProtocolFilter(val label: String) {
  ALL("All"),
  HTTP("HTTP/S"),
  SOCKS5("SOCKS5"),
}

enum class WireGuardMode {
  NONE,
  WARP_FREE,
  CUSTOM_CONF,
}

@Immutable
data class PublicRelayNode(
  val ip: String,
  val port: Int,
  val country: String,
  val countryCode: String,
  val protocol: String,
  val anonymity: String,
  val source: String = "Public",
  val latencyMs: Long? = null,
  val isReachable: Boolean? = null,
  val resolvedExitIp: String? = null,
  val username: String? = null,
  val password: String? = null,
) {
  val id: String get() = "$ip:$port"

  val hasAuthentication: Boolean
    get() = !username.isNullOrBlank()

  val isPublicFreeRelay: Boolean
    get() = !hasAuthentication && source != "Custom" && source != "Private Auth"

  val isPreferredRegion: Boolean
    get() = countryCode.equals("DE", ignoreCase = true) || countryCode.equals("IN", ignoreCase = true)
}

@Immutable
data class VpnTunnelState(
  val isWireGuardActive: Boolean = false,
  val isWireGuardConnecting: Boolean = false,
  val isKillSwitchTripped: Boolean = false,
  val wireGuardMode: WireGuardMode = WireGuardMode.NONE,
  val wireGuardProfileName: String = "",
  val wireGuardEndpoint: String = "",
  val wireGuardRxBytes: Long = 0L,
  val wireGuardTxBytes: Long = 0L,
  val hasSavedWarpConfig: Boolean = false,
  val hasSavedCustomWgConf: Boolean = false,
  val warpConfigDecryptFailed: Boolean = false,
  val customWgConfigDecryptFailed: Boolean = false,
  val activeRelay: PublicRelayNode? = null,
  val isConnectingRelay: Boolean = false,
  val availableRelays: List<PublicRelayNode> = emptyList(),
  val totalCandidatesScanned: Int = 0,
  val isFetchingRelays: Boolean = false,
  val autoFailoversCount: Int = 0,
  val selectedProtocolFilter: ProxyProtocolFilter = ProxyProtocolFilter.ALL,
  val selectedCountryFilter: String = "ALL",
  val currentExitIp: String = "Checking...",
  val currentExitCountry: String = "",
  val statusMessage: String? = null,
) {
  val isAutoProxyActive: Boolean
    get() = activeRelay != null

  val isAnyProtectionActive: Boolean
    get() = isWireGuardActive || isAutoProxyActive
}
