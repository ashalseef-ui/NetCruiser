package com.example.browser

import androidx.core.net.toUri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

object MediaSniffer {

  const val DEFAULT_BROWSER_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

  const val MIN_DOWNLOADABLE_VIDEO_BYTES = 1_048_576L // Strictly > 1 MB (1,048,576 bytes)
  const val MIN_DURATION_SECONDS_FOR_VIDEO = 4L
  private const val MAX_PROBE_CACHE_ENTRIES = 200
  private const val PROBE_CACHE_TTL_MS = 5 * 60_000L

  private val videoExtensions = setOf("mp4", "webm", "mkv", "mov", "m4v", "3gp", "avi", "flv")
  private val audioExtensions = setOf("mp3", "aac", "m4a", "ogg", "opus", "flac", "wav")
  private val playlistExtensions = setOf("m3u", "pls", "xspf")
  private val imageOrThumbExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "avif")

  private val adOrJunkUrlTokenRegex =
    Regex(
      """(?:^|[/_.\-])(?:thumb(?:nail)?s?|thumbs?|preview(?:s|_clip|_video)?|teaser|storyboard|sprite|poster|avatar|banner|sticker|emoji|reaction|favicon|spinner|placeholder|loading|intro_loop|hover_preview|video_preview|mini_preview|micro|bumper|preroll|midroll|postroll|commercial|sponsored|ad_clip|advideo|adbreak|vast|vpaid|doubleclick|googlesyndication|googleads|pagead|adservice|adsystem)(?:$|[/_.\-\d])""",
      RegexOption.IGNORE_CASE,
    )

  private val adOrPreviewQueryRegex =
    Regex(
      """(?:[?&](?:adformat|ad_type|adunit|ad_break|adtag|vast|vpaid|preroll|midroll|postroll|preview=1|thumbnail=(?:1|true)|thumb=(?:1|true)|format=thumb|size=thumb|mimetype=image))""",
      RegexOption.IGNORE_CASE,
    )

  /**
   * Returns true if the URL belongs to an ad server, VAST/VPAID break, tracking pixel,
   * static image/thumbnail, animated sprite/storyboard, or hover preview micro-clip.
   */
  fun isLikelyAdOrThumbnailOrPreviewUrl(url: String, pageUrl: String = ""): Boolean {
    if (url.isBlank()) return true
    val parsed = runCatching { url.toUri() }.getOrNull() ?: return true
    val scheme = parsed.scheme?.lowercase(Locale.US)
    if (scheme != "http" && scheme != "https") return true

    val cleanPath = (parsed.path ?: "").lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    if (ext in imageOrThumbExtensions) return true

    if (adOrPreviewQueryRegex.containsMatchIn(url)) return true

    val hostLower = (parsed.host ?: "").lowercase(Locale.US)
    if (adOrJunkUrlTokenRegex.containsMatchIn(cleanPath) || adOrJunkUrlTokenRegex.containsMatchIn(hostLower)) {
      return true
    }

    val adBlocked =
      runCatching {
        com.example.browser.ublock.UBlockEngine.shouldBlock(
          uri = parsed,
          pageUrl = pageUrl,
          enabled = true,
        )
      }.getOrDefault(false)
    return adBlocked
  }

  fun classifyUrl(url: String, pageUrl: String, pageTitle: String): DetectedMediaItem? {
    if (url.isBlank() || url.startsWith("data:") || url.startsWith("blob:")) return null
    if (isLikelyAdOrThumbnailOrPreviewUrl(url, pageUrl)) return null
    val parsed = runCatching { url.toUri() }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase(Locale.US)
    if (scheme != "http" && scheme != "https") return null

    val pathLower = (parsed.path ?: "").lowercase(Locale.US)
    val ext = pathLower.substringAfterLast('.', "")
    val fullLower = url.lowercase(Locale.US)

    // Skip individual HLS/DASH media chunks when master/media playlists are used
    if (ext == "ts" || ext == "m4s") return null

    val mimeParam = parsed.getQueryParameter("mime")?.lowercase(Locale.US).orEmpty()

    val (kind, mime) =
      when {
        ext == "m3u8" || fullLower.contains(".m3u8") || mimeParam.contains("mpegurl") ->
          MediaKind.STREAM_HLS to "application/x-mpegURL"
        ext == "mpd" || fullLower.contains(".mpd") || mimeParam.contains("dash+xml") ->
          MediaKind.STREAM_DASH to "application/dash+xml"
        ext in playlistExtensions ->
          MediaKind.PLAYLIST to
            when (ext) {
              "pls" -> "audio/x-scpls"
              "xspf" -> "application/xspf+xml"
              else -> "audio/x-mpegurl"
            }
        ext in videoExtensions || mimeParam.startsWith("video/") || fullLower.contains("googlevideo.com") || fullLower.contains("videoplayback") -> {
          val resolvedExt = if (ext in videoExtensions && ext != "m4v") ext else "mp4"
          MediaKind.VIDEO to "video/$resolvedExt"
        }
        ext in audioExtensions || mimeParam.startsWith("audio/") -> {
          val resolvedExt = if (ext in audioExtensions) ext else "mpeg"
          MediaKind.AUDIO to "audio/$resolvedExt"
        }
        else -> return null
      }

    val fileName =
      parsed.lastPathSegment?.takeIf { it.isNotBlank() && it.length <= 72 && it.contains('.') }
        ?: pageTitle.ifBlank { "Captured Video" }

    return DetectedMediaItem(
      url = url,
      title = fileName,
      kind = kind,
      mimeType = mime,
      sourcePageUrl = pageUrl,
    )
  }

  data class VideoProbeResult(
    val isDownloadable: Boolean,
    val contentSizeBytes: Long? = null,
    val mimeType: String? = null,
    val resolvedUrl: String? = null,
  )

  data class PlaybackHeaderContext(
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String = DEFAULT_BROWSER_USER_AGENT,
  )

  private data class CachedProbeEntry(
    val timestampMs: Long,
    val result: VideoProbeResult,
  )

  private val playbackContextByUrl = java.util.concurrent.ConcurrentHashMap<String, PlaybackHeaderContext>()
  private val playbackContextByHost = java.util.concurrent.ConcurrentHashMap<String, PlaybackHeaderContext>()
  private val probeCache = java.util.concurrent.ConcurrentHashMap<String, CachedProbeEntry>()

  fun registerPlaybackContext(
    mediaUrl: String,
    sourcePageUrl: String?,
    userAgent: String = DEFAULT_BROWSER_USER_AGENT,
  ) {
    val validReferer =
      sourcePageUrl?.trim()?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
      }
    val origin =
      validReferer?.let { ref ->
        runCatching {
          val u = URI(ref)
          if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
            "${u.scheme}://${u.authority}"
          } else null
        }.getOrNull()
      }
    val ctx = PlaybackHeaderContext(referer = validReferer, origin = origin, userAgent = userAgent)
    playbackContextByUrl[mediaUrl] = ctx
    runCatching { URI(mediaUrl).host?.lowercase(Locale.US) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { host ->
      playbackContextByHost[host] = ctx
    }
  }

  fun getPlaybackContext(url: String): PlaybackHeaderContext? {
    playbackContextByUrl[url]?.let { return it }
    val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull()
    return if (!host.isNullOrBlank()) playbackContextByHost[host] else null
  }

  fun clearPlaybackContexts() {
    playbackContextByUrl.clear()
    playbackContextByHost.clear()
    probeCache.clear()
  }

  fun getCookiesForUrl(url: String): String? =
    runCatching { CookieManager.getInstance().getCookie(url) }
      .getOrNull()
      ?.takeIf { it.isNotBlank() }

  fun buildBrowserRequestBuilder(
    url: String,
    referer: String? = null,
    userAgent: String = DEFAULT_BROWSER_USER_AGENT,
  ): Request.Builder {
    val validReferer = referer?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    val builder =
      Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept", "*/*")
        .header("Accept-Language", "en-US,en;q=0.9")
    if (validReferer != null) {
      builder.header("Referer", validReferer)
      runCatching {
        val u = URI(validReferer)
        if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
          builder.header("Origin", "${u.scheme}://${u.authority}")
        }
      }
    }
    getCookiesForUrl(url)?.let { cookieHeader ->
      builder.header("Cookie", cookieHeader)
    }
    return builder
  }

  fun isDownloadableVideoResponse(
    httpCode: Int,
    contentType: String?,
    contentLength: Long?,
    minBytes: Long = MIN_DOWNLOADABLE_VIDEO_BYTES,
  ): Boolean {
    if (httpCode !in 200..299) return false
    if (contentLength != null) {
      if (contentLength <= 0L) return false
      if (minBytes > 0L && contentLength < minBytes) return false
    }
    val mimeLower = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
    if (
      mimeLower.startsWith("text/") ||
        mimeLower.startsWith("image/") ||
        mimeLower.startsWith("audio/") ||
        mimeLower.contains("html") ||
        mimeLower.contains("json") ||
        mimeLower.contains("xml") ||
        mimeLower.contains("javascript") ||
        mimeLower.contains("css")
    ) {
      return false
    }
    return mimeLower.isEmpty() ||
      mimeLower.startsWith("video/") ||
      mimeLower == "application/octet-stream" ||
      mimeLower == "binary/octet-stream" ||
      mimeLower == "application/mp4" ||
      mimeLower.contains("stream") ||
      mimeLower.contains("mpegurl")
  }

  /**
   * Verifies that a remote URL resolves cleanly (following redirects, carrying cookies & Referer/Origin),
   * does not target an ad/thumbnail/preview resource, points to a downloadable binary video resource
   * (HTTP 2xx, non-HTML/audio/image/error), and is >= [minBytes] (1 MB by default) when size is known.
   * Uses a bounded TTL cache to avoid duplicate network probes and save mobile data.
   */
  suspend fun probeDownloadableVideo(
    okHttpClient: OkHttpClient,
    url: String,
    referer: String? = null,
    minBytes: Long = MIN_DOWNLOADABLE_VIDEO_BYTES,
  ): VideoProbeResult {
    if (isLikelyAdOrThumbnailOrPreviewUrl(url, referer.orEmpty())) {
      return VideoProbeResult(isDownloadable = false)
    }

    val cacheKey = "$minBytes|$url"
    val now = System.currentTimeMillis()
    probeCache[cacheKey]?.let { cached ->
      if (now - cached.timestampMs <= PROBE_CACHE_TTL_MS) {
        return cached.result
      }
      probeCache.remove(cacheKey)
    }

    val result =
      withContext(Dispatchers.IO) {
        val headProbe =
          runCatching {
            val req = buildBrowserRequestBuilder(url, referer).head().build()
            okHttpClient.newCall(req).execute().use { response ->
              val len = response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
              val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
              val finalUrl = response.request.url.toString()
              if (response.isSuccessful) {
                val blockedRedirect = isLikelyAdOrThumbnailOrPreviewUrl(finalUrl, referer.orEmpty())
                val ok = !blockedRedirect && isDownloadableVideoResponse(response.code, mime, len, minBytes)
                VideoProbeResult(
                  isDownloadable = ok,
                  contentSizeBytes = len,
                  mimeType = mime,
                  resolvedUrl = finalUrl,
                )
              } else {
                null
              }
            }
          }.getOrNull()

        if (headProbe != null) {
          if (headProbe.isDownloadable) return@withContext headProbe
          // If HEAD returned a small known size (< minBytes), ad/thumbnail redirect, or non-video MIME on 200 OK, stop immediately to save data
          val headMime = headProbe.mimeType?.lowercase(Locale.US).orEmpty()
          if (
            headMime.contains("html") ||
              headMime.startsWith("image/") ||
              headMime.startsWith("audio/") ||
              (headProbe.contentSizeBytes != null && headProbe.contentSizeBytes < minBytes) ||
              (headProbe.resolvedUrl != null && isLikelyAdOrThumbnailOrPreviewUrl(headProbe.resolvedUrl, referer.orEmpty()))
          ) {
            return@withContext headProbe
          }
        }

        // Lightweight 1-byte range GET request to follow redirects, read exact Content-Range total size & verify video MIME
        runCatching {
          val req =
            buildBrowserRequestBuilder(url, referer)
              .header("Range", "bytes=0-0")
              .get()
              .build()
          okHttpClient.newCall(req).execute().use { response ->
            val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
            val finalUrl = response.request.url.toString()
            val contentRange = response.header("Content-Range")
            val totalFromRange = parseTotalSizeFromContentRange(contentRange)
            val len =
              totalFromRange
                ?: if (response.code == 200) {
                  response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                } else {
                  null
                }
            val blockedRedirect = isLikelyAdOrThumbnailOrPreviewUrl(finalUrl, referer.orEmpty())
            val ok = !blockedRedirect && isDownloadableVideoResponse(response.code, mime, len, minBytes)
            VideoProbeResult(
              isDownloadable = ok,
              contentSizeBytes = len,
              mimeType = mime,
              resolvedUrl = finalUrl,
            )
          }
        }.getOrElse {
          headProbe ?: VideoProbeResult(isDownloadable = false)
        }
      }

    if (probeCache.size >= MAX_PROBE_CACHE_ENTRIES) {
      probeCache.clear()
    }
    probeCache[cacheKey] = CachedProbeEntry(timestampMs = System.currentTimeMillis(), result = result)
    return result
  }

  /**
   * Queries exact remote file size via HTTP HEAD, with a lightweight Range: bytes=0-0 GET fallback
   * for CDNs/servers that block HEAD or omit Content-Length on HEAD.
   */
  suspend fun probeContentSize(
    okHttpClient: OkHttpClient,
    url: String,
    referer: String? = null,
  ): Long? = probeDownloadableVideo(okHttpClient, url, referer, minBytes = 0L).contentSizeBytes

  fun parseTotalSizeFromContentRange(contentRange: String?): Long? {
    if (contentRange.isNullOrBlank()) return null
    val totalPart = contentRange.substringAfter('/', "").trim()
    if (totalPart.isEmpty() || totalPart == "*") return null
    return totalPart.toLongOrNull()?.takeIf { it > 0L }
  }

  val domSnifferScript: String
    get() = com.example.browser.media.MediaSnifferDomScript.domSnifferScript
}

