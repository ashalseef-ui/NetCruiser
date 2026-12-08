package com.example.browser

import com.example.browser.media.AdaptivePlaylistParsers
import com.example.browser.media.LegacyPlaylistParsers
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

data class PlaylistResolutionResult(
  val updatedParent: DetectedMediaItem,
  val resolvedItems: List<DetectedMediaItem>,
  val isParentDownloadableVideo: Boolean = false,
)

object PlaylistResolver {

  private const val MAX_PLAYLIST_BYTES = 512L * 1024L

  private data class FetchedPlaylist(
    val finalUrl: String,
    val text: String?,
    val directVideoMime: String? = null,
  )

  suspend fun resolve(
    okHttpClient: OkHttpClient,
    item: DetectedMediaItem,
    dataSaverEnabled: Boolean = false,
  ): PlaylistResolutionResult =
    withContext(Dispatchers.IO) {
      if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(item.url, item.sourcePageUrl)) {
        return@withContext PlaylistResolutionResult(
          updatedParent = item.copy(isResolvingMetadata = false),
          resolvedItems = emptyList(),
        )
      }

      val fetched = fetchPlaylistSafe(okHttpClient, item.url, item.sourcePageUrl)
      if (fetched == null) {
        return@withContext PlaylistResolutionResult(
          updatedParent = item.copy(isResolvingMetadata = false),
          resolvedItems = emptyList(),
        )
      }

      if (fetched.directVideoMime != null) {
        val resolvedVideo =
          item.copy(
            url = fetched.finalUrl,
            kind = MediaKind.VIDEO,
            mimeType = fetched.directVideoMime,
            isResolvingMetadata = false,
          )
        return@withContext PlaylistResolutionResult(
          updatedParent = resolvedVideo,
          resolvedItems = filterDownloadableVideoCandidates(listOf(resolvedVideo)),
          isParentDownloadableVideo = false,
        )
      }

      val text = fetched.text
      if (text.isNullOrBlank()) {
        return@withContext PlaylistResolutionResult(
          updatedParent = item.copy(isResolvingMetadata = false),
          resolvedItems = emptyList(),
        )
      }

      val resolvedItem = if (fetched.finalUrl != item.url) item.copy(url = fetched.finalUrl) else item
      val lowerUrl = resolvedItem.url.lowercase(Locale.US)
      val trimmed = text.trimStart()

      when {
        trimmed.startsWith("#EXTM3U", ignoreCase = true) &&
          (trimmed.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
            trimmed.contains("#EXT-X-TARGETDURATION", ignoreCase = true) ||
            trimmed.contains("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true) ||
            lowerUrl.contains(".m3u8")) -> {
          resolveM3u8(okHttpClient, resolvedItem, text, dataSaverEnabled)
        }

        trimmed.contains("<MPD", ignoreCase = true) || lowerUrl.contains(".mpd") -> {
          val variants = filterDownloadableVideoCandidates(parseDashMpd(resolvedItem, text))
          val best = variants.maxByOrNull { it.bitrateBps ?: 0L }
          PlaylistResolutionResult(
            updatedParent =
              resolvedItem.copy(
                isResolvingMetadata = false,
                durationSeconds = resolvedItem.durationSeconds ?: best?.durationSeconds,
                contentSizeBytes = resolvedItem.contentSizeBytes ?: best?.contentSizeBytes,
                isSizeEstimated = best?.contentSizeBytes != null,
              ),
            resolvedItems = variants,
            isParentDownloadableVideo = false,
          )
        }

        trimmed.startsWith("[playlist]", ignoreCase = true) || lowerUrl.endsWith(".pls") -> {
          val tracks = filterDownloadableVideoCandidates(parsePlsPlaylist(resolvedItem, text))
          PlaylistResolutionResult(
            updatedParent = resolvedItem.copy(isResolvingMetadata = false, segmentCount = tracks.size),
            resolvedItems = tracks,
            isParentDownloadableVideo = false,
          )
        }

        (trimmed.contains("<playlist", ignoreCase = true) && trimmed.contains("<trackList", ignoreCase = true)) ||
          lowerUrl.endsWith(".xspf") -> {
          val tracks = filterDownloadableVideoCandidates(parseXspfPlaylist(resolvedItem, text))
          PlaylistResolutionResult(
            updatedParent = resolvedItem.copy(isResolvingMetadata = false, segmentCount = tracks.size),
            resolvedItems = tracks,
            isParentDownloadableVideo = false,
          )
        }

        trimmed.startsWith("#EXTM3U", ignoreCase = true) ||
          lowerUrl.endsWith(".m3u") -> {
          val tracks = filterDownloadableVideoCandidates(parseStandardM3u(resolvedItem, text))
          PlaylistResolutionResult(
            updatedParent = resolvedItem.copy(isResolvingMetadata = false, segmentCount = tracks.size),
            resolvedItems = tracks,
            isParentDownloadableVideo = false,
          )
        }

        else -> {
          val extracted =
            filterDownloadableVideoCandidates(
              extractMediaLinksFromText(resolvedItem.url, resolvedItem.title, text)
            )
          PlaylistResolutionResult(
            updatedParent = resolvedItem.copy(isResolvingMetadata = false, segmentCount = extracted.size.takeIf { it > 0 }),
            resolvedItems = extracted,
            isParentDownloadableVideo = false,
          )
        }
      }
    }

