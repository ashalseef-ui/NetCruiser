package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.browser.ublock.AdBlockLevel
import com.example.vpn.WireGuardMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.netCruiserDataStore by preferencesDataStore(name = "netcruiser_browser_prefs")

class NetCruiserPreferences(
  private val context: Context,
  private val publicProxiesBuildEnabled: Boolean = BuildConfig.ENABLE_PUBLIC_PROXIES,
) {

  private object Keys {
    val ADBLOCK_LEVEL = stringPreferencesKey("adblock_protection_level_v1")
    val UBLOCK_ENABLED = booleanPreferencesKey("ublock_enabled")
    val UBLOCK_SOLUTION_ENABLED = booleanPreferencesKey("adblock_ublock_origin_enabled")
    val GHOSTERY_SOLUTION_ENABLED = booleanPreferencesKey("adblock_ghostery_enabled")
    val ADBLOCK_SOLUTION_ENABLED = booleanPreferencesKey("adblock_easylist_enabled")
    val UBLOCK_CUSTOM_FILTERS = stringPreferencesKey("ublock_custom_filters")
    val UBLOCK_STARTUP_MIGRATED = booleanPreferencesKey("ublock_startup_default_v1")
    val LEGACY_TURBO_SHIELD = booleanPreferencesKey("turbo_shield_enabled")
    val LEGACY_AD_BLOCKER_TYPE = stringPreferencesKey("ad_blocker_type")
    val LITE_MODE = booleanPreferencesKey("lite_mode_enabled")
    val HTTPS_ONLY = booleanPreferencesKey("https_only_enabled")
    val DARK_WEB = booleanPreferencesKey("dark_web_enabled")
    val DESKTOP_MODE = booleanPreferencesKey("desktop_mode_enabled")
    val AUTO_WIREGUARD_ON_LAUNCH = booleanPreferencesKey("auto_wireguard_on_launch")
    val PREFERRED_WG_MODE = stringPreferencesKey("preferred_wg_mode")
    val SAVED_WARP_CONF = stringPreferencesKey("saved_warp_conf")
    val SAVED_CUSTOM_WG_CONF = stringPreferencesKey("saved_custom_wg_conf")
    val SAVED_CUSTOM_WG_NAME = stringPreferencesKey("saved_custom_wg_name")
    val WG_KILL_SWITCH = booleanPreferencesKey("wireguard_kill_switch_enabled")
    val PUBLIC_PROXIES_OPT_IN = booleanPreferencesKey("public_proxies_opt_in_v1")
    val PUBLIC_PROXY_WARNED = booleanPreferencesKey("public_proxy_warned")
    val AUTO_PROXY_ON_LAUNCH = booleanPreferencesKey("auto_proxy_on_launch")
    val AUTO_PROXY_FAILOVER = booleanPreferencesKey("auto_proxy_failover")
    val SEARCH_ENGINE = stringPreferencesKey("search_engine")
    val THEME_MODE = stringPreferencesKey("theme_style_mode")
    val TRACKERS_BLOCKED = longPreferencesKey("cumulative_trackers_blocked")
    val BYTES_SAVED = longPreferencesKey("cumulative_bytes_saved")
    val AVG_LOAD_MS = longPreferencesKey("avg_load_time_ms")
    val MEASURED_PAGES = intPreferencesKey("measured_page_count")
    val STARTUP_ALL_OFF_MIGRATED = booleanPreferencesKey("startup_all_vpn_off_v1")
    val PLAYER_GESTURE_HINT_SEEN = booleanPreferencesKey("player_gesture_hint_seen_v1")
    val FILTER_MANIFEST_URL = stringPreferencesKey("filter_list_manifest_url_v1")
    val FILTER_LIST_VERSION = stringPreferencesKey("filter_list_version_v1")
    val FILTER_LIST_UPDATED_MS = longPreferencesKey("filter_list_updated_ms_v1")
  }

  val settings: Flow<BrowserSettings> =
    context.netCruiserDataStore.data.map { prefs ->
      val engineName = prefs[Keys.SEARCH_ENGINE] ?: SearchEngine.DUCKDUCKGO.name
      val engine =
        SearchEngine.entries.firstOrNull { it.name == engineName } ?: SearchEngine.DUCKDUCKGO
      val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.CYBER_OBSIDIAN.name
      val theme =
        AppThemeMode.entries.firstOrNull { it.name == themeName } ?: AppThemeMode.CYBER_OBSIDIAN
      val wgModeName = prefs[Keys.PREFERRED_WG_MODE] ?: WireGuardMode.WARP_FREE.name
      val wgMode =
        WireGuardMode.entries.firstOrNull { it.name == wgModeName } ?: WireGuardMode.WARP_FREE
      val rawWarp = prefs[Keys.SAVED_WARP_CONF].orEmpty()
      val decryptedWarp = if (rawWarp.isBlank()) "" else SecureConfigCipher.decrypt(rawWarp)
      val rawCustomWg = prefs[Keys.SAVED_CUSTOM_WG_CONF].orEmpty()
      val decryptedCustomWg =
        if (rawCustomWg.isBlank()) "" else SecureConfigCipher.decrypt(rawCustomWg)

      val savedLevelName = prefs[Keys.ADBLOCK_LEVEL]
      val adBlockLevel =
        if (savedLevelName != null) {
          AdBlockLevel.entries.firstOrNull { it.name == savedLevelName } ?: AdBlockLevel.STRICT
        } else {
          migrateLegacyAdBlockLevel(
            ublockEnabled = prefs[Keys.UBLOCK_ENABLED] ?: true,
            uboEnabled = prefs[Keys.UBLOCK_SOLUTION_ENABLED] ?: true,
            ghosteryEnabled = prefs[Keys.GHOSTERY_SOLUTION_ENABLED] ?: true,
            adblockEnabled = prefs[Keys.ADBLOCK_SOLUTION_ENABLED] ?: true,
          )
        }

      BrowserSettings(
        adBlockLevel = adBlockLevel,
        ublockCustomFilters = prefs[Keys.UBLOCK_CUSTOM_FILTERS].orEmpty(),
        liteModeEnabled = prefs[Keys.LITE_MODE] ?: false,
        httpsOnlyEnabled = prefs[Keys.HTTPS_ONLY] ?: true,
        darkWebEnabled = prefs[Keys.DARK_WEB] ?: true,
        desktopModeEnabled = prefs[Keys.DESKTOP_MODE] ?: false,
        autoWireGuardOnLaunchEnabled = prefs[Keys.AUTO_WIREGUARD_ON_LAUNCH] ?: false,
        preferredWireGuardMode = wgMode,
        savedWarpConf = decryptedWarp.orEmpty(),
        savedCustomWgConf = decryptedCustomWg.orEmpty(),
        savedCustomWgName = prefs[Keys.SAVED_CUSTOM_WG_NAME].orEmpty(),
        warpConfigDecryptFailed = rawWarp.isNotBlank() && decryptedWarp == null,
        customWgConfigDecryptFailed = rawCustomWg.isNotBlank() && decryptedCustomWg == null,
        wireGuardKillSwitchEnabled = prefs[Keys.WG_KILL_SWITCH] ?: false,
        publicScrapedProxiesEnabled =
          publicProxiesBuildEnabled && (prefs[Keys.PUBLIC_PROXIES_OPT_IN] ?: false),
        hasSeenPublicProxyWarning = prefs[Keys.PUBLIC_PROXY_WARNED] ?: false,
        autoProxyOnLaunchEnabled =
          publicProxiesBuildEnabled &&
            (prefs[Keys.PUBLIC_PROXIES_OPT_IN] ?: false) &&
            (prefs[Keys.AUTO_PROXY_ON_LAUNCH] ?: false),
        autoProxyFailoverEnabled = prefs[Keys.AUTO_PROXY_FAILOVER] ?: true,
        searchEngine = engine,
        themeMode = theme,
        cumulativeTrackersBlocked = prefs[Keys.TRACKERS_BLOCKED] ?: 0L,
        cumulativeBytesSaved = prefs[Keys.BYTES_SAVED] ?: 0L,
        avgLoadTimeMs = prefs[Keys.AVG_LOAD_MS] ?: 0L,
        measuredPageCount = prefs[Keys.MEASURED_PAGES] ?: 0,
        hasSeenPlayerGestureHint = prefs[Keys.PLAYER_GESTURE_HINT_SEEN] ?: false,
        filterListManifestUrl =
          prefs[Keys.FILTER_MANIFEST_URL]
            ?: com.example.browser.ublock.FilterListUpdater.DEFAULT_MANIFEST_URL,
        filterListVersion = prefs[Keys.FILTER_LIST_VERSION] ?: "Bundled",
        filterListLastUpdatedMs = prefs[Keys.FILTER_LIST_UPDATED_MS] ?: 0L,
      )
    }

  suspend fun setAdBlockLevel(level: AdBlockLevel) {
    context.netCruiserDataStore.edit {
      it[Keys.ADBLOCK_LEVEL] = level.name
      it[Keys.UBLOCK_ENABLED] = level != AdBlockLevel.OFF
    }
  }

  suspend fun setUBlockCustomFilters(rulesText: String) {
    context.netCruiserDataStore.edit {
      it[Keys.UBLOCK_CUSTOM_FILTERS] = rulesText
    }
  }

  suspend fun setLiteMode(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.LITE_MODE] = enabled }
  }

  suspend fun setHttpsOnly(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.HTTPS_ONLY] = enabled }
  }

  suspend fun setWireGuardKillSwitch(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.WG_KILL_SWITCH] = enabled }
  }

  suspend fun setPublicProxiesOptIn(enabled: Boolean) {
    val effective = publicProxiesBuildEnabled && enabled
    context.netCruiserDataStore.edit {
      it[Keys.PUBLIC_PROXIES_OPT_IN] = effective
      if (effective) {
        it[Keys.PUBLIC_PROXY_WARNED] = true
      } else {
        it[Keys.AUTO_PROXY_ON_LAUNCH] = false
      }
    }
  }

  suspend fun setPublicProxyWarned(warned: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.PUBLIC_PROXY_WARNED] = warned }
  }

  suspend fun setPlayerGestureHintSeen(seen: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.PLAYER_GESTURE_HINT_SEEN] = seen }
  }

  suspend fun recordFilterListUpdate(manifestUrl: String, version: String, updatedAtMs: Long) {
    context.netCruiserDataStore.edit {
      it[Keys.FILTER_MANIFEST_URL] = manifestUrl.trim()
      it[Keys.FILTER_LIST_VERSION] = version
      it[Keys.FILTER_LIST_UPDATED_MS] = updatedAtMs
    }
  }

  suspend fun setDarkWeb(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.DARK_WEB] = enabled }
  }

  suspend fun setDesktopMode(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.DESKTOP_MODE] = enabled }
  }

  suspend fun setAutoWireGuardOnLaunch(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.AUTO_WIREGUARD_ON_LAUNCH] = enabled }
  }

  suspend fun setPreferredWireGuardMode(mode: WireGuardMode) {
    context.netCruiserDataStore.edit { it[Keys.PREFERRED_WG_MODE] = mode.name }
  }

  suspend fun saveWarpConfig(confText: String) {
    val encrypted = SecureConfigCipher.encrypt(confText)
    context.netCruiserDataStore.edit {
      it[Keys.SAVED_WARP_CONF] = encrypted
      it[Keys.PREFERRED_WG_MODE] = WireGuardMode.WARP_FREE.name
    }
  }

  suspend fun saveCustomWireGuardConfig(confText: String, profileName: String) {
    val encrypted = SecureConfigCipher.encrypt(confText)
    context.netCruiserDataStore.edit {
      it[Keys.SAVED_CUSTOM_WG_CONF] = encrypted
      it[Keys.SAVED_CUSTOM_WG_NAME] = profileName
      it[Keys.PREFERRED_WG_MODE] = WireGuardMode.CUSTOM_CONF.name
    }
  }

  suspend fun setAutoProxyOnLaunch(enabled: Boolean) {
    val effective = publicProxiesBuildEnabled && enabled
    context.netCruiserDataStore.edit { it[Keys.AUTO_PROXY_ON_LAUNCH] = effective }
  }

  suspend fun setAutoProxyFailover(enabled: Boolean) {
    context.netCruiserDataStore.edit { it[Keys.AUTO_PROXY_FAILOVER] = enabled }
  }

  suspend fun setSearchEngine(engine: SearchEngine) {
    context.netCruiserDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.name }
  }

  suspend fun setThemeMode(mode: AppThemeMode) {
    context.netCruiserDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun recordTelemetry(trackersBlocked: Int, bytesSaved: Long, loadTimeMs: Long) {
    context.netCruiserDataStore.edit { prefs ->
      if (trackersBlocked > 0) {
        prefs[Keys.TRACKERS_BLOCKED] = (prefs[Keys.TRACKERS_BLOCKED] ?: 0L) + trackersBlocked
      }
      if (bytesSaved > 0L) {
        prefs[Keys.BYTES_SAVED] = (prefs[Keys.BYTES_SAVED] ?: 0L) + bytesSaved
      }
      if (loadTimeMs in 15L..30_000L) {
        val count = prefs[Keys.MEASURED_PAGES] ?: 0
        val currentAvg = prefs[Keys.AVG_LOAD_MS] ?: 0L
        val newCount = count + 1
        val newAvg = ((currentAvg * count) + loadTimeMs) / newCount
        prefs[Keys.MEASURED_PAGES] = newCount
        prefs[Keys.AVG_LOAD_MS] = newAvg
      }
    }
  }

  suspend fun ensureStartupVpnOffDefault() {
    context.netCruiserDataStore.edit { prefs ->
      if (prefs[Keys.STARTUP_ALL_OFF_MIGRATED] != true) {
        prefs[Keys.AUTO_WIREGUARD_ON_LAUNCH] = false
        prefs[Keys.AUTO_PROXY_ON_LAUNCH] = false
        prefs[Keys.PUBLIC_PROXIES_OPT_IN] = false
        prefs[Keys.STARTUP_ALL_OFF_MIGRATED] = true
      } else if (!publicProxiesBuildEnabled) {
        prefs[Keys.AUTO_PROXY_ON_LAUNCH] = false
        prefs[Keys.PUBLIC_PROXIES_OPT_IN] = false
      }
      if (prefs[Keys.UBLOCK_STARTUP_MIGRATED] != true) {
        prefs.remove(Keys.LEGACY_TURBO_SHIELD)
        prefs.remove(Keys.LEGACY_AD_BLOCKER_TYPE)
        prefs[Keys.ADBLOCK_LEVEL] = AdBlockLevel.STRICT.name
        prefs[Keys.UBLOCK_ENABLED] = true
        prefs[Keys.UBLOCK_STARTUP_MIGRATED] = true
      } else if (prefs[Keys.ADBLOCK_LEVEL] == null) {
        val migrated =
          migrateLegacyAdBlockLevel(
            ublockEnabled = prefs[Keys.UBLOCK_ENABLED] ?: true,
            uboEnabled = prefs[Keys.UBLOCK_SOLUTION_ENABLED] ?: true,
            ghosteryEnabled = prefs[Keys.GHOSTERY_SOLUTION_ENABLED] ?: true,
            adblockEnabled = prefs[Keys.ADBLOCK_SOLUTION_ENABLED] ?: true,
          )
        prefs[Keys.ADBLOCK_LEVEL] = migrated.name
        prefs[Keys.UBLOCK_ENABLED] = migrated != AdBlockLevel.OFF
      }
    }
  }

  suspend fun clearAll() {
    context.netCruiserDataStore.edit { it.clear() }
  }

  companion object {
    internal fun migrateLegacyAdBlockLevel(
      ublockEnabled: Boolean,
      uboEnabled: Boolean,
      ghosteryEnabled: Boolean,
      adblockEnabled: Boolean,
    ): AdBlockLevel {
      val anySolutionOn = uboEnabled || ghosteryEnabled || adblockEnabled
      return when {
        !ublockEnabled || !anySolutionOn -> AdBlockLevel.OFF
        uboEnabled && ghosteryEnabled && adblockEnabled -> AdBlockLevel.STRICT
        else -> AdBlockLevel.STANDARD
      }
    }
  }
}
