package com.example.ui.screens.vpn

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.BrowserSettings
import com.example.ui.theme.LocalNetCruiserColors
import com.example.vpn.ProxyProtocolFilter
import com.example.vpn.PublicRelayNode
import com.example.vpn.VpnTunnelState
import com.example.vpn.WireGuardMode
import java.nio.charset.StandardCharsets

/**
 * Network & Tunnel modal sheet coordinating direct connection telemetry plus an Advanced section
 * for WireGuard VPN (WARP & custom `.conf`) and custom HTTP/SOCKS5 web proxies (with optional
 * public scraped relays gated behind [BuildConfig.ENABLE_PUBLIC_PROXIES]).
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
  onSetPublicProxiesOptIn: (Boolean) -> Unit,
  onSelectProtocolFilter: (ProxyProtocolFilter) -> Unit,
  onSelectCountryFilter: (String) -> Unit,
  onConnectCustomProxy: (String, String) -> Unit,
  onDismiss: () -> Unit,
  enablePublicProxiesFeature: Boolean = BuildConfig.ENABLE_PUBLIC_PROXIES,
) {
  val context = LocalContext.current
  val ncColors = LocalNetCruiserColors.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var showAdvancedSection by remember { mutableStateOf(true) }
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
  var showCustomProxyInput by remember { mutableStateOf(true) }
  var customProxyText by remember { mutableStateOf("") }
  var customProxyProtocol by remember { mutableStateOf("HTTP") }
  var pendingPublicProxyAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val runWithPublicProxyWarning: (() -> Unit) -> Unit = { action ->
    if (enablePublicProxiesFeature) {
      if (settings.publicScrapedProxiesEnabled && settings.hasSeenPublicProxyWarning) {
        action()
      } else {
        pendingPublicProxyAction = action
      }
    }
  }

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
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = ncColors.cardElevatedSurface,
          border = BorderStroke(1.dp, ncColors.cardBorder),
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .clickable { showAdvancedSection = !showAdvancedSection }
              .testTag("vpn_advanced_section_toggle"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Tune,
              contentDescription = null,
              tint = ncColors.brandAccent,
              modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Advanced",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Cloudflare WARP, WireGuard .conf, and Custom Proxy",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Icon(
              imageVector = if (showAdvancedSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
              contentDescription = if (showAdvancedSection) "Collapse Advanced" else "Expand Advanced",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (showAdvancedSection) {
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
            enablePublicProxiesFeature = enablePublicProxiesFeature,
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
            onSetPublicProxiesOptIn = onSetPublicProxiesOptIn,
            onRequestEnablePublicProxies = {
              if (enablePublicProxiesFeature) {
                pendingPublicProxyAction = {}
              }
            },
            onSelectProtocolFilter = onSelectProtocolFilter,
            onSelectCountryFilter = onSelectCountryFilter,
            runWithPublicProxyWarning = runWithPublicProxyWarning,
          )
        }

        if (
          enablePublicProxiesFeature &&
            showProxyDetails &&
            settings.publicScrapedProxiesEnabled &&
            filteredRelays.isNotEmpty()
        ) {
          proxyRelayItems(
            relays = filteredRelays,
            state = state,
            onConnectRelay = onConnectRelay,
            onDisconnectRelay = onDisconnectRelay,
            runWithPublicProxyWarning = runWithPublicProxyWarning,
          )
        }
      }

      item { Spacer(modifier = Modifier.height(16.dp)) }
    }
  }

  if (enablePublicProxiesFeature) {
    pendingPublicProxyAction?.let { actionToRun ->
    AlertDialog(
      onDismissRequest = { pendingPublicProxyAction = null },
      icon = {
        Icon(
          imageVector = Icons.Default.Warning,
          contentDescription = null,
          tint = ncColors.amberAccent,
        )
      },
      title = { Text("Enable Public Proxies?") },
      text = {
        Text(
          text =
            "Public proxies are unencrypted and untrusted. Do not use for logins or payments.\n\nUse WireGuard or your own trusted proxy for sensitive browsing.",
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onSetPublicProxiesOptIn(true)
            val pending = actionToRun
            pendingPublicProxyAction = null
            pending()
          },
          modifier = Modifier.testTag("confirm_public_proxy_warning_button"),
        ) {
          Text("Enable Anyway")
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
}

@Composable
internal fun VpnStatusBanner(state: VpnTunnelState) {
  val ncColors = LocalNetCruiserColors.current
  val bannerTint =
    if (state.isAnyProtectionActive) ncColors.emeraldShield else ncColors.brandAccent
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = bannerTint.copy(alpha = 0.10f),
    border = BorderStroke(1.dp, bannerTint.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(40.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(bannerTint.copy(alpha = 0.18f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (state.isWireGuardActive) Icons.Default.Shield else Icons.Default.Public,
            contentDescription = null,
            tint = bannerTint,
          )
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Network & Tunnel",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (state.currentExitCountry.isNotBlank())
                "Exit: ${state.currentExitIp} (${state.currentExitCountry})"
              else "Exit: ${state.currentExitIp}",
            style = MaterialTheme.typography.bodySmall,
            color =
              if (state.isAnyProtectionActive) ncColors.emeraldShield
              else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Surface(
          shape = RoundedCornerShape(100.dp),
          color =
            if (state.isAnyProtectionActive) ncColors.emeraldShield.copy(alpha = 0.18f)
            else ncColors.cardSurface,
        ) {
          Text(
            text =
              when {
                state.isWireGuardActive && state.wireGuardMode == WireGuardMode.WARP_FREE -> "WARP ON"
                state.isWireGuardActive -> "WG ON"
                state.isAutoProxyActive -> "PROXY ON"
                else -> "DIRECT"
              },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color =
              if (state.isAnyProtectionActive) ncColors.emeraldShield
              else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }
      state.statusMessage?.let { msg ->
        Text(
          text = msg,
          style = MaterialTheme.typography.labelSmall,
          color = ncColors.amberAccent,
        )
      }
    }
  }
}
