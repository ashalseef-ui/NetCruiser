package com.example.browser.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewFeature
import com.example.browser.FaviconCache
import com.example.browser.MediaSniffer
import com.example.browser.NetCruiserDataSaver
import com.example.browser.NetCruiserSpeedEngine
import com.example.browser.TabWebCallbacks
import com.example.browser.WebViewTabPool
import com.example.browser.ublock.UBlockEngine
import com.example.data.BrowserSettings
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import com.example.data.SiteHostOverride
import com.example.data.WebContextMenuTarget
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

internal interface TabPoolRuntimeAccess {
  val appContext: Context
  val mainScope: CoroutineScope
  val speedEngine: NetCruiserSpeedEngine
  val currentSettings: BrowserSettings
  val isKillSwitchBlocking: Boolean
  val incognitoTabIds: Set<String>
  val currentUrls: MutableMap<String, String>
  val currentTitles: MutableMap<String, String>
  val pageStartTimestamps: MutableMap<String, Long>
  val lastDomTouchTargets: ConcurrentHashMap<String, Pair<Long, WebContextMenuTarget>>
  val upgradedFromHttpTabs: ConcurrentHashMap<String, Pair<String, String>>
  val httpsOnlyBypassedHosts: MutableSet<String>
  val publicProxyHttpBypassHosts: MutableSet<String>
  val proxyAuthTargetProvider: (() -> NetCruiserSpeedEngine.ProxyAuthTarget?)?
  val isPublicRelayActiveProvider: (() -> Boolean)?
  val permissionBridge: TabPermissionBridge

  fun adBlockPausedHostsSnapshot(): Set<String>
  fun getSiteOverrideForUrl(urlOrHost: String?): SiteHostOverride?
  fun applySettingsIfChanged(tabId: String, webView: WebView, isIncognito: Boolean, siteOverride: SiteHostOverride?)
  fun installOrUpdateDocumentStartScript(tabId: String, webView: WebView, siteOverride: SiteHostOverride?)
  fun syncWebMessageListenerOrigin(tabId: String, webView: WebView, url: String?)
  fun markUserGesture(tabId: String)
  fun consumeRecentUserGesture(tabId: String, maxAgeMs: Long = WebViewTabPool.MAX_USER_GESTURE_AGE_MS): Boolean
  fun issueBlobDownloadNonce(
    tabId: String,
    hasUserGesture: Boolean,
    suggestedNameHint: String = "",
    mimeTypeHint: String = "",
  ): String?
  fun getOrCreateWebView(tabId: String, isIncognito: Boolean, callbacks: TabWebCallbacks, fallbackUrl: String? = null): WebView
}

internal object TabWebClientFactory {

  fun attachTabClients(
    webView: WebView,
    tabId: String,
    isIncognito: Boolean,
    runtime: TabPoolRuntimeAccess,
    callbacks: TabWebCallbacks,
  ) {
    webView.webViewClient = createWebViewClient(tabId, isIncognito, runtime, callbacks)
    webView.webChromeClient = createWebChromeClient(tabId, isIncognito, runtime, callbacks)
    attachDownloadAndContextListeners(webView, tabId, runtime, callbacks)
  }

  private fun createWebViewClient(
    tabId: String,
    isIncognito: Boolean,
    runtime: TabPoolRuntimeAccess,
    callbacks: TabWebCallbacks,
  ): WebViewClient =
    object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val uri = request?.url ?: return false
        val url = uri.toString()
        if (runtime.isKillSwitchBlocking) return true
        if (!(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("about:"))) {
          return true
        }
        val isMainFrame = request.isForMainFrame
        val pageUrl = runtime.currentUrls[tabId].orEmpty()
        val settings = runtime.currentSettings
        val adBlockActiveForPage =
          settings.ublockEnabled &&
            !WebViewTabPool.isHostAdBlockPaused(pageUrl) &&
            !WebViewTabPool.isHostMediaCompatBypassed(pageUrl)

