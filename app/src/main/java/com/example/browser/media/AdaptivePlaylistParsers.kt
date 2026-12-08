package com.example.browser.media

import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.net.URI
import java.util.Locale
import kotlin.math.roundToLong

internal object AdaptivePlaylistParsers {

  data class HlsMediaStats(
    val initMapUrl: String? = null,
    val segmentUrls: List<String>,
    val directMp4Urls: List<String> = emptyList(),
    val hasByteRange: Boolean = false,
    val isDrmProtected: Boolean = false,
    val totalDurationSeconds: Long,
  )

  fun parseHlsMasterVariants(
    parent: DetectedMediaItem,
    playlistText: String,
  ): List<DetectedMediaItem> {
    val lines = playlistText.lines()
    val base = runCatching { URI(parent.url) }.getOrNull() ?: return emptyList()
    val variants = mutableListOf<DetectedMediaItem>()
    val seenUrls = HashSet<String>()

    for (i in lines.indices) {
      val line = lines[i].trim()
      if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
        val attrs = line.substringAfter(':')
        val bandwidth =
          Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
            .find(attrs)
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()
        val resolution =
          Regex("RESOLUTION=(\\d+x\\d+)", RegexOption.IGNORE_CASE)
            .find(attrs)
            ?.groupValues
            ?.getOrNull(1)
        val nameAttr =
          Regex("NAME=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .find(attrs)
            ?.groupValues
            ?.getOrNull(1)

        val nextUriLine =
          lines
            .drop(i + 1)
            .firstOrNull { candidate ->
              val t = candidate.trim()
              t.isNotEmpty() && !t.startsWith("#")
            }
            ?.trim() ?: continue

        val resolvedUrl = runCatching { base.resolve(nextUriLine).toString() }.getOrNull() ?: continue
        if (!seenUrls.add(resolvedUrl)) continue

        val heightLabel =
          resolution
            ?.substringAfter('x')
            ?.toIntOrNull()
            ?.let { "${it}p" }
            ?: nameAttr
            ?: bandwidth?.let { "${it / 1000}kbps" }
            ?: "Variant"

        val cleanTitle = "${parent.title.substringBefore(" [")} [$heightLabel]"
        variants.add(
          DetectedMediaItem(
            url = resolvedUrl,
            title = cleanTitle,
            kind = MediaKind.STREAM_HLS,
            mimeType = "application/x-mpegURL",
            sourcePageUrl = parent.sourcePageUrl,
            posterUrl = parent.posterUrl,
            durationSeconds = parent.durationSeconds,
            resolutionLabel = heightLabel,
            bitrateBps = bandwidth,
            parentPlaylistUrl = parent.url,
          )
        )
      } else if (line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) {
        val uriAttr =
          Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(line)
            ?.groupValues
            ?.getOrNull(1) ?: continue
        val resolvedUrl = runCatching { base.resolve(uriAttr).toString() }.getOrNull() ?: continue
        if (!seenUrls.add(resolvedUrl)) continue
        val isAudio = line.contains("TYPE=AUDIO", ignoreCase = true)
        val nameAttr =
          Regex("""NAME="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(line)
            ?.groupValues
            ?.getOrNull(1) ?: if (isAudio) "Audio" else "Track"
        variants.add(
          DetectedMediaItem(
            url = resolvedUrl,
            title = "${parent.title.substringBefore(" [")} [$nameAttr]",
            kind = if (isAudio) MediaKind.AUDIO else MediaKind.STREAM_HLS,
            mimeType = if (isAudio) "audio/mp4" else "application/x-mpegURL",
            sourcePageUrl = parent.sourcePageUrl,
            durationSeconds = parent.durationSeconds,
            resolutionLabel = nameAttr,
            parentPlaylistUrl = parent.url,
          )
        )
      }
    }

    return variants.sortedByDescending { it.bitrateBps ?: 0L }
  }

  fun parseHlsMediaPlaylistStats(playlistUrl: String, playlistText: String): HlsMediaStats {
    val base = runCatching { URI(playlistUrl) }.getOrNull()
    val segments = mutableListOf<String>()
    val directMp4Set = LinkedHashSet<String>()
    var initMapUrl: String? = null
    var hasByteRange = false
    var isDrmProtected = false
    var totalDuration = 0.0

    playlistText.lineSequence().forEach { raw ->
      val line = raw.trim()
      when {
        line.isEmpty() -> Unit
        line.startsWith("#EXT-X-KEY:", ignoreCase = true) ||
          line.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true) -> {
          val upper = line.uppercase(Locale.US)
          if (
            upper.contains("SAMPLE-AES") ||
              upper.contains("WIDEVINE") ||
              upper.contains("PLAYREADY") ||
              upper.contains("STREAMINGKEYDELIVERY") ||
              upper.contains("EDEF8BA9")
          ) {
            isDrmProtected = true
          }
        }
        line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
          val uriAttr =
            Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
              .find(line)
              ?.groupValues
              ?.getOrNull(1)
          if (!uriAttr.isNullOrBlank()) {
            val resolved =
              if (base != null) runCatching { base.resolve(uriAttr).toString() }.getOrNull()
              else uriAttr
            if (!resolved.isNullOrBlank()) {
              initMapUrl = resolved
            }
          }
        }
        line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
          hasByteRange = true
        }
        line.startsWith("#EXTINF:", ignoreCase = true) -> {
          val durStr = line.removePrefix("#EXTINF:").substringBefore(',').trim()
          totalDuration += durStr.toDoubleOrNull() ?: 0.0
        }
        !line.startsWith("#") -> {
          val resolved =
            if (base != null) runCatching { base.resolve(line).toString() }.getOrNull()
            else line
          if (!resolved.isNullOrBlank()) {
            segments.add(resolved)
            val pathLower = resolved.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            if (pathLower.endsWith(".mp4") || pathLower.endsWith(".m4v") || pathLower.endsWith(".webm")) {
              directMp4Set.add(resolved)
            }
          }
        }
      }
    }

    val surfacedMp4s =
      if (hasByteRange || directMp4Set.size <= 10) directMp4Set.toList()
      else emptyList()

    return HlsMediaStats(
      initMapUrl = initMapUrl,
      segmentUrls = segments,
      directMp4Urls = surfacedMp4s,
      hasByteRange = hasByteRange,
      isDrmProtected = isDrmProtected,
      totalDurationSeconds = totalDuration.roundToLong(),
    )
  }

  fun parseDashMpd(parent: DetectedMediaItem, mpdXml: String): List<DetectedMediaItem> {
    val rootBase = runCatching { URI(parent.url) }.getOrNull()
    val mpdDurationMatch =
      Regex("""mediaPresentationDuration\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(mpdXml)
    val durationSec =
      mpdDurationMatch?.groupValues?.getOrNull(1)?.let { parseIso8601DurationSeconds(it) }
        ?: parent.durationSeconds

    val results = mutableListOf<DetectedMediaItem>()
    val seenUrls = HashSet<String>()

    val repRegex =
      Regex("""<Representation\b([^>]*)(?:>(.*?)</Representation>|/>)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    repRegex.findAll(mpdXml).forEach { match ->
      val attrs = match.groupValues[1]
      val body = match.groupValues.getOrNull(2).orEmpty()

      val bandwidth =
        Regex("""bandwidth\s*=\s*"(\d+)"""", RegexOption.IGNORE_CASE)
          .find(attrs)
          ?.groupValues
          ?.getOrNull(1)
          ?.toLongOrNull()
      val height =
        Regex("""height\s*=\s*"(\d+)"""", RegexOption.IGNORE_CASE)
          .find(attrs)
          ?.groupValues
          ?.getOrNull(1)
          ?.toIntOrNull()
      val mime =
        Regex("""mimeType\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
          .find(attrs)
          ?.groupValues
          ?.getOrNull(1)

      val baseUrlMatch =
        Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE).find(body)
      val rawBaseUrl = baseUrlMatch?.groupValues?.getOrNull(1)?.trim()

      val resolvedDirectUrl =
        if (!rawBaseUrl.isNullOrBlank() && rootBase != null) {
          runCatching { rootBase.resolve(rawBaseUrl).toString() }.getOrNull()
        } else {
          null
        }

      val isAudioOnly = mime?.startsWith("audio/", ignoreCase = true) == true
      val label =
        when {
          height != null -> "${height}p"
          isAudioOnly -> "Audio"
          bandwidth != null -> "${bandwidth / 1000}kbps"
          else -> "DASH"
        }

      if (!resolvedDirectUrl.isNullOrBlank() && seenUrls.add(resolvedDirectUrl)) {
        val kind = if (isAudioOnly) MediaKind.AUDIO else MediaKind.VIDEO
        results.add(
          DetectedMediaItem(
            url = resolvedDirectUrl,
            title = "${parent.title.substringBefore(" [")} [$label]",
            kind = kind,
            mimeType = mime ?: if (isAudioOnly) "audio/mp4" else "video/mp4",
            sourcePageUrl = parent.sourcePageUrl,
            durationSeconds = durationSec,
            contentSizeBytes =
              if (bandwidth != null && durationSec != null && durationSec > 0L) {
                (bandwidth / 8L) * durationSec
              } else null,
            isSizeEstimated = bandwidth != null && durationSec != null && durationSec > 0L,
            resolutionLabel = label,
            bitrateBps = bandwidth,
            parentPlaylistUrl = parent.url,
          )
        )
      } else if (bandwidth != null && durationSec != null && durationSec > 0L) {
        val estSize = (bandwidth / 8L) * durationSec
        results.add(
          DetectedMediaItem(
            url = "${parent.url}#dash_$label",
            title = "${parent.title.substringBefore(" [")} [$label]",
            kind = MediaKind.STREAM_DASH,
            mimeType = mime ?: "application/dash+xml",
            sourcePageUrl = parent.sourcePageUrl,
            durationSeconds = durationSec,
            contentSizeBytes = estSize,
            isSizeEstimated = true,
            resolutionLabel = label,
            bitrateBps = bandwidth,
            parentPlaylistUrl = parent.url,
          )
        )
      }
    }

    return results.distinctBy { it.url }.sortedByDescending { it.bitrateBps ?: 0L }
  }

  fun parseIso8601DurationSeconds(iso: String): Long? {
    val match =
      Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""", RegexOption.IGNORE_CASE).find(iso)
        ?: return null
    val hours = match.groupValues[1].toLongOrNull() ?: 0L
    val mins = match.groupValues[2].toLongOrNull() ?: 0L
    val secs = match.groupValues[3].toDoubleOrNull()?.roundToLong() ?: 0L
    val total = hours * 3600L + mins * 60L + secs
    return total.takeIf { it > 0L }
  }
}