  internal fun filterDownloadableVideoCandidates(items: List<DetectedMediaItem>): List<DetectedMediaItem> =
    items.filter { candidate ->
      (candidate.kind == MediaKind.VIDEO || candidate.kind == MediaKind.STREAM_HLS) &&
        !candidate.url.contains("#dash_") &&
        !MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(candidate.url, candidate.sourcePageUrl) &&
        (candidate.contentSizeBytes == null || candidate.contentSizeBytes >= MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES) &&
        (candidate.durationSeconds == null || candidate.durationSeconds >= MediaSniffer.MIN_DURATION_SECONDS_FOR_VIDEO)
    }

  private suspend fun resolveM3u8(
    okHttpClient: OkHttpClient,
    parent: DetectedMediaItem,
    playlistText: String,
    dataSaverEnabled: Boolean,
  ): PlaylistResolutionResult = coroutineScope {
    val parsedVariants =
      filterDownloadableVideoCandidates(
        parseHlsMasterVariants(parent, playlistText).filter { it.kind == MediaKind.STREAM_HLS }
      )
    if (parsedVariants.isNotEmpty()) {
      val variantBudget = if (dataSaverEnabled) 2 else 4
      val inspectedTriples =
        parsedVariants.take(variantBudget).map { variant ->
          async {
            val mediaText = fetchPlaylistText(okHttpClient, variant.url, parent.sourcePageUrl)
            if (mediaText != null) {
              inspectHlsMediaPlaylist(okHttpClient, variant, mediaText, dataSaverEnabled)
            } else {
              Triple(variant.copy(isResolvingMetadata = false), emptyList(), false)
            }
          }
        }.awaitAll()

      val downloadableVariants = inspectedTriples.filter { it.third }.map { it.first }
      val extractedDirectMp4s = filterDownloadableVideoCandidates(inspectedTriples.flatMap { it.second }.distinctBy { it.url })

      val combined = (extractedDirectMp4s + downloadableVariants).distinctBy { it.url }
      val best = downloadableVariants.maxByOrNull { it.bitrateBps ?: 0L }
      return@coroutineScope PlaylistResolutionResult(
        updatedParent =
          parent.copy(
            isResolvingMetadata = false,
            durationSeconds = parent.durationSeconds ?: best?.durationSeconds,
            contentSizeBytes = parent.contentSizeBytes ?: best?.contentSizeBytes,
            isSizeEstimated = best?.contentSizeBytes != null,
            segmentCount = best?.segmentCount,
          ),
        resolvedItems = combined,
        isParentDownloadableVideo = false,
      )
    }

    val (inspectedSelf, directMp4s, isDownloadable) =
      inspectHlsMediaPlaylist(okHttpClient, parent, playlistText, dataSaverEnabled)
    val filteredMp4s = filterDownloadableVideoCandidates(directMp4s)
    PlaylistResolutionResult(
      updatedParent = inspectedSelf.copy(isResolvingMetadata = false),
      resolvedItems = filteredMp4s,
      isParentDownloadableVideo = isDownloadable && filteredMp4s.isEmpty(),
    )
  }

