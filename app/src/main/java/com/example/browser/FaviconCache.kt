package com.example.browser

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Caches website favicons in app `cacheDir/favicons` by normalized host so pinned Start Page
 * sites render crisp cached site icons and automatically wipe on Exit & Erase.
 */
object FaviconCache {

  private const val CACHE_DIR_NAME = "favicons"
  private const val MAX_ICON_PX = 96

  fun cachedFaviconFile(context: Context, urlOrHost: String?): File? {
    val host = WebViewTabPool.normalizeHostKey(urlOrHost)
    if (host.isBlank()) return null
    val file = fileForHost(context, host)
    return if (file.exists() && file.length() > 0L) file else null
  }

  fun fallbackFaviconUrl(url: String?): String? {
    val host = WebViewTabPool.normalizeHostKey(url)
    if (host.isBlank()) return null
    return "https://$host/favicon.ico"
  }

  fun saveFaviconAsync(
    context: Context,
    scope: CoroutineScope,
    url: String?,
    bitmap: Bitmap?,
  ) {
    if (bitmap == null || bitmap.isRecycled) return
    val host = WebViewTabPool.normalizeHostKey(url)
    if (host.isBlank()) return
    val appCtx = context.applicationContext
    val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
    scope.launch(Dispatchers.IO) {
      saveBitmapToDisk(appCtx, host, copy)
    }
  }

  internal fun saveBitmapToDisk(context: Context, host: String, bitmap: Bitmap): File? {
    val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
    val target = File(dir, "${sanitizeHost(host)}.png")
    val scaled =
      if (bitmap.width > MAX_ICON_PX || bitmap.height > MAX_ICON_PX) {
        Bitmap.createScaledBitmap(bitmap, MAX_ICON_PX, MAX_ICON_PX, true)
      } else {
        bitmap
      }
    return runCatching {
      FileOutputStream(target).use { out ->
        scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
      }
      target
    }.getOrNull()
  }

  private fun fileForHost(context: Context, host: String): File =
    File(File(context.cacheDir, CACHE_DIR_NAME), "${sanitizeHost(host)}.png")

  private fun sanitizeHost(host: String): String =
    host.lowercase().replace(Regex("[^a-z0-9._-]"), "_")
}
