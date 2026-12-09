package com.example.browser

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Caches website favicons in app `cacheDir/favicons` by normalized host so pinned Start Page
 * sites render crisp cached site icons and automatically wipe on Exit & Erase.
 */
object FaviconCache {

  private const val CACHE_DIR_NAME = "favicons"
  private const val MAX_ICON_PX = 96

  private val indexedHosts = ConcurrentHashMap.newKeySet<String>()
  private val warmupStarted = AtomicBoolean(false)
  private val _cacheVersion = MutableStateFlow(0)
  val cacheVersion: StateFlow<Int> = _cacheVersion.asStateFlow()

  @Volatile var isIndexWarmed: Boolean = false
    private set

  fun warmUpIndexAsync(context: Context, scope: CoroutineScope) {
    if (!warmupStarted.compareAndSet(false, true)) return
    val appCtx = context.applicationContext
    scope.launch(Dispatchers.IO) {
      val dir = File(appCtx.cacheDir, CACHE_DIR_NAME)
      if (dir.exists() && dir.isDirectory) {
        dir.listFiles()?.forEach { file ->
          if (file.isFile && file.name.endsWith(".png") && file.length() > 0L) {
            indexedHosts.add(file.name.removeSuffix(".png"))
          }
        }
      }
      isIndexWarmed = true
      _cacheVersion.value = _cacheVersion.value + 1
    }
  }

  fun clearMemoryIndex() {
    indexedHosts.clear()
    isIndexWarmed = false
    warmupStarted.set(false)
    _cacheVersion.value = _cacheVersion.value + 1
  }

  fun cachedFaviconFile(context: Context, urlOrHost: String?): File? {
    val host = WebViewTabPool.normalizeHostKey(urlOrHost)
    if (host.isBlank()) return null
    val key = sanitizeHost(host)
    if (indexedHosts.contains(key)) {
      return fileForSanitizedKey(context, key)
    }
    if (isIndexWarmed) return null
    if (Looper.myLooper() == Looper.getMainLooper()) {
      // Avoid synchronous disk stat() on main thread prior to post-first-frame warm-up.
      return null
    }
    val file = fileForSanitizedKey(context, key)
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
    val sanitized = sanitizeHost(host)
    val target = File(dir, "$sanitized.png")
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
      indexedHosts.add(sanitized)
      _cacheVersion.value = _cacheVersion.value + 1
      target
    }.getOrNull()
  }

  private fun fileForSanitizedKey(context: Context, sanitizedHost: String): File =
    File(File(context.cacheDir, CACHE_DIR_NAME), "$sanitizedHost.png")

  private fun sanitizeHost(host: String): String =
    host.lowercase().replace(Regex("[^a-z0-9._-]"), "_")
}