  private suspend fun inspectHlsMediaPlaylist(
    okHttpClient: OkHttpClient,
    item: DetectedMediaItem,
    mediaPlaylistText: String,
    dataSaverEnabled: Boolean = false,
  ): Triple<DetectedMediaItem, List<DetectedMediaItem>, Boolean> {
    val stats = parseHlsMediaPlaylistStats(item.url, mediaPlaylistText)
    if (stats.isDrmProtected || stats.segmentUrls.isEmpty()) {
      return Triple(
        item.copy(isResolvingMetadata = false, segmentCount = 0),
        emptyList(),
        false,
      )
    }

    val durationSec = item.durationSeconds ?: stats.totalDurationSeconds.takeIf { it > 0L }
    if (durationSec != null && durationSec < MediaSniffer.MIN_DURATION_SECONDS_FOR_VIDEO) {
      return Triple(
        item.copy(isResolvingMetadata = false, durationSeconds = durationSec, segmentCount = stats.segmentUrls.size),
        emptyList(),
        false,
      )
    }

    var streamMeetsThreshold = false
    var estimatedBytes: Long? = null
    val bitrateEstimatedBytes =
      if (item.bitrateBps != null && item.bitrateBps > 0L && durationSec != null && durationSec > 0L) {
        (item.bitrateBps / 8L) * durationSec
      } else {
        null
      }

    if (stats.directMp4Urls.size == 1 && stats.hasByteRange) {
      val probe =
        MediaSniffer.probeDownloadableVideo(
          okHttpClient = okHttpClient,
          url = stats.directMp4Urls.first(),
          referer = item.sourcePageUrl,
          minBytes = MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES,
        )
      streamMeetsThreshold = probe.isDownloadable
      estimatedBytes = probe.contentSizeBytes
    } else if (dataSaverEnabled && bitrateEstimatedBytes != null) {
      // Under Data Saver, skip probing individual HLS segments when bitrate * duration already gives a clean estimate.
      estimatedBytes = bitrateEstimatedBytes
      streamMeetsThreshold = bitrateEstimatedBytes >= MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES
    } else {
      val segProbe =
        MediaSniffer.probeDownloadableVideo(
          okHttpClient = okHttpClient,
          url = stats.segmentUrls.first(),
          referer = item.sourcePageUrl,
          minBytes = 0L,
        )
      val sampleSize = segProbe.contentSizeBytes
      estimatedBytes =
        bitrateEstimatedBytes
          ?: sampleSize?.takeIf { it > 0L }?.let { it * stats.segmentUrls.size }
      val sizeOk = estimatedBytes == null || estimatedBytes >= MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES
      streamMeetsThreshold = segProbe.isDownloadable && sizeOk
    }

    val updatedItem =
      item.copy(
        isResolvingMetadata = false,
        durationSeconds = durationSec,
        segmentCount = stats.segmentUrls.size,
        contentSizeBytes = item.contentSizeBytes ?: estimatedBytes,
        isSizeEstimated = item.contentSizeBytes == null && estimatedBytes != null && !(stats.directMp4Urls.size == 1 && stats.hasByteRange),
      )

    if (!streamMeetsThreshold) {
      return Triple(updatedItem, emptyList(), false)
    }

    val directMp4Items =
      stats.directMp4Urls.mapIndexed { idx, mp4Url ->
        val label = item.resolutionLabel?.let { "$it MP4" } ?: "MP4"
        val cleanTitle =
          if (stats.directMp4Urls.size > 1) "${item.title.substringBefore(" [")} [$label #${idx + 1}]"
          else "${item.title.substringBefore(" [")} [$label]"
        DetectedMediaItem(
          url = mp4Url,
          title = cleanTitle,
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = item.sourcePageUrl,
          posterUrl = item.posterUrl,
          durationSeconds = durationSec,
          resolutionLabel = label,
          bitrateBps = item.bitrateBps,
          parentPlaylistUrl = item.url,
        )
      }

    return Triple(updatedItem, directMp4Items, true)
  }

  private fun fetchPlaylistText(
    okHttpClient: OkHttpClient,
    url: String,
    referer: String?,
  ): String? = fetchPlaylistSafe(okHttpClient, url, referer)?.text

  private fun fetchPlaylistSafe(
    okHttpClient: OkHttpClient,
    url: String,
    referer: String?,
  ): FetchedPlaylist? =
    runCatching {
      val req = MediaSniffer.buildBrowserRequestBuilder(url, referer).build()
      okHttpClient.newCall(req).execute().use { response ->
        if (!response.isSuccessful) return@use null
        val finalUrl = response.request.url.toString()
        if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(finalUrl, referer.orEmpty())) {
          return@use null
        }
        val mime = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (mime.startsWith("video/") || mime == "application/octet-stream" || mime == "binary/octet-stream") {
          return@use FetchedPlaylist(finalUrl = finalUrl, text = null, directVideoMime = mime.ifBlank { "video/mp4" })
        }
        if (mime.startsWith("image/") || mime.startsWith("audio/")) {
          return@use null
        }
        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
        if (contentLength > MAX_PLAYLIST_BYTES) {
          return@use FetchedPlaylist(finalUrl = finalUrl, text = null, directVideoMime = "video/mp4")
        }
        // Always cap read at MAX_PLAYLIST_BYTES even when Transfer-Encoding: chunked omits Content-Length
        val boundedBody = response.peekBody(MAX_PLAYLIST_BYTES)
        FetchedPlaylist(finalUrl = finalUrl, text = boundedBody.string())
      }
    }.getOrNull()

  fun parseHlsMasterVariants(
    parent: DetectedMediaItem,
    playlistText: String,
  ): List<DetectedMediaItem> = AdaptivePlaylistParsers.parseHlsMasterVariants(parent, playlistText)

  internal fun parseHlsMediaPlaylistStats(playlistUrl: String, playlistText: String) =
    AdaptivePlaylistParsers.parseHlsMediaPlaylistStats(playlistUrl, playlistText)

  fun parseDashMpd(parent: DetectedMediaItem, mpdXml: String): List<DetectedMediaItem> =
    AdaptivePlaylistParsers.parseDashMpd(parent, mpdXml)

  fun parseStandardM3u(parent: DetectedMediaItem, m3uText: String): List<DetectedMediaItem> =
    LegacyPlaylistParsers.parseStandardM3u(parent, m3uText)

  fun parsePlsPlaylist(parent: DetectedMediaItem, plsText: String): List<DetectedMediaItem> =
    LegacyPlaylistParsers.parsePlsPlaylist(parent, plsText)

  fun parseXspfPlaylist(parent: DetectedMediaItem, xspfText: String): List<DetectedMediaItem> =
    LegacyPlaylistParsers.parseXspfPlaylist(parent, xspfText)

  fun extractMediaLinksFromText(
    baseUrl: String,
    pageTitle: String,
    rawText: String,
  ): List<DetectedMediaItem> = LegacyPlaylistParsers.extractMediaLinksFromText(baseUrl, pageTitle, rawText)

  fun parseIso8601DurationSeconds(iso: String): Long? =
    AdaptivePlaylistParsers.parseIso8601DurationSeconds(iso)
}