        if (adBlockActiveForPage &&
          UBlockEngine.isNavigationAdBlocked(
            uri = uri,
            pageUrl = pageUrl,
            isMainFrame = isMainFrame,
            enabled = true,
          )
        ) {
          runtime.mainScope.launch(Dispatchers.Main) {
            callbacks.onTrackerBlocked(tabId, 0L)
          }
          return true
        }

        if (url.startsWith("http://", ignoreCase = true)) {
          val host = WebViewTabPool.normalizeHostKey(url)
          if (settings.httpsOnlyEnabled && host.isNotEmpty() && !runtime.httpsOnlyBypassedHosts.contains(host)) {
            val upgraded = WebViewTabPool.upgradeHttpToHttps(url)
            runtime.upgradedFromHttpTabs[tabId] = url to upgraded
            if (view != null) {
              runtime.syncWebMessageListenerOrigin(tabId, view, upgraded)
            }
            view?.loadUrl(upgraded)
            return true
          }
          if (runtime.isPublicRelayActiveProvider?.invoke() == true &&
            host.isNotEmpty() &&
            !runtime.publicProxyHttpBypassHosts.contains(host)
          ) {
            runtime.mainScope.launch(Dispatchers.Main) {
              callbacks.onPublicProxyHttpWarning(tabId, url)
            }
            return true
          }
        }
        if (isMainFrame && view != null) {
          runtime.syncWebMessageListenerOrigin(tabId, view, url)
        }
        return false
      }

      override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
      ): WebResourceResponse? {
        if (runtime.isKillSwitchBlocking) {
          return WebResourceResponse(
            "text/plain",
            "utf-8",
            503,
            "Blocked by VPN Kill Switch",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0)),
          )
        }
        val uri = request?.url ?: return null
        val isMainFrame = request.isForMainFrame
        if (isMainFrame && view != null) {
          val navUrl = uri.toString()
          runtime.mainScope.launch(Dispatchers.Main) {
            runtime.syncWebMessageListenerOrigin(tabId, view, navUrl)
          }
        }
        val pageUrl = runtime.currentUrls[tabId].orEmpty()
        val isSiteBypassed = WebViewTabPool.isHostMediaCompatBypassed(pageUrl)
        val isAdBlockPaused = WebViewTabPool.isHostAdBlockPaused(pageUrl)
        val headers = request.requestHeaders.orEmpty()
        val settings = runtime.currentSettings

        if (!isMainFrame &&
          !isSiteBypassed &&
          !isAdBlockPaused &&
          settings.ublockEnabled
        ) {
          val decision =
            UBlockEngine.shouldBlockRequest(
              uri = uri,
              pageUrl = pageUrl,
              isMainFrame = false,
              headers = headers,
              enabled = true,
            )
          if (decision.blocked) {
            runtime.mainScope.launch(Dispatchers.Main) {
              callbacks.onTrackerBlocked(tabId, 0L)
            }
            return UBlockEngine.blockedResponseForRequest(uri, headers, decision.redirectHint)
          }
        }

        if (!isMainFrame && !isSiteBypassed && settings.liteModeEnabled) {
          val (shouldBlockData, savedBytes) = NetCruiserDataSaver.shouldBlockForDataSaver(uri, headers)
          if (shouldBlockData) {
            val isImage = NetCruiserDataSaver.isImageRequest(uri, headers)
            runtime.mainScope.launch(Dispatchers.Main) {
              callbacks.onTrackerBlocked(tabId, savedBytes)
            }
            return NetCruiserDataSaver.emptySaverResponse(isImage = isImage)
          }
        }

        val urlString = uri.toString()
        val pageTitle = runtime.currentTitles[tabId].orEmpty()
        val requestReferer =
          headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            ?: pageUrl
        val detected =
          MediaSniffer.classifyUrl(urlString, requestReferer, pageTitle)
            ?: classifyExtensionlessVideoRequest(urlString, headers, requestReferer, pageTitle)
        if (detected != null) {
          runtime.mainScope.launch(Dispatchers.Main) {
            callbacks.onMediaDetected(tabId, listOf(detected))
          }
        }

        return super.shouldInterceptRequest(view, request)
      }

      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        val resolvedUrl = url.orEmpty()
        runtime.currentUrls[tabId] = resolvedUrl
        runtime.pageStartTimestamps[tabId] = System.currentTimeMillis()
        val override = runtime.getSiteOverrideForUrl(resolvedUrl)
        if (view != null) {
          runtime.syncWebMessageListenerOrigin(tabId, view, resolvedUrl)
          runtime.applySettingsIfChanged(
            tabId = tabId,
            webView = view,
            isIncognito = isIncognito || tabId in runtime.incognitoTabIds,
            siteOverride = override,
          )
          runtime.installOrUpdateDocumentStartScript(tabId, view, override)
          if (runtime.isKillSwitchBlocking &&
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
          ) {
            view.evaluateJavascript(UBlockEngine.killSwitchBlockScript(), null)
          }
          if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            override?.jsEnabled != false &&
            !WebViewTabPool.isHostAdBlockPaused(resolvedUrl) &&
            !WebViewTabPool.isHostMediaCompatBypassed(resolvedUrl)
          ) {
            UBlockEngine.documentStartScript(
              enabled = runtime.currentSettings.ublockEnabled,
              pageUrl = resolvedUrl,
              pausedHosts = runtime.adBlockPausedHostsSnapshot(),
            )?.let { view.evaluateJavascript(it, null) }
          }
        }
        if (favicon != null && !isIncognito && tabId !in runtime.incognitoTabIds && resolvedUrl.isNotBlank()) {
          FaviconCache.saveFaviconAsync(runtime.appContext, runtime.mainScope, resolvedUrl, favicon)
        }
        callbacks.onPageStarted(tabId, resolvedUrl)
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        val resolvedUrl = url.orEmpty()
        runtime.currentUrls[tabId] = resolvedUrl
        if (view != null) {
          runtime.syncWebMessageListenerOrigin(tabId, view, resolvedUrl)
        }
        val title = view?.title.orEmpty().ifBlank { resolvedUrl }
        runtime.currentTitles[tabId] = title
        val startedAt = runtime.pageStartTimestamps.remove(tabId) ?: System.currentTimeMillis()
        val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)

        val siteOverride = runtime.getSiteOverrideForUrl(resolvedUrl)
        if (siteOverride?.jsEnabled != false &&
          !WebViewTabPool.isHostAdBlockPaused(resolvedUrl) &&
          !WebViewTabPool.isHostMediaCompatBypassed(resolvedUrl)
        ) {
          UBlockEngine.cosmeticFilterScript(
            enabled = runtime.currentSettings.ublockEnabled,
            pageUrl = resolvedUrl,
            pausedHosts = runtime.adBlockPausedHostsSnapshot(),
          )?.let { script ->
            view?.evaluateJavascript(script, null)
          }
        }

        if (siteOverride?.jsEnabled != false &&
          runtime.currentSettings.liteModeEnabled &&
          !WebViewTabPool.isHostMediaCompatBypassed(resolvedUrl)
        ) {
          view?.evaluateJavascript(NetCruiserDataSaver.liteMediaControlScript, null)
        }

        view?.evaluateJavascript(MediaSniffer.domSnifferScript, null)

        if (resolvedUrl.startsWith("https://", ignoreCase = true)) {
          val pending = runtime.upgradedFromHttpTabs[tabId]
          if (pending != null &&
            WebViewTabPool.normalizeHostKey(pending.second) != WebViewTabPool.normalizeHostKey(resolvedUrl)
          ) {
            runtime.upgradedFromHttpTabs.remove(tabId)
          }
        }
        callbacks.onPageFinished(
          tabId = tabId,
          url = resolvedUrl,
          title = title,
          loadTimeMs = elapsed,
          canGoBack = view?.canGoBack() == true,
          canGoForward = view?.canGoForward() == true,
        )
      }

      override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
      ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true && error != null) {
          val failedUrl = request.url?.toString().orEmpty()
          val pendingUpgrade = runtime.upgradedFromHttpTabs[tabId]
          if (pendingUpgrade != null &&
            WebViewTabPool.normalizeHostKey(pendingUpgrade.second) == WebViewTabPool.normalizeHostKey(failedUrl)
          ) {
            runtime.upgradedFromHttpTabs.remove(tabId)
            val reason = error.description?.toString().orEmpty().ifBlank { "HTTPS connection failed" }
            runtime.mainScope.launch(Dispatchers.Main) {
              callbacks.onHttpsUpgradeFailed(
                tabId = tabId,
                failedHttpsUrl = failedUrl,
                fallbackHttpUrl = pendingUpgrade.first,
                reason = reason,
              )
            }
          }
          callbacks.onMainFrameNetworkError(
            tabId = tabId,
            errorCode = error.errorCode,
            description = error.description?.toString().orEmpty(),
          )
        }
      }

      override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
      ) {
        handler?.cancel()
        val failedUrl = error?.url.orEmpty()
        val pendingUpgrade = runtime.upgradedFromHttpTabs[tabId]
        if (pendingUpgrade != null &&
          (failedUrl.isBlank() ||
            WebViewTabPool.normalizeHostKey(pendingUpgrade.second) == WebViewTabPool.normalizeHostKey(failedUrl))
        ) {
          runtime.upgradedFromHttpTabs.remove(tabId)
          runtime.mainScope.launch(Dispatchers.Main) {
            callbacks.onHttpsUpgradeFailed(
              tabId = tabId,
              failedHttpsUrl = pendingUpgrade.second,
              fallbackHttpUrl = pendingUpgrade.first,
              reason = "TLS/SSL certificate validation failed",
            )
          }
        }
      }

      override fun onReceivedHttpAuthRequest(
        view: WebView?,
        handler: HttpAuthHandler?,
        host: String?,
        realm: String?,
      ) {
        val authTarget =
          runtime.proxyAuthTargetProvider?.invoke() ?: runtime.speedEngine.getActiveProxyAuthTarget()
        if (authTarget != null &&
          handler != null &&
          WebViewTabPool.shouldProvideProxyCredentials(host, authTarget.host)
        ) {
          handler.proceed(authTarget.username, authTarget.password)
        } else {
          super.onReceivedHttpAuthRequest(view, handler, host, realm)
        }
      }
    }

  private fun createWebChromeClient(
    tabId: String,
    isIncognito: Boolean,
    runtime: TabPoolRuntimeAccess,
    callbacks: TabWebCallbacks,
  ): WebChromeClient =
    object : WebChromeClient() {
      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        callbacks.onProgressChanged(tabId, newProgress)
      }

      override fun onReceivedTitle(view: WebView?, title: String?) {
        if (!title.isNullOrBlank()) {
          runtime.currentTitles[tabId] = title
          callbacks.onTitleReceived(tabId, title)
        }
      }

      override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
        super.onReceivedIcon(view, icon)
        if (icon != null && !isIncognito && tabId !in runtime.incognitoTabIds) {
          val pageUrl = view?.url ?: runtime.currentUrls[tabId].orEmpty()
          if (pageUrl.isNotBlank()) {
            FaviconCache.saveFaviconAsync(runtime.appContext, runtime.mainScope, pageUrl, icon)
          }
        }
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
          callbacks.onShowFullscreenView(view, callback)
        }
      }

      override fun onHideCustomView() {
        callbacks.onHideFullscreenView()
      }

      override fun onPermissionRequest(request: PermissionRequest?) {
        request ?: return
        val tabIncognito = isIncognito || tabId in runtime.incognitoTabIds
        runtime.permissionBridge.handleWebPermissionRequest(
          tabId = tabId,
          pageUrl = runtime.currentUrls[tabId].orEmpty(),
          isIncognito = tabIncognito,
          request = request,
          callbacks = callbacks,
        )
      }

      override fun onPermissionRequestCanceled(request: PermissionRequest?) {
        super.onPermissionRequestCanceled(request)
        callbacks.onSitePermissionCanceled(tabId)
      }

      override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?,
      ) {
        callback ?: return
        val tabIncognito = isIncognito || tabId in runtime.incognitoTabIds
        runtime.permissionBridge.handleGeolocationRequest(
          tabId = tabId,
          pageUrl = runtime.currentUrls[tabId].orEmpty(),
          isIncognito = tabIncognito,
          origin = origin,
          callback = callback,
          callbacks = callbacks,
        )
      }

      override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: android.os.Message?,
      ): Boolean {
        if (runtime.isKillSwitchBlocking || !isUserGesture) {
          return false
        }

        val pageUrl = runtime.currentUrls[tabId].orEmpty()
        val adBlockActive =
          runtime.currentSettings.ublockEnabled &&
            !WebViewTabPool.isHostAdBlockPaused(pageUrl) &&
            !WebViewTabPool.isHostMediaCompatBypassed(pageUrl)
        if (adBlockActive) {
          val hitExtraUrl =
            view?.hitTestResult?.let { hit ->
              if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
              ) {
                hit.extra
              } else {
                null
              }
            }
          val domLinkUrl =
            runtime.lastDomTouchTargets[tabId]
              ?.takeIf { System.currentTimeMillis() - it.first <= 1_500L }
              ?.second
              ?.linkUrl
          val candidatePopupUrl = hitExtraUrl ?: domLinkUrl
          if (!candidatePopupUrl.isNullOrBlank()) {
            val popupUri = runCatching { Uri.parse(candidatePopupUrl) }.getOrNull()
            if (UBlockEngine.isNavigationAdBlocked(popupUri, pageUrl = pageUrl, isMainFrame = false, enabled = true)) {
              callbacks.onTrackerBlocked(tabId, 0L)
              return false
            }
          }
        }

        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val popupIncognito = isIncognito || tabId in runtime.incognitoTabIds
        val newTabId = callbacks.onCreatePopupTabRequested(isIncognito = popupIncognito) ?: return false
        val popupWebView =
          runtime.getOrCreateWebView(
            tabId = newTabId,
            isIncognito = popupIncognito,
            callbacks = callbacks,
          )
        transport.webView = popupWebView
        resultMsg.sendToTarget()
        return true
      }
    }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachDownloadAndContextListeners(
    webView: WebView,
    tabId: String,
    runtime: TabPoolRuntimeAccess,
    callbacks: TabWebCallbacks,
  ) {
    webView.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN,
        MotionEvent.ACTION_UP -> runtime.markUserGesture(tabId)
      }
      false
    }

    webView.setDownloadListener(
      DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
        if (runtime.isKillSwitchBlocking) return@DownloadListener
        val rawUrl = url.orEmpty().trim()
        val isBlob = rawUrl.startsWith("blob:", ignoreCase = true)
        val isHttp = rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)
        val isData = rawUrl.startsWith("data:", ignoreCase = true)
        if (!isBlob && !isHttp && !isData) return@DownloadListener

        val hasGesture = runtime.consumeRecentUserGesture(tabId)
        if (isBlob) {
          val nonce =
            runtime.issueBlobDownloadNonce(
              tabId = tabId,
              hasUserGesture = hasGesture,
              suggestedNameHint = contentDisposition.orEmpty(),
              mimeTypeHint = mimetype.orEmpty(),
            ) ?: return@DownloadListener
          val js =
            """
            (function(bUrl, dispName, mime, maxBytes, reqNonce) {
              fetch(bUrl).then(function(r) { return r.blob(); }).then(function(blob) {
                if (blob.size > maxBytes) { return; }
                var reader = new FileReader();
                reader.onloadend = function() {
                  if (!reader.result) return;
                  var resolvedMime = blob.type || mime || '';
                  if (window.NetCruiserMediaChannel && typeof window.NetCruiserMediaChannel.postMessage === 'function') {
                    window.NetCruiserMediaChannel.postMessage(JSON.stringify({
                      type: 'blobDownload',
                      payload: { dataUrl: reader.result, suggestedName: dispName, mimeType: resolvedMime, nonce: reqNonce }
                    }));
                  } else if (window.NetCruiserMediaBridge && window.NetCruiserMediaBridge.onBlobDownloadData) {
                    window.NetCruiserMediaBridge.onBlobDownloadData(reader.result, dispName, resolvedMime, reqNonce);
                  }
                };
                reader.readAsDataURL(blob);
              }).catch(function() {});
            })(${JSONObject.quote(rawUrl)}, ${JSONObject.quote(contentDisposition.orEmpty())}, ${JSONObject.quote(mimetype.orEmpty())}, ${WebViewTabPool.MAX_BLOB_DOWNLOAD_BYTES}, ${JSONObject.quote(nonce)});
            """.trimIndent()
          webView.evaluateJavascript(js, null)
        } else {
          callbacks.onDownloadRequested(
            url = rawUrl,
            userAgent = userAgent.orEmpty(),
            contentDisposition = contentDisposition.orEmpty(),
            mimeType = mimetype.orEmpty(),
            hasUserGesture = hasGesture,
            tabId = tabId,
          )
        }
      }
    )

    webView.isLongClickable = true
    webView.setOnLongClickListener { view ->
      val hit = (view as? WebView)?.hitTestResult
      if (hit?.type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
        return@setOnLongClickListener false
      }
      val freshDom =
        runtime.lastDomTouchTargets[tabId]
          ?.takeIf { System.currentTimeMillis() - it.first <= 2_500L }
          ?.second
      val pageUrl = runtime.currentUrls[tabId].orEmpty()
      val target =
        WebViewTabPool.resolveContextTarget(
          pageUrl = pageUrl,
          hitType = hit?.type ?: WebView.HitTestResult.UNKNOWN_TYPE,
          hitExtra = hit?.extra,
          domTarget = freshDom,
        )
      if (target != null && target.hasAnyTarget) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        callbacks.onContextMenuRequested(tabId, target)
        true
      } else {
        false
      }
    }
  }

  private fun classifyExtensionlessVideoRequest(
    url: String,
    headers: Map<String, String>,
    referer: String,
    pageTitle: String,
  ): DetectedMediaItem? {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
    if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(url, referer)) return null
    val cleanPath = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    if (ext in NON_VIDEO_EXTENSIONS) return null

    val hasRange = headers.keys.any { it.equals("Range", ignoreCase = true) }
    val hasVideoAccept =
      headers.entries.any { (k, v) ->
        k.equals("Accept", ignoreCase = true) && v.contains("video/", ignoreCase = true)
      }
    if (!hasRange && !hasVideoAccept) return null

    val title = pageTitle.ifBlank { "Web Video" }
    return DetectedMediaItem(
      url = url,
      title = title,
      kind = MediaKind.VIDEO,
      mimeType = "video/mp4",
      sourcePageUrl = referer,
    )
  }

  private val NON_VIDEO_EXTENSIONS =
    setOf(
      "ts", "m4s", "mp3", "aac", "m4a", "ogg", "opus", "flac", "wav",
      "vtt", "srt", "ass", "ttml",
      "js", "css", "html", "htm", "json", "xml", "txt", "pdf",
      "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif",
      "woff", "woff2", "ttf", "otf", "eot",
    )
}
