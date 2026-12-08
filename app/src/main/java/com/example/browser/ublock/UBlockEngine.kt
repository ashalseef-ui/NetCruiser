package com.example.browser.ublock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Unified uBlock Origin content-filtering, scriptlet, and surrogate engine for NetCruiser.
 * Enabled on startup by default, parsing standard ABP/uBO filter lists (`assets/ublock/ublock_core_filters.txt`
 * plus optional user custom rules) into an immutable indexed rule set.
 */
object UBlockEngine {

  const val ESTIMATED_BYTES_PER_BLOCKED_REQUEST = 52_000L
  private const val ASSET_PATH = "ublock/ublock_core_filters.txt"

  data class BlockDecision(
    val blocked: Boolean,
    val rule: String? = null,
    val redirectHint: String? = null,
  )

  data class EngineStats(
    val totalRules: Int,
    val networkRules: Int,
    val cosmeticRules: Int,
    val scriptletRules: Int,
    val customRules: Int,
  )

  private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val lock = Any()

  @Volatile private var builtinFilterLines: List<String> = emptyList()
  @Volatile private var customFilterLines: List<String> = emptyList()
  @Volatile private var compiledRuleSet: CompiledUBlockRuleSet? = null

  fun warmUpAsync(context: Context) {
    initScope.launch {
      initialize(context.applicationContext)
    }
  }

  fun initialize(context: Context) {
    if (builtinFilterLines.isNotEmpty() && compiledRuleSet != null) return
    synchronized(lock) {
      if (builtinFilterLines.isNotEmpty() && compiledRuleSet != null) return
      val loaded =
        runCatching {
          context.assets.open(ASSET_PATH).bufferedReader().useLines { lines -> lines.toList() }
        }.getOrElse { loadFallbackLines() }
      builtinFilterLines = loaded
      compiledRuleSet = CompiledUBlockRuleSet.compile(loaded.asSequence(), customFilterLines.asSequence())
    }
  }

  fun updateCustomRules(rawCustomRules: String) {
    val parsedLines = rawCustomRules.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    synchronized(lock) {
      customFilterLines = parsedLines
      val base = ensureBuiltinLinesLoadedLocked()
      compiledRuleSet = CompiledUBlockRuleSet.compile(base.asSequence(), parsedLines.asSequence())
    }
  }

  fun getStats(): EngineStats {
    val rules = getOrCompileRuleSet()
    return EngineStats(
      totalRules = rules.totalRuleCount,
      networkRules = rules.networkRuleCount,
      cosmeticRules = rules.cosmeticRuleCount,
      scriptletRules = rules.scriptletRuleCount,
      customRules = rules.customRuleCount,
    )
  }

  fun shouldBlock(uri: Uri?, pageUrl: String = "", enabled: Boolean = true): Boolean =
    shouldBlockRequest(uri = uri, pageUrl = pageUrl, isMainFrame = false, enabled = enabled).blocked

  fun shouldBlockRequest(
    uri: Uri?,
    pageUrl: String = "",
    isMainFrame: Boolean = false,
    headers: Map<String, String> = emptyMap(),
    enabled: Boolean = true,
  ): BlockDecision {
    if (!enabled || uri == null) return BlockDecision(blocked = false)
    val scheme = uri.scheme?.lowercase(Locale.US) ?: return BlockDecision(blocked = false)
    if (scheme != "http" && scheme != "https") return BlockDecision(blocked = false)

    val requestHost = UBlockFilterParser.normalizeHost(uri.host)
    if (requestHost.isEmpty()) return BlockDecision(blocked = false)

    val pageHost = extractHost(pageUrl)
    val rules = getOrCompileRuleSet()

    // Respect @@||site^$document site-level exceptions
    if (pageHost.isNotEmpty() && rules.isDocumentException(pageHost, pageUrl)) {
      return BlockDecision(blocked = false)
    }

    val resourceType = inferResourceType(uri, isMainFrame, headers)
    val result =
      rules.evaluateNetwork(
        fullUrl = uri.toString(),
        requestHost = requestHost,
        pageHost = pageHost,
        resourceType = resourceType,
      )
    return BlockDecision(
      blocked = result.blocked,
      rule = result.matchedRule,
      redirectHint = result.redirectHint,
    )
  }

