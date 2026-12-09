package com.example.media

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.IntentCompat
import androidx.media3.common.MimeTypes
import com.example.browser.MediaSniffer
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.util.Locale

/** Pure helpers for classifying inbound/outbound external media intents and subtitle formats. */
object ExternalMediaSupport {

  private val videoExtSet = setOf("mp4", "mkv", "webm", "mov", "m4v", "3gp", "avi", "flv", "ts", "hevc", "h265")
  private val audioExtSet = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "weba", "ac3", "ec3", "eac3", "dts", "dtshd", "thd", "mka")

  fun classifyExternalIntentMedia(
    intent: Intent?,
    resolveMimeType: (Uri) -> String?,
    resolveDisplayName: (Uri) -> String?,
  ): DetectedMediaItem? {
    if (intent == null) return null
    val action = intent.action ?: return null

    val uri: Uri? =
      when (action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
      }

    if (uri != null) {
      val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
      val declaredMime = intent.type?.lowercase(Locale.US)?.takeIf { it != "*/*" && it.isNotBlank() }
      val contentMime = runCatching { resolveMimeType(uri)?.lowercase(Locale.US) }.getOrNull()
      val effectiveMime = declaredMime ?: contentMime.orEmpty()
      val uriString = uri.toString()
      val ext = (uri.lastPathSegment ?: uriString).substringBefore('?').substringAfterLast('.', "").lowercase(Locale.US)

      // For generic web links (http/https) without explicit media MIME, let the browser tab open normally
      // unless it's a direct downloadable/streamable media URL.
      if (scheme == "http" || scheme == "https") {
        val isExplicitMediaMime =
          effectiveMime.startsWith("video/") ||
            effectiveMime.startsWith("audio/") ||
            effectiveMime == "application/x-mpegurl" ||
            effectiveMime == "application/vnd.apple.mpegurl" ||
            effectiveMime == "application/dash+xml"
        val sniffed = MediaSniffer.classifyUrl(uriString, "External App", intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty())
        if (!isExplicitMediaMime && (sniffed == null || sniffed.kind == MediaKind.PLAYLIST)) {
          return null
        }
        val resolvedTitle =
          intent.getStringExtra(Intent.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: sniffed?.title
            ?: uri.lastPathSegment?.substringBefore('?')?.takeIf { it.isNotBlank() }
            ?: "External Stream"
        val kind =
          when {
            effectiveMime.contains("mpegurl") || ext == "m3u8" -> MediaKind.STREAM_HLS
            effectiveMime.contains("dash+xml") || ext == "mpd" -> MediaKind.STREAM_DASH
            effectiveMime.startsWith("audio/") || ext in audioExtSet -> MediaKind.AUDIO
            else -> sniffed?.kind ?: MediaKind.VIDEO
          }
        val mime =
          when (kind) {
            MediaKind.STREAM_HLS -> MimeTypes.APPLICATION_M3U8
            MediaKind.STREAM_DASH -> MimeTypes.APPLICATION_MPD
            MediaKind.AUDIO -> effectiveMime.ifBlank { "audio/*" }
            else -> effectiveMime.ifBlank { "video/mp4" }
          }
        return DetectedMediaItem(
          url = uriString,
          title = resolvedTitle,
          kind = kind,
          mimeType = mime,
          sourcePageUrl = "External App",
        )
      }

      if (scheme == "content" || scheme == "file") {
        val isAudio =
          effectiveMime.startsWith("audio/") || (!effectiveMime.startsWith("video/") && ext in audioExtSet)
        val isVideo =
          effectiveMime.startsWith("video/") || (!isAudio && ext in videoExtSet)
        val isHls = effectiveMime.contains("mpegurl") || ext == "m3u8"
        val isDash = effectiveMime.contains("dash+xml") || ext == "mpd"
        if (!isAudio && !isVideo && !isHls && !isDash) return null

        val kind =
          when {
            isHls -> MediaKind.STREAM_HLS
            isDash -> MediaKind.STREAM_DASH
            isAudio -> MediaKind.AUDIO
            else -> MediaKind.VIDEO
          }
        val fallbackName =
          uri.lastPathSegment?.substringAfterLast('/')?.substringBefore('?')?.takeIf { it.isNotBlank() }
            ?: if (isAudio) "External Audio" else "External Video"
        val displayName =
          runCatching { resolveDisplayName(uri) }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallbackName
        val mime =
          effectiveMime.ifBlank {
            when (kind) {
              MediaKind.AUDIO -> "audio/*"
              MediaKind.STREAM_HLS -> MimeTypes.APPLICATION_M3U8
              MediaKind.STREAM_DASH -> MimeTypes.APPLICATION_MPD
              else -> "video/*"
            }
          }
        return DetectedMediaItem(
          url = uriString,
          title = displayName,
          kind = kind,
          mimeType = mime,
          sourcePageUrl = "External App",
        )
      }
    }

    if (action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
      val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
      if (sharedText.startsWith("http://", true) || sharedText.startsWith("https://", true)) {
        val sniffed = MediaSniffer.classifyUrl(sharedText, "Shared Link", "Shared Media")
        if (sniffed != null && sniffed.kind != MediaKind.PLAYLIST) {
          return sniffed.copy(sourcePageUrl = "Shared Link")
        }
      }
    }
    return null
  }

  fun resolveSubtitleMimeType(fileNameOrUri: String, contentResolverMime: String? = null): String {
    val cleanLower = fileNameOrUri.substringBefore('?').lowercase(Locale.US)
    val mimeLower = contentResolverMime?.lowercase(Locale.US).orEmpty()
    return when {
      cleanLower.endsWith(".vtt") || mimeLower == MimeTypes.TEXT_VTT || mimeLower == "text/vtt" ->
        MimeTypes.TEXT_VTT
      cleanLower.endsWith(".ass") ||
        cleanLower.endsWith(".ssa") ||
        mimeLower == MimeTypes.TEXT_SSA ||
        mimeLower == "text/x-ssa" ||
        mimeLower == "text/x-ass" ->
        MimeTypes.TEXT_SSA
      cleanLower.endsWith(".ttml") || cleanLower.endsWith(".dfxp") || mimeLower == MimeTypes.APPLICATION_TTML ->
        MimeTypes.APPLICATION_TTML
      cleanLower.endsWith(".srt") ||
        mimeLower == MimeTypes.APPLICATION_SUBRIP ||
        mimeLower == "application/x-subrip" ->
        MimeTypes.APPLICATION_SUBRIP
      else -> MimeTypes.APPLICATION_SUBRIP
    }
  }

  fun resizeModeLabel(resizeMode: Int): String =
    when (resizeMode) {
      0 -> "Fit"
      4 -> "Zoom"
      3 -> "Fill"
      1 -> "Width"
      2 -> "Height"
      else -> "Fit"
    }

  fun queryDisplayNameFromResolver(resolver: android.content.ContentResolver, uri: Uri): String? {
    return runCatching {
      resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
          if (idx >= 0) cursor.getString(idx) else null
        } else null
      }
    }.getOrNull()
  }
}
