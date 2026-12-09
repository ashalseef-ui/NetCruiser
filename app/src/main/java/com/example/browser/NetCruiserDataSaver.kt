package com.example.browser

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

object NetCruiserDataSaver {

  private val imageExtensions = setOf("png", "jpg", "jpeg", "webp", "gif", "avif", "bmp", "ico", "cur")
  private val fontExtensions = setOf("woff", "woff2", "ttf", "otf", "eot")
  private val bloatExtensions = setOf("map")

  const val ESTIMATED_IMAGE_BYTES = 125_000L // ~125 KB per image
  const val ESTIMATED_FONT_BYTES = 55_000L   // ~55 KB per webfont
  const val ESTIMATED_PREFETCH_BYTES = 180_000L // ~180 KB speculative prefetch saved
  const val ESTIMATED_BLOAT_BYTES = 95_000L // ~95 KB source maps / non-essential assets

  private val TRANSPARENT_GIF_BYTES = byteArrayOf(
    0x47.toByte(), 0x49.toByte(), 0x46.toByte(), 0x38.toByte(), 0x39.toByte(), 0x61.toByte(), 0x01.toByte(), 0x00.toByte(), 0x01.toByte(), 0x00.toByte(),
    0x80.toByte(), 0x00.toByte(), 0x00.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x21.toByte(),
    0xf9.toByte(), 0x04.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x2c.toByte(), 0x00.toByte(), 0x00.toByte(),
    0x00.toByte(), 0x00.toByte(), 0x01.toByte(), 0x00.toByte(), 0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x02.toByte(), 0x02.toByte(), 0x44.toByte(),
    0x01.toByte(), 0x00.toByte(), 0x3b.toByte()
  )

  fun isImageRequest(uri: Uri?, headers: Map<String, String> = emptyMap()): Boolean {
    uri ?: return false
    val cleanPath = uri.toString().substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    if (ext in imageExtensions) return true
    if (ext == "svg") return false
    val acceptHeader = headers.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty().lowercase(Locale.US)
    return acceptHeader.contains("image/")
  }

  fun shouldBlockForDataSaver(uri: Uri?, headers: Map<String, String> = emptyMap()): Pair<Boolean, Long> {
    uri ?: return false to 0L
    val purposeHeader =
      headers.entries.firstOrNull {
        it.key.equals("Purpose", true) ||
          it.key.equals("Sec-Purpose", true) ||
          it.key.equals("X-Purpose", true)
      }?.value.orEmpty().lowercase(Locale.US)
    if (purposeHeader.contains("prefetch") || purposeHeader.contains("prerender") || purposeHeader.contains("preview")) {
      return true to ESTIMATED_PREFETCH_BYTES
    }

    val cleanPath = uri.toString().substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    val acceptHeader = headers.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty().lowercase(Locale.US)

    if (ext in bloatExtensions) {
      return true to ESTIMATED_BLOAT_BYTES
    }
    if (ext == "svg") {
      return false to 0L
    }

    val isImage = ext in imageExtensions || acceptHeader.contains("image/")
    val isFont = ext in fontExtensions || acceptHeader.contains("font/")

    if (isImage) {
      return true to ESTIMATED_IMAGE_BYTES
    }
    if (isFont) {
      return true to ESTIMATED_FONT_BYTES
    }
    return false to 0L
  }

  /**
   * Halts silent auto-buffering (`preload="none"`, removes `autoplay`, removes prefetch link tags)
   * on active HTML pages when Data Saver Mode is enabled.
   */
  val liteMediaControlScript: String =
    """
    (function() {
      try {
        document.querySelectorAll('link[rel*="prefetch" i], link[rel*="prerender" i]').forEach(function(el) {
          el.remove();
        });
        document.querySelectorAll('video, audio').forEach(function(m) {
          if (m.paused) {
            m.preload = 'none';
            m.removeAttribute('autoplay');
            m.autoplay = false;
          }
        });
      } catch (e) {}
    })();
    """.trimIndent()

  fun emptySaverResponse(isImage: Boolean = false): WebResourceResponse =
    if (isImage) {
      WebResourceResponse(
        "image/gif",
        "utf-8",
        200,
        "OK",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(TRANSPARENT_GIF_BYTES),
      )
    } else {
      WebResourceResponse(
        "text/plain",
        "utf-8",
        404,
        "Skipped by NetCruiser Data Saver",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
      )
    }
}
