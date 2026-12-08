package com.example.ui.screens.vpn

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalVoltColors
import com.example.vpn.DohProvider
import com.example.vpn.ProxyProtocolFilter
import com.example.vpn.PublicRelayNode
import com.example.vpn.VpnTunnelState
import java.nio.charset.StandardCharsets

/**
 * Network & Tunnel modal sheet coordinating WireGuard VPN, DE/IN-prioritized HTTP/SOCKS5 web
 * proxies, and Encrypted DNS (DoH) local VpnService protection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreePublicVpnSheet(
  state: VpnTunnelState,
  settings: BrowserSettings,
  onConnectWarp: () -> Unit,
  onConnectSavedCustomWg: () -> Unit,
  onConnectCustomWgConf: (confText: String, profileName: String) -> Unit,
  onDisconnectWireGuard: () -> Unit,
  onToggleAutoWireGuardOnLaunch: (Boolean) -> Unit,
  onToggleWireGuardKillSwitch: (Boolean) -> Unit,
  onResetKillSwitch: () -> Unit,
  onRefreshRelays: () -> Unit,
  onAutoConnectFastestRelay: () -> Unit,
  onRotateProxy: () -> Unit,
  onConnectRelay: (PublicRelayNode) -> Unit,
  onDisconnectRelay: () -> Unit,
  onToggleAutoProxyFailover: (Boolean) -> Unit,
  onToggleAutoProxyOnLaunch: (Boolean) -> Unit,
  onToggleAutoDnsVpnOnLaunch: (Boolean) -> Unit,
  onConfirmPublicProxyWarning: () -> Unit,
  onSelectProtocolFilter: (ProxyProtocolFilter) -> Unit,
  onSelectCountryFilter: (String) -> Unit,
  onConnectCustomProxy: (String, String) -> Unit,
  onToggleDnsVpn: (Boolean) -> Unit,
  onSelectDohProvider: (DohProvider) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val voltColors = LocalVoltColors.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var showWireGuardDetails by remember {
    mutableStateOf(
      state.isWireGuardActive ||
        state.isWireGuardConnecting ||
        state.isKillSwitchTripped ||
        state.warpConfigDecryptFailed ||
        state.customWgConfigDecryptFailed
    )
  }
  var showCustomWgEditor by remember { mutableStateOf(false) }
  var customWgConfText by remember { mutableStateOf(settings.savedCustomWgConf) }
  var customWgName by remember {
    mutableStateOf(settings.savedCustomWgName.ifBlank { "Custom WireGuard" })
  }

  var showProxyDetails by remember { mutableStateOf(state.isAutoProxyActive) }
  var showCustomProxyInput by remember { mutableStateOf(false) }
  var customProxyText by remember { mutableStateOf("") }
  var customProxyProtocol by remember { mutableStateOf("HTTP") }
  var pendingPublicProxyAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val runWithPublicProxyWarning: (() -> Unit) -> Unit = { action ->
    if (settings.hasSeenPublicProxyWarning) {
      action()
    } else {
      pendingPublicProxyAction = action
    }
  }

  var showDnsDetails by remember { mutableStateOf(state.isDnsVpnActive) }

  val confFilePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri == null) return@rememberLauncherForActivityResult
      val content =
        runCatching {
          context.contentResolver.openInputStream(uri)?.use { stream ->
            val bytes = stream.readBytes()
            if (bytes.size <= 65_536) String(bytes, StandardCharsets.UTF_8) else ""
          }.orEmpty()
        }.getOrDefault("")
      if (content.isNotBlank()) {
        val fileName =
          runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
              ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
              }
          }.getOrNull()?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imported WireGuard"
        customWgConfText = content
        customWgName = fileName
        showWireGuardDetails = true
        showCustomWgEditor = true
      }
    }

  val reachableRelays = state.availableRelays.filter { it.isReachable == true }
  val availableCountries =
    remember(reachableRelays) {
      val preferred = listOf("DE", "IN")
      reachableRelays
        .map { it.countryCode }
        .filter { it.isNotBlank() && it != "AUTO" && it != "CUSTOM" }
        .distinct()
        .sortedWith(
          compareBy<String> { code ->
            val idx = preferred.indexOf(code.uppercase())
            if (idx >= 0) idx else Int.MAX_VALUE
          }.thenBy { it }
        )
    }
  val filteredRelays =
    remember(state.availableRelays, state.selectedProtocolFilter, state.selectedCountryFilter) {
      val base = if (reachableRelays.isNotEmpty()) reachableRelays else state.availableRelays.take(12)
      base.filter { relay ->
        val protoMatch =
          when (state.selectedProtocolFilter) {
            ProxyProtocolFilter.ALL -> true
            ProxyProtocolFilter.HTTP -> relay.protocol.equals("HTTP", ignoreCase = true)
            ProxyProtocolFilter.SOCKS5 -> relay.protocol.equals("SOCKS5", ignoreCase = true)
          }
        val countryMatch =
          state.selectedCountryFilter == "ALL" ||
            relay.countryCode.equals(state.selectedCountryFilter, ignoreCase = true)
        protoMatch && countryMatch
      }
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    LazyColumn(
      modifier = Modifier.fillMaxWidth().heightIn(max = 710.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        VpnStatusBanner(state = state)
      }

      item {
        VpnWireGuardSectionCard(
          state = state,
          settings = settings,
          showDetails = showWireGuardDetails,
          showCustomEditor = showCustomWgEditor,
          customConfText = customWgConfText,
          customName = customWgName,
          onToggleDetails = { showWireGuardDetails = !showWireGuardDetails },
          onToggleCustomEditor = { showCustomWgEditor = !showCustomWgEditor },
          onCustomConfChange = { customWgConfText = it },
          onCustomNameChange = { customWgName = it },
          onPickConfFile = { confFilePickerLauncher.launch(arrayOf("*/*")) },
          onConnectWarp = onConnectWarp,
          onConnectSavedCustomWg = onConnectSavedCustomWg,
          onConnectCustomWgConf = { conf, name ->
            onConnectCustomWgConf(conf, name)
            showCustomWgEditor = false
          },
          onDisconnectWireGuard = onDisconnectWireGuard,
          onToggleAutoWireGuardOnLaunch = onToggleAutoWireGuardOnLaunch,
          onToggleWireGuardKillSwitch = onToggleWireGuardKillSwitch,
          onResetKillSwitch = onResetKillSwitch,
        )
      }

      item {
        VpnProxySectionCard(
          state = state,
          settings = settings,
          showDetails = showProxyDetails,
          showCustomInput = showCustomProxyInput,
          customProxyText = customProxyText,
          customProxyProtocol = customProxyProtocol,
          availableCountries = availableCountries,
          onToggleDetails = { showProxyDetails = !showProxyDetails },
          onToggleCustomInput = { showCustomProxyInput = !showCustomProxyInput },
          onCustomProxyTextChange = { customProxyText = it },
          onCustomProxyProtocolChange = { customProxyProtocol = it },
          onConnectCustomProxy = { addr, proto ->
            onConnectCustomProxy(addr, proto)
            showCustomProxyInput = false
          },
          onRefreshRelays = onRefreshRelays,
          onAutoConnectFastestRelay = onAutoConnectFastestRelay,
          onRotateProxy = onRotateProxy,
          onDisconnectRelay = onDisconnectRelay,
          onToggleAutoProxyFailover = onToggleAutoProxyFailover,
          onToggleAutoProxyOnLaunch = onToggleAutoProxyOnLaunch,
          onSelectProtocolFilter = onSelectProtocolFilter,
          onSelectCountryFilter = onSelectCountryFilter,
          runWithPublicProxyWarning = runWithPublicProxyWarning,
        )
      }

      if (showProxyDetails && filteredRelays.isNotEmpty()) {
        proxyRelayItems(
          relays = filteredRelays,
          state = state,
          onConnectRelay = onConnectRelay,
          onDisconnectRelay = onDisconnectRelay,
          runWithPublicProxyWarning = runWithPublicProxyWarning,
        )
      }

      item {
        EncryptedDnsSectionCard(
          state = state,
          settings = settings,
          showDetails = showDnsDetails,
          onToggleDetails = { showDnsDetails = !showDnsDetails },
          onToggleDnsVpn = { enabled ->
            if (enabled) showDnsDetails = true
            onToggleDnsVpn(enabled)
          },
          onToggleAutoDnsVpnOnLaunch = onToggleAutoDnsVpnOnLaunch,
          onSelectDohProvider = onSelectDohProvider,
        )
      }

      item { Spacer(modifier = Modifier.height(16.dp)) }
    }
  }

  pendingPublicProxyAction?.let { actionToRun ->
    AlertDialog(
      onDismissRequest = { pendingPublicProxyAction = null },
      icon = {
        Icon(
          imageVector = Icons.Default.Warning,
          contentDescription = null,
          tint = voltColors.amberAccent,
        )
      },
      title = { Text("Public Proxy Security Notice") },
      text = {
        Text(
          text =
            "Free public proxies (ProxyScrape, GeoNode, and public lists) are run by unknown third parties. Plain HTTP traffic can be read or altered by the proxy operator.\n\nUse HTTPS websites or WireGuard VPN for sensitive browsing. NetCruiser will also warn before opening plain HTTP pages over a public relay.",
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onConfirmPublicProxyWarning()
            val pending = actionToRun
            pendingPublicProxyAction = null
            pending()
          },
          modifier = Modifier.testTag("confirm_public_proxy_warning_button"),
        ) {
          Text("Understand & Connect")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { pendingPublicProxyAction = null },
          modifier = Modifier.testTag("cancel_public_proxy_warning_button"),
        ) {
          Text("Cancel")
        }
      },
    )
  }
}