  fun isNavigationAdBlocked(
    uri: Uri?,
    pageUrl: String = "",
    isMainFrame: Boolean = true,
    enabled: Boolean = true,
  ): Boolean {
    if (!enabled || uri == null) return false
    val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
    if (scheme != "http" && scheme != "https") return false

    val requestHost = UBlockFilterParser.normalizeHost(uri.host)
    if (requestHost.isEmpty()) return false
    val pageHost = extractHost(pageUrl)
    val rules = getOrCompileRuleSet()

    if (pageHost.isNotEmpty() && rules.isDocumentException(pageHost, pageUrl)) {
      return false
    }

    val resourceType = if (isMainFrame) UBlockResourceType.DOCUMENT else UBlockResourceType.POPUP
    val match =
      rules.evaluateNetwork(
        fullUrl = uri.toString(),
        requestHost = requestHost,
        pageHost = pageHost,
        resourceType = resourceType,
      )
    if (match.blocked) return true
    if (!isMainFrame) {
      return shouldBlockRequest(uri = uri, pageUrl = pageUrl, isMainFrame = false, enabled = true).blocked
    }
    return false
  }

  fun stripTrackingParams(url: String, enabled: Boolean = true): String {
    if (!enabled) return url
    return getOrCompileRuleSet().stripTrackingQueryParams(url)
  }

  fun blockedResponseForRequest(
    uri: Uri?,
    headers: Map<String, String> = emptyMap(),
    redirectHint: String? = null,
  ): WebResourceResponse {
    val hint = redirectHint?.lowercase(Locale.US).orEmpty()
    if (hint.isNotEmpty()) {
      when {
        hint.endsWith(".js") || hint.contains("noopjs") -> return UBlockScriptlets.jsResponse()
        hint.endsWith(".gif") || hint.endsWith(".png") -> return UBlockScriptlets.gifResponse()
        hint.endsWith(".css") || hint.contains("noopcss") -> return UBlockScriptlets.cssResponse()
        hint.contains("vast") -> return UBlockScriptlets.vastResponse()
        hint.endsWith(".html") -> return UBlockScriptlets.htmlResponse()
      }
    }

    val rawUrl = uri?.toString().orEmpty()
    val cleanPath = rawUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    val accept =
      headers.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value.orEmpty()
        .lowercase(Locale.US)
    val secFetchDest =
      headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
        .orEmpty()
        .lowercase(Locale.US)

    return when {
      ext == "js" ||
        ext == "mjs" ||
        secFetchDest == "script" ||
        accept.contains("javascript") ||
        SCRIPT_URL_HINT_REGEX.containsMatchIn(rawUrl) -> UBlockScriptlets.jsResponse()

      ext in IMAGE_EXTENSIONS || secFetchDest == "image" || accept.contains("image/") ->
        UBlockScriptlets.gifResponse()

      ext == "css" || secFetchDest == "style" || accept.contains("text/css") ->
        UBlockScriptlets.cssResponse()

      rawUrl.contains("vast", ignoreCase = true) ||
        rawUrl.contains("vpaid", ignoreCase = true) ||
        accept.contains("application/xml") ||
        accept.contains("text/xml") -> UBlockScriptlets.vastResponse()

      ext == "json" ||
        accept.contains("application/json") ||
        JSON_URL_HINT_REGEX.containsMatchIn(rawUrl) -> UBlockScriptlets.jsonResponse()

      secFetchDest == "iframe" || accept.contains("text/html") -> UBlockScriptlets.htmlResponse()

      else -> UBlockScriptlets.emptyTextResponse()
    }
  }

  fun documentStartScript(
    enabled: Boolean = true,
    pageUrl: String = "",
    pausedHosts: Set<String> = emptySet(),
  ): String? {
    if (!enabled) return null
    val host = extractHost(pageUrl)
    val rules = getOrCompileRuleSet()
    if (host.isNotEmpty() && rules.isDocumentException(host, pageUrl)) return null
    return UBlockScriptlets.buildDocumentStartScript(
      genericCosmeticSelectors = rules.genericCosmeticSelectorsSnapshot(),
      domainCosmeticRules = rules.domainCosmeticRulesSnapshot(),
      cosmeticExceptions = rules.cosmeticExceptionsSnapshot(),
      scriptlets = rules.allActiveScriptletRulesSnapshot(),
      scriptletExceptions = rules.scriptletExceptionRulesSnapshot(),
      documentExceptionHosts = rules.documentExceptionHostsSnapshot(),
      trackingParamKeys = rules.trackingParamKeys(),
      pausedHosts = pausedHosts,
    )
  }

