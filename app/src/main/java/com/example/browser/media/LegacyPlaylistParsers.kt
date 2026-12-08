package com.example.browser.media

import com.example.browser.MediaSniffer
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.net.URI
import kotlin.math.roundToLong

internal object LegacyPlaylistParsers {

  fun parseStandardM3u(parent: DetectedMediaItem, m3uText: String): List<DetectedMediaItem> {
    val base = runCatching { URI(parent.url) }.getOrNull()
    val lines = m3uText.lines()
    val items = mutableListOf<DetectedMediaItem>()
    val seen = HashSet<String>()

    var pendingTitle: String? = null
    var pendingDuration: Long? = null

    for (raw in lines) {
      val line = raw.trim()
      if (line.isEmpty()) continue
      if (line.startsWith("#EXTINF:", ignoreCase = true)) {
        val meta = line.removePrefix("#EXTINF:")
        pendingDuration = meta.substringBefore(',').trim().toDoubleOrNull()?.roundToLong()?.takeIf { it > 0L }
        pendingTitle = meta.substringAfter(',', "").trim().takeIf { it.isNotBlank() }
        continue
      }
      if (line.startsWith("#")) continue

      val resolved =
        if (base != null) runCatching { base.resolve(line).toString() }.getOrNull() else line
      if (resolved.isNullOrBlank() ||
        !resolved.startsWith("http", ignoreCase = true) ||
        MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(resolved, parent.sourcePageUrl)
      ) {
        pendingTitle = null
        pendingDuration = null
        continue
      }
      if (!seen.add(resolved)) {
        pendingTitle = null
        pendingDuration = null
        continue
      }

      val classified =
        MediaSniffer.classifyUrl(resolved, parent.sourcePageUrl, pendingTitle ?: parent.title)
          ?: DetectedMediaItem(
            url = resolved,
            title = pendingTitle ?: "Playlist Media",
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            sourcePageUrl = parent.sourcePageUrl,
          )

      items.add(
        classified.copy(
          title = pendingTitle ?: classified.title,
          durationSeconds = pendingDuration ?: classified.durationSeconds,
          parentPlaylistUrl = parent.url,
        )
      )
      pendingTitle = null
      pendingDuration = null
    }

    return items
  }

  fun parsePlsPlaylist(parent: DetectedMediaItem, plsText: String): List<DetectedMediaItem> {
    val base = runCatching { URI(parent.url) }.getOrNull()
    val files = LinkedHashMap<String, String>()
    val titles = HashMap<String, String>()
    val lengths = HashMap<String, Long>()

    plsText.lineSequence().forEach { raw ->
      val line = raw.trim()
      val eq = line.indexOf('=')
      if (eq <= 0) return@forEach
      val key = line.substring(0, eq).trim()
      val value = line.substring(eq + 1).trim()
      when {
        key.startsWith("File", ignoreCase = true) -> files[key.drop(4)] = value
        key.startsWith("Title", ignoreCase = true) -> titles[key.drop(5)] = value
        key.startsWith("Length", ignoreCase = true) -> {
          value.toLongOrNull()?.takeIf { it > 0L }?.let { lengths[key.drop(6)] = it }
        }
      }
    }

    return files.entries.mapNotNull { (indexKey, rawUrl) ->
      val resolved =
        if (base != null) runCatching { base.resolve(rawUrl).toString() }.getOrNull() else rawUrl
      if (resolved.isNullOrBlank() ||
        !resolved.startsWith("http", ignoreCase = true) ||
        MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(resolved, parent.sourcePageUrl)
      ) {
        return@mapNotNull null
      }
      val entryTitle = titles[indexKey]?.takeIf { it.isNotBlank() } ?: parent.title
      val classified =
        MediaSniffer.classifyUrl(resolved, parent.sourcePageUrl, entryTitle)
          ?: DetectedMediaItem(
            url = resolved,
            title = entryTitle,
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            sourcePageUrl = parent.sourcePageUrl,
          )
      classified.copy(
        title = entryTitle,
        durationSeconds = lengths[indexKey] ?: classified.durationSeconds,
        parentPlaylistUrl = parent.url,
      )
    }
  }