class NetCruiserMediaJsBridge(
  private val onDetected: (List<DetectedMediaItem>) -> Unit,
  private val currentPageUrlProvider: () -> String,
  private val onBlobDownloaded: (
    dataUrl: String,
    suggestedName: String,
    mimeType: String,
    hasUserGesture: Boolean,
  ) -> Unit = { _, _, _, _ -> },
  private val onTouchTarget: (linkUrl: String?, linkText: String?, imageUrl: String?, mediaUrl: String?, mediaTitle: String?) -> Unit = { _, _, _, _, _ -> },
  private val onLoginFormDetected: (Boolean) -> Unit = {},
) {
  private data class PendingBlobRequest(
    val expiresAtMs: Long,
    val hasUserGesture: Boolean,
    val suggestedNameHint: String,
    val mimeTypeHint: String,
  )

  private val secureRandom = java.security.SecureRandom()
  private val pendingBlobNonces = java.util.concurrent.ConcurrentHashMap<String, PendingBlobRequest>()

  fun issueBlobDownloadNonce(
    hasUserGesture: Boolean,
    suggestedNameHint: String = "",
    mimeTypeHint: String = "",
  ): String {
    val now = System.currentTimeMillis()
    pendingBlobNonces.entries.removeIf { it.value.expiresAtMs <= now }
    while (pendingBlobNonces.size >= MAX_PENDING_BLOB_NONCES) {
      val oldestKey = pendingBlobNonces.entries.minByOrNull { it.value.expiresAtMs }?.key ?: break
      pendingBlobNonces.remove(oldestKey)
    }
    val bytes = ByteArray(16)
    secureRandom.nextBytes(bytes)
    val nonce = bytes.joinToString("") { "%02x".format(Locale.US, it) }
    pendingBlobNonces[nonce] =
      PendingBlobRequest(
        expiresAtMs = now + BLOB_NONCE_TTL_MS,
        hasUserGesture = hasUserGesture,
        suggestedNameHint = suggestedNameHint,
        mimeTypeHint = mimeTypeHint,
      )
    return nonce
  }

  private fun consumeBlobDownloadNonce(nonce: String): PendingBlobRequest? {
    if (nonce.isBlank()) return null
    val entry = pendingBlobNonces.remove(nonce) ?: return null
    return if (entry.expiresAtMs > System.currentTimeMillis()) entry else null
  }

  fun clearPendingBlobNonces() {
    pendingBlobNonces.clear()
  }

  fun handleWebMessage(rawMessage: String) {
    if (rawMessage.isBlank() || rawMessage.length > MAX_WEB_MESSAGE_CHARS) return
    val hasPendingBlobNonce =
      if (rawMessage.length > MAX_CONTROL_MESSAGE_CHARS) {
        val now = System.currentTimeMillis()
        pendingBlobNonces.entries.removeIf { it.value.expiresAtMs <= now }
        pendingBlobNonces.isNotEmpty()
      } else {
        true
      }
    if (!hasPendingBlobNonce) return

    runCatching {
      val envelope = JSONObject(rawMessage)
      val type = envelope.optString("type")
      if (type != "blobDownload" && rawMessage.length > MAX_CONTROL_MESSAGE_CHARS) return
      when (type) {
        "mediaFound" -> {
          val array = envelope.optJSONArray("payload") ?: return
          val serialized = array.toString()
          if (serialized.length <= MAX_MEDIA_JSON_CHARS) {
            parseAndEmitMediaArray(array)
          }
        }
        "touchTarget" -> {
          val payload = envelope.optJSONObject("payload") ?: return
          val serialized = payload.toString()
          if (serialized.length <= MAX_TOUCH_JSON_CHARS) {
            handleTouchTargetObject(payload)
          }
        }
        "loginFormDetected" -> {
          val payload = envelope.optJSONObject("payload") ?: return
          onLoginFormDetected(payload.optBoolean("hasLoginForm", false))
        }
        "blobDownload" -> {
          val payload = envelope.optJSONObject("payload") ?: return
          acceptBlobDownloadPayload(
            dataUrl = payload.optString("dataUrl"),
            suggestedName = payload.optString("suggestedName"),
            mimeType = payload.optString("mimeType"),
            nonce = payload.optString("nonce"),
          )
        }
      }
    }
  }

  @JavascriptInterface
  fun onLoginFormDetected(hasLoginForm: Boolean) {
    onLoginFormDetected.invoke(hasLoginForm)
  }

  @JavascriptInterface
  fun onTouchTargetDetected(jsonPayload: String) {
    if (jsonPayload.isBlank() || jsonPayload.length > MAX_TOUCH_JSON_CHARS) return
    runCatching {
      handleTouchTargetObject(JSONObject(jsonPayload))
    }
  }

  private fun handleTouchTargetObject(obj: JSONObject) {
    val linkUrl = obj.optString("linkUrl").take(MAX_URL_LENGTH).takeIf { it.isNotBlank() }
    val linkText = obj.optString("linkText").take(MAX_TITLE_LENGTH).takeIf { it.isNotBlank() }
    val imageUrl = obj.optString("imageUrl").take(MAX_URL_LENGTH).takeIf { it.isNotBlank() }
    val mediaUrl = obj.optString("mediaUrl").take(MAX_URL_LENGTH).takeIf { it.isNotBlank() }
    val mediaTitle = obj.optString("mediaTitle").take(MAX_TITLE_LENGTH).takeIf { it.isNotBlank() }
    onTouchTarget(linkUrl, linkText, imageUrl, mediaUrl, mediaTitle)
  }

  @JavascriptInterface
  fun onBlobDownloadData(
    dataUrl: String,
    suggestedName: String,
    mimeType: String,
    nonce: String,
  ) {
    acceptBlobDownloadPayload(
      dataUrl = dataUrl,
      suggestedName = suggestedName,
      mimeType = mimeType,
      nonce = nonce,
    )
  }

  private fun acceptBlobDownloadPayload(
    dataUrl: String,
    suggestedName: String,
    mimeType: String,
    nonce: String,
  ) {
    val pending = consumeBlobDownloadNonce(nonce) ?: return
    if (!dataUrl.startsWith("data:", ignoreCase = true) || dataUrl.length > MAX_BLOB_DATA_URL_CHARS) {
      return
    }
    val resolvedName = suggestedName.ifBlank { pending.suggestedNameHint }.take(MAX_TITLE_LENGTH)
    val resolvedMime = mimeType.ifBlank { pending.mimeTypeHint }.take(120)
    onBlobDownloaded(dataUrl, resolvedName, resolvedMime, pending.hasUserGesture)
  }

  @JavascriptInterface
  fun onMediaFound(jsonPayload: String) {
    if (jsonPayload.isBlank() || jsonPayload.length > MAX_MEDIA_JSON_CHARS) return
    runCatching {
      parseAndEmitMediaArray(JSONArray(jsonPayload))
    }
  }

  private fun parseAndEmitMediaArray(array: JSONArray) {
    val pageUrl = currentPageUrlProvider()
    val count = minOf(array.length(), MAX_MEDIA_ITEMS)
    val items = buildList {
      for (i in 0 until count) {
        val obj = array.optJSONObject(i) ?: continue
        val url = obj.optString("url").take(MAX_URL_LENGTH)
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
          continue
        }
        if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(url, pageUrl)) {
          continue
        }
        val contentLen = obj.optLong("contentLength", -1L).takeIf { it > 0L }
        if (contentLen != null && contentLen < MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES) {
          continue
        }
        val kindStr = obj.optString("kind", "VIDEO")
        val kind =
          when (kindStr) {
            "AUDIO" -> MediaKind.AUDIO
            "STREAM_HLS" -> MediaKind.STREAM_HLS
            "STREAM_DASH" -> MediaKind.STREAM_DASH
            "PLAYLIST" -> MediaKind.PLAYLIST
            else -> MediaKind.VIDEO
          }
        val mime =
          when (kind) {
            MediaKind.AUDIO -> "audio/mpeg"
            MediaKind.STREAM_HLS -> "application/x-mpegURL"
            MediaKind.STREAM_DASH -> "application/dash+xml"
            MediaKind.PLAYLIST -> "audio/x-mpegurl"
            MediaKind.VIDEO -> "video/mp4"
          }
        val duration = obj.optLong("duration", 0L).takeIf { it > 0L }
        if (duration != null && duration < MediaSniffer.MIN_DURATION_SECONDS_FOR_VIDEO) {
          continue
        }
        val poster = obj.optString("poster").take(MAX_URL_LENGTH).takeIf { it.isNotBlank() }
        add(
          DetectedMediaItem(
            url = url,
            title = obj.optString("title").take(MAX_TITLE_LENGTH).ifBlank { "Web Video" },
            kind = kind,
            mimeType = mime,
            sourcePageUrl = pageUrl,
            posterUrl = poster,
            durationSeconds = duration,
            contentSizeBytes = contentLen,
          )
        )
      }
    }
    if (items.isNotEmpty()) {
      onDetected(items)
    }
  }

  companion object {
    const val MAX_MEDIA_JSON_CHARS = 65_536
    const val MAX_MEDIA_ITEMS = 40
    const val MAX_TOUCH_JSON_CHARS = 16_384
    const val MAX_CONTROL_MESSAGE_CHARS = 128 * 1024
    const val MAX_BLOB_DATA_URL_CHARS = 7_500_000
    const val MAX_WEB_MESSAGE_CHARS = 7_600_000
    const val MAX_URL_LENGTH = 4096
    const val MAX_TITLE_LENGTH = 240
    const val BLOB_NONCE_TTL_MS = 60_000L
    const val MAX_PENDING_BLOB_NONCES = 16
  }
}