  fun cosmeticFilterScript(
    enabled: Boolean = true,
    pageUrl: String = "",
    pausedHosts: Set<String> = emptySet(),
  ): String? {
    if (!enabled) return null
    val host = extractHost(pageUrl)
    if (host.isNotEmpty() && pausedHosts.any { ph ->
        val clean = UBlockFilterParser.normalizeHost(ph)
        clean.isNotEmpty() && (host == clean || host.endsWith(".$clean"))
      }
    ) {
      return null
    }
    val rules = getOrCompileRuleSet()
    if (host.isNotEmpty() && rules.isDocumentException(host, pageUrl)) return null
    return UBlockScriptlets.buildCosmeticFallbackScript(rules.effectiveCosmeticSelectorsForHost(host))
  }

  private fun getOrCompileRuleSet(): CompiledUBlockRuleSet {
    compiledRuleSet?.let { return it }
    synchronized(lock) {
      compiledRuleSet?.let { return it }
      val base = ensureBuiltinLinesLoadedLocked()
      val compiled = CompiledUBlockRuleSet.compile(base.asSequence(), customFilterLines.asSequence())
      compiledRuleSet = compiled
      return compiled
    }
  }

  private fun ensureBuiltinLinesLoadedLocked(): List<String> {
    if (builtinFilterLines.isNotEmpty()) return builtinFilterLines
    val loaded = loadFallbackLines()
    builtinFilterLines = loaded
    return loaded
  }

  private fun loadFallbackLines(): List<String> {
    val candidates = listOf(
      File("app/src/main/assets/$ASSET_PATH"),
      File("src/main/assets/$ASSET_PATH"),
    )
    for (file in candidates) {
      if (file.isFile) {
        return runCatching { file.readLines() }.getOrDefault(emptyList())
      }
    }
    return EMBEDDED_BOOTSTRAP_RULES
  }

  private fun extractHost(url: String): String {
    if (url.isBlank()) return ""
    return runCatching { UBlockFilterParser.normalizeHost(Uri.parse(url).host) }.getOrDefault("")
  }

  private fun inferResourceType(
    uri: Uri,
    isMainFrame: Boolean,
    headers: Map<String, String>,
  ): UBlockResourceType {
    if (isMainFrame) return UBlockResourceType.DOCUMENT
    val secFetchDest =
      headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
        .orEmpty()
        .lowercase(Locale.US)
    when (secFetchDest) {
      "script" -> return UBlockResourceType.SCRIPT
      "image" -> return UBlockResourceType.IMAGE
      "style" -> return UBlockResourceType.STYLESHEET
      "iframe", "frame" -> return UBlockResourceType.SUBDOCUMENT
      "font" -> return UBlockResourceType.FONT
      "video", "audio" -> return UBlockResourceType.MEDIA
      "empty" -> return UBlockResourceType.XHR
    }
    val rawUrl = uri.toString()
    val cleanPath = rawUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = cleanPath.substringAfterLast('.', "")
    return when {
      ext == "js" || ext == "mjs" || SCRIPT_URL_HINT_REGEX.containsMatchIn(rawUrl) -> UBlockResourceType.SCRIPT
      ext in IMAGE_EXTENSIONS -> UBlockResourceType.IMAGE
      ext == "css" -> UBlockResourceType.STYLESHEET
      ext in setOf("woff", "woff2", "ttf", "otf", "eot") -> UBlockResourceType.FONT
      ext in setOf("mp4", "webm", "m3u8", "mpd") -> UBlockResourceType.MEDIA
      ext == "json" || JSON_URL_HINT_REGEX.containsMatchIn(rawUrl) -> UBlockResourceType.XHR
      else -> UBlockResourceType.OTHER
    }
  }

  private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif")

  private val SCRIPT_URL_HINT_REGEX =
    Regex(
      """(?:adsbygoogle|gpt\.js|pubads|ima3|prebid|fbevents|gtag/js|analytics\.js|gtm\.js|bat\.js|hotjar|clarity|outbrain|taboola|criteo|mgid)""",
      RegexOption.IGNORE_CASE,
    )

  private val JSON_URL_HINT_REGEX =
    Regex(
      """(?:ad_break|get_midroll|player/ad|openrtb|prebid|bidder|hbopenbid|/ads\?|\.json(?:$|[?#]))""",
      RegexOption.IGNORE_CASE,
    )

  private val EMBEDDED_BOOTSTRAP_RULES =
    listOf(
      "||doubleclick.net^",
      "||googlesyndication.com^",
      "||googleadservices.com^",
      "||google-analytics.com^",
      "||analytics.tiktok.com^",
      "||popads.net^",
      "||cookiebot.com^",
      "||youtube.com/youtubei/v1/player/ad_break\$important",
      "||googlevideo.com/videoplayback*&adformat=\$important",
      "##ins.adsbygoogle",
      "##+js(set, canRunAds, true)",
      "##+js(nowoif)",
    )
}
