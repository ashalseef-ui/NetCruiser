package com.example.media

import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.net.toUri
import java.io.File
import java.net.URLDecoder
import java.util.Locale

/** MIME lookup tables, RFC 5987 Content-Disposition parsing, filename sanitization, and collision handling. */
internal object DownloadFileNaming {
  private val EXT_TO_MIME =
    mapOf(
      "pdf" to "application/pdf",
      "zip" to "application/zip",
      "7z" to "application/x-7z-compressed",
      "rar" to "application/vnd.rar",
      "tar" to "application/x-tar",
      "gz" to "application/gzip",
      "apk" to "application/vnd.android.package-archive",
      "doc" to "application/msword",
      "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "xls" to "application/vnd.ms-excel",
      "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      "ppt" to "application/vnd.ms-powerpoint",
      "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      "csv" to "text/csv",
      "txt" to "text/plain",
      "json" to "application/json",
      "xml" to "application/xml",
      "epub" to "application/epub+zip",
      "png" to "image/png",
      "jpg" to "image/jpeg",
      "jpeg" to "image/jpeg",
      "webp" to "image/webp",
      "gif" to "image/gif",
      "svg" to "image/svg+xml",
      "avif" to "image/avif",
      "mp4" to "video/mp4",
      "webm" to "video/webm",
      "mkv" to "video/x-matroska",
      "mov" to "video/quicktime",
      "avi" to "video/x-msvideo",
      "mp3" to "audio/mpeg",
      "m4a" to "audio/mp4",
      "aac" to "audio/aac",
      "ogg" to "audio/ogg",
      "opus" to "audio/opus",
      "flac" to "audio/flac",
      "wav" to "audio/wav",
      "conf" to "text/plain",
    )

  private val MIME_TO_EXT =
    EXT_TO_MIME.entries.associate { (ext, mime) -> mime to ext } +
      mapOf(
        "application/x-mpegurl" to "m3u8",
        "application/dash+xml" to "mpd",
        "text/html" to "html",
        "application/octet-stream" to "bin",
      )

  fun normalizeMimeType(rawMime: String?): String =
    rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()

  fun resolveMimeType(fileName: String, rawMimeType: String?): String {
    val clean = normalizeMimeType(rawMimeType)
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    if (clean.isNotBlank() && clean != "application/octet-stream" && clean != "binary/octet-stream") {
      return clean
    }
    if (ext.isNotBlank()) {
      EXT_TO_MIME[ext]?.let { return it }
      MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
    }
    return "application/octet-stream"
  }

  fun parseDispositionFileName(contentDisposition: String?): String? {
    if (contentDisposition.isNullOrBlank()) return null
    val extMatch =
      Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;\r\n]+)""")
        .find(contentDisposition)
        ?.groupValues
        ?.getOrNull(1)
    if (!extMatch.isNullOrBlank()) {
      val decoded =
        runCatching { URLDecoder.decode(extMatch.trim('"', '\'', ' '), "UTF-8") }.getOrNull()
      if (!decoded.isNullOrBlank()) return decoded
    }
    val plainMatch =
      Regex("""filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE)
        .find(contentDisposition)
    val raw =
      plainMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: plainMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
    return raw?.trim('"', '\'', ' ')
  }

  fun ensureFileExtension(name: String, mimeType: String?, isAdaptiveStream: Boolean): String {
    val trimmed = name.trim()
    if (isAdaptiveStream) {
      val base = if (trimmed.contains('.')) trimmed.substringBeforeLast('.') else trimmed
      return "${base.ifBlank { "NetCruiser_video" }}.mp4"
    }
    if (trimmed.contains('.') && trimmed.substringAfterLast('.').length in 1..8) {
      return trimmed
    }
    val cleanMime = normalizeMimeType(mimeType)
    val ext =
      MIME_TO_EXT[cleanMime]
        ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)
        ?: "bin"
    return "${trimmed.ifBlank { "NetCruiser_file" }}.$ext"
  }

  fun guessDownloadFileName(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
    isAdaptiveStream: Boolean,
  ): String {
    if (isAdaptiveStream) return "NetCruiser_video_${System.currentTimeMillis() % 100_000}.mp4"
    val fromDisp = parseDispositionFileName(contentDisposition)
    if (!fromDisp.isNullOrBlank()) {
      return ensureFileExtension(fromDisp, mimeType, isAdaptiveStream = false)
    }
    val cleanMime = normalizeMimeType(mimeType).ifBlank { "application/octet-stream" }
    val urlGuessed =
      runCatching { URLUtil.guessFileName(url, contentDisposition, cleanMime) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() && !it.startsWith("downloadfile", ignoreCase = true) }
    if (!urlGuessed.isNullOrBlank()) {
      return ensureFileExtension(urlGuessed, cleanMime, isAdaptiveStream = false)
    }
    val lastSegment =
      runCatching { url.toUri().lastPathSegment }
        .getOrNull()
        ?.takeIf { it.isNotBlank() && it != "/" }
    val base = lastSegment ?: "NetCruiser_file_${System.currentTimeMillis() % 100_000}"
    return ensureFileExtension(base, cleanMime, isAdaptiveStream = false)
  }

  fun sanitizeFileNamePreservingExtension(raw: String): String {
    val cleaned =
      raw.trim()
        .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim('.', ' ')
    if (cleaned.isBlank()) return "NetCruiser_download.bin"
    val dotIdx = cleaned.lastIndexOf('.')
    if (dotIdx <= 0 || dotIdx == cleaned.lastIndex) {
      return cleaned.take(80)
    }
    val ext = cleaned.substring(dotIdx + 1).take(10)
    val maxBase = (80 - ext.length - 1).coerceAtLeast(16)
    val base = cleaned.substring(0, dotIdx).take(maxBase).trim('.', ' ')
    return "${base.ifBlank { "NetCruiser_file" }}.$ext"
  }

  fun uniqueTargetFile(dir: File, name: String): File {
    var candidate = File(dir, name)
    if (!candidate.exists() && !SegmentedDownloader.segMetaFileFor(candidate).exists()) {
      return candidate
    }
    val dotIdx = name.lastIndexOf('.')
    val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
    val ext = if (dotIdx > 0) name.substring(dotIdx + 1) else ""
    var counter = 1
    while (candidate.exists() || SegmentedDownloader.segMetaFileFor(candidate).exists()) {
      val suffix = if (ext.isNotEmpty()) "_$counter.$ext" else "_$counter"
      candidate = File(dir, "$base$suffix")
      counter++
    }
    return candidate
  }
}