  fun parseXspfPlaylist(parent: DetectedMediaItem, xspfText: String): List<DetectedMediaItem> {
    val base = runCatching { URI(parent.url) }.getOrNull()
    val trackRegex = Regex("""<track\b[^>]*>(.*?)</track>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val locRegex = Regex("""<location>([^<]+)</location>""", RegexOption.IGNORE_CASE)
    val titleRegex = Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE)
    val durRegex = Regex("""<duration>(\d+)</duration>""", RegexOption.IGNORE_CASE)

    return trackRegex.findAll(xspfText).mapNotNull { match ->
      val body = match.groupValues[1]
      val rawLoc = locRegex.find(body)?.groupValues?.getOrNull(1)?.trim() ?: return@mapNotNull null
      val resolved =
        if (base != null) runCatching { base.resolve(rawLoc).toString() }.getOrNull() else rawLoc
      if (resolved.isNullOrBlank() ||
        !resolved.startsWith("http", ignoreCase = true) ||
        MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(resolved, parent.sourcePageUrl)
      ) {
        return@mapNotNull null
      }
      val title = titleRegex.find(body)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: parent.title
      val durSec = durRegex.find(body)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { it / 1000L }?.takeIf { it > 0L }
      val classified =
        MediaSniffer.classifyUrl(resolved, parent.sourcePageUrl, title)
          ?: DetectedMediaItem(
            url = resolved,
            title = title,
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            sourcePageUrl = parent.sourcePageUrl,
          )
      classified.copy(
        title = title,
        durationSeconds = durSec ?: classified.durationSeconds,
        parentPlaylistUrl = parent.url,
      )
    }.toList()
  }

  fun extractMediaLinksFromText(
    baseUrl: String,
    pageTitle: String,
    rawText: String,
  ): List<DetectedMediaItem> {
    val unescaped =
      rawText
        .replace("\\/", "/")
        .replace("\\u002F", "/")
        .replace("\\u002f", "/")
        .replace("\\u0026", "&")
        .replace("&amp;", "&")

    val base = runCatching { URI(baseUrl) }.getOrNull()
    val urlRegex =
      Regex(
        """((?:https?:)?//[^\s"'<>\\]+(?:\.(?:mp4|webm|mkv|mov|m4v|m3u8|mpd|m3u|pls|xspf|mp3|m4a)|videoplayback\?[^"'\s<>\\]+|googlevideo\.com\/videoplayback[^"'\s<>\\]*)(?:\?[^\s"'<>\\]*)?)""",
        RegexOption.IGNORE_CASE,
      )
    val attrOrJsonRegex =
      Regex(
        """(?:<(?:video|source)[^>]+?\bsrc\s*=\s*["']([^"']+)["']|"(?:contentUrl|video_url|mp4_url|streamUrl|file|src)"\s*:\s*"([^"]+)")""",
        RegexOption.IGNORE_CASE,
      )

    val found = LinkedHashMap<String, DetectedMediaItem>()

    fun recordCandidate(raw: String) {
      val normalized =
        when {
          raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
          raw.startsWith("//") && base != null -> "${base.scheme ?: "https"}:$raw"
          base != null -> runCatching { base.resolve(raw).toString() }.getOrNull() ?: raw
          else -> raw
        }
      val item = MediaSniffer.classifyUrl(normalized, baseUrl, pageTitle)
      if (item != null && !found.containsKey(item.url)) {
        found[item.url] = item.copy(parentPlaylistUrl = baseUrl)
      }
    }

    urlRegex.findAll(unescaped).forEach { match ->
      recordCandidate(match.groupValues[1])
    }
    attrOrJsonRegex.findAll(unescaped).forEach { match ->
      val raw = match.groupValues[1].ifBlank { match.groupValues[2] }
      if (raw.isNotBlank()) recordCandidate(raw)
    }

    return found.values.sortedWith(
      compareBy<DetectedMediaItem> {
        when (it.kind) {
          MediaKind.VIDEO -> 0
          MediaKind.AUDIO -> 1
          MediaKind.STREAM_HLS -> 2
          MediaKind.STREAM_DASH -> 3
          MediaKind.PLAYLIST -> 4
        }
      }
    )
  }
}
