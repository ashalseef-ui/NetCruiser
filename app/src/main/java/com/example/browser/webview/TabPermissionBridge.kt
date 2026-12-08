package com.example.browser.webview

import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import com.example.browser.TabWebCallbacks
import com.example.browser.WebViewTabPool
import com.example.data.SitePermissionEntity
import com.example.data.SitePermissionType
import java.util.concurrent.ConcurrentHashMap

class TabPermissionBridge internal constructor() {
  private val persistedSitePermissions = ConcurrentHashMap<String, Boolean>()
  private val sessionSitePermissions = ConcurrentHashMap<String, Boolean>()

  fun syncPersistedSitePermissions(entities: List<SitePermissionEntity>) {
    persistedSitePermissions.clear()
    entities.forEach { entity ->
      persistedSitePermissions["${entity.host}|${entity.permissionType}"] = entity.granted
    }
  }

  fun clearSessionPermissionsForTab(tabId: String) {
    sessionSitePermissions.keys.removeAll { it.startsWith("$tabId|") }
  }

  fun clearSessionPermissionsForHost(host: String) {
    val clean = host.trim()
    if (clean.isEmpty()) return
    sessionSitePermissions.keys.removeAll { it.contains("|$clean|") }
  }

  fun clearAllSessionPermissions() {
    sessionSitePermissions.clear()
  }

  fun lookupDecision(
    tabId: String,
    host: String,
    type: SitePermissionType,
    isIncognito: Boolean,
  ): Boolean? {
    if (host.isBlank()) return null
    val sessionKey = "$tabId|$host|${type.name}"
    sessionSitePermissions[sessionKey]?.let { return it }
    if (isIncognito) return null
    return persistedSitePermissions["$host|${type.name}"]
  }

  fun recordDecision(
    tabId: String,
    host: String,
    types: Set<SitePermissionType>,
    granted: Boolean,
    isIncognito: Boolean,
    callbacks: TabWebCallbacks,
  ) {
    types.forEach { type ->
      if (isIncognito) {
        sessionSitePermissions["$tabId|$host|${type.name}"] = granted
      } else {
        persistedSitePermissions["$host|${type.name}"] = granted
        callbacks.onPersistSitePermission(host, type, granted)
      }
    }
  }

  fun handleWebPermissionRequest(
    tabId: String,
    pageUrl: String,
    isIncognito: Boolean,
    request: PermissionRequest,
    callbacks: TabWebCallbacks,
  ) {
    val originUrl = request.origin?.toString().orEmpty().ifBlank { pageUrl }
    val host =
      WebViewTabPool.normalizeHostKey(originUrl)
        .ifBlank { WebViewTabPool.normalizeHostKey(pageUrl) }
    val requestedResources = request.resources.orEmpty()

    val grantableProtected =
      if (WebViewTabPool.isHostMediaCompatBypassed(originUrl) &&
        requestedResources.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
      ) {
        listOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
      } else {
        emptyList()
      }

    val siteTypes = linkedSetOf<SitePermissionType>()
    val mappedResources = mutableListOf<String>()
    if (requestedResources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
      siteTypes.add(SitePermissionType.CAMERA)
      mappedResources.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
    }
    if (requestedResources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
      siteTypes.add(SitePermissionType.MICROPHONE)
      mappedResources.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
    }

    if (siteTypes.isEmpty()) {
      if (grantableProtected.isNotEmpty()) {
        request.grant(grantableProtected.toTypedArray())
      } else {
        request.deny()
      }
      return
    }

    val decisions = siteTypes.map { type -> type to lookupDecision(tabId, host, type, isIncognito) }
    if (decisions.any { it.second == false }) {
      request.deny()
      return
    }
    if (decisions.all { it.second == true }) {
      callbacks.onEnsureRuntimePermissions(siteTypes) { osGranted ->
        if (osGranted) {
          request.grant((mappedResources + grantableProtected).distinct().toTypedArray())
        } else {
          request.deny()
        }
      }
      return
    }

    callbacks.onSitePermissionRequested(
      tabId = tabId,
      origin = originUrl,
      host = host.ifBlank { "this site" },
      isIncognito = isIncognito,
      requestedTypes = siteTypes,
    ) { granted, rememberForSite ->
      if (!granted) {
        if (rememberForSite && host.isNotBlank()) {
          recordDecision(tabId, host, siteTypes, granted = false, isIncognito = isIncognito, callbacks = callbacks)
        }
        request.deny()
      } else {
        callbacks.onEnsureRuntimePermissions(siteTypes) { osGranted ->
          if (osGranted) {
            if (rememberForSite && host.isNotBlank()) {
              recordDecision(tabId, host, siteTypes, granted = true, isIncognito = isIncognito, callbacks = callbacks)
            }
            request.grant((mappedResources + grantableProtected).distinct().toTypedArray())
          } else {
            request.deny()
          }
        }
      }
    }
  }

  fun handleGeolocationRequest(
    tabId: String,
    pageUrl: String,
    isIncognito: Boolean,
    origin: String?,
    callback: GeolocationPermissions.Callback,
    callbacks: TabWebCallbacks,
  ) {
    val rawOrigin = origin.orEmpty().ifBlank { pageUrl }
    val host =
      WebViewTabPool.normalizeHostKey(rawOrigin)
        .ifBlank { WebViewTabPool.normalizeHostKey(pageUrl) }
    if (host.isBlank()) {
      callback.invoke(origin, false, false)
      return
    }
    val existing = lookupDecision(tabId, host, SitePermissionType.LOCATION, isIncognito)
    if (existing == false) {
      callback.invoke(origin, false, false)
      return
    }
    if (existing == true) {
      callbacks.onEnsureRuntimePermissions(setOf(SitePermissionType.LOCATION)) { osGranted ->
        callback.invoke(origin, osGranted, false)
      }
      return
    }
    callbacks.onSitePermissionRequested(
      tabId = tabId,
      origin = rawOrigin,
      host = host,
      isIncognito = isIncognito,
      requestedTypes = setOf(SitePermissionType.LOCATION),
    ) { granted, rememberForSite ->
      if (!granted) {
        if (rememberForSite) {
          recordDecision(
            tabId = tabId,
            host = host,
            types = setOf(SitePermissionType.LOCATION),
            granted = false,
            isIncognito = isIncognito,
            callbacks = callbacks,
          )
        }
        callback.invoke(origin, false, false)
      } else {
        callbacks.onEnsureRuntimePermissions(setOf(SitePermissionType.LOCATION)) { osGranted ->
          if (osGranted && rememberForSite) {
            recordDecision(
              tabId = tabId,
              host = host,
              types = setOf(SitePermissionType.LOCATION),
              granted = true,
              isIncognito = isIncognito,
              callbacks = callbacks,
            )
          }
          callback.invoke(origin, osGranted, false)
        }
      }
    }
  }
}
