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
 * Unified NetCruiser AdBlocker engine combining three independent, startup-enabled solutions:
 * - uBlock Origin (core filters, `$important`, `$redirect` surrogates, surgical video ad rules, `##+js` scriptlets)
 * - Ghostery (TrackerDB behavioral analytics, fingerprinting & Never-Consent CMP suppression)
 * - Adblock (EasyList display banners, native widgets, popunders & cosmetic element hiding)
 *
 * Strictly separate from Proxy and WireGuard VPN tunneling.
 */
object UBlockEngine {

  data class BlockDecision(
    val blocked: Boolean,
    val rule: String? = null,
    val redirectHint: String? = null,
    val solution: AdBlockSolution? = null,
  )

  data class EngineStats(
    val totalRules: Int,
    val networkRules: Int,
    val cosmeticRules: Int,
    val scriptletRules: Int,
    val customRules: Int,
    val ublockOriginRules: Int = 0,
    val ghosteryRules: Int = 0,
    val adblockRules: Int = 0,
    val catalogUblockRules: Int = 0,
    val catalogGhosteryRules: Int = 0,
    val catalogAdblockRules: Int = 0,
    val activeSolutions: Set<AdBlockSolution> = AdBlockSolution.entries.toSet(),
  )

  enum class LoadSource {
    PRECOMPILED_INDEX,
    TEXT_COMPILED,
  }

  private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val lock = Any()

  @Volatile private var appContextRef: Context? = null
  @Volatile private var initializedWithContext = false
  @Volatile private var builtinLinesBySolution: Map<AdBlockSolution, List<String>> = emptyMap()
  @Volatile private var catalogCountsBySolution: Map<AdBlockSolution, Int> = emptyMap()
  @Volatile private var activeSolutions: Set<AdBlockSolution> = AdBlockSolution.entries.toSet()
  @Volatile private var customFilterLines: List<String> = emptyList()
  @Volatile private var compiledRuleSet: CompiledUBlockRuleSet? = null
  @Volatile var lastLoadSource: LoadSource? = null
    private set
  @Volatile var lastLoadDurationNs: Long = 0L
    private set

  fun warmUpAsync(context: Context) {
    val appCtx = context.applicationContext
    appContextRef = appCtx
    initScope.launch {
      initialize(appCtx)
    }
  }

  fun initialize(context: Context) {
    val appCtx = context.applicationContext
    appContextRef = appCtx
    if (initializedWithContext && compiledRuleSet != null) return
    synchronized(lock) {
      if (initializedWithContext && compiledRuleSet != null) return
      loadAndCompileLocked(appCtx, bypassIndexCache = false)
    }
  }

  fun reloadDownloadedLists(context: Context): EngineStats {
    val appCtx = context.applicationContext
    appContextRef = appCtx
    synchronized(lock) {
      loadAndCompileLocked(appCtx, bypassIndexCache = false)
    }
    return getStats()
  }

  private fun loadAndCompileLocked(appContext: Context, bypassIndexCache: Boolean) {
    val startNs = System.nanoTime()
    val solutions = activeSolutions
    val custom = customFilterLines
    val fingerprint = UBlockCompiledIndexStore.computeFingerprint(appContext, solutions, custom)

    if (!bypassIndexCache) {
      val cached = UBlockCompiledIndexStore.tryLoad(appContext, fingerprint)
      if (cached != null) {
        catalogCountsBySolution = cached.catalogCountsBySolution
        compiledRuleSet = cached.ruleSet
        initializedWithContext = true
        lastLoadSource = LoadSource.PRECOMPILED_INDEX
        lastLoadDurationNs = (System.nanoTime() - startNs).coerceAtLeast(0L)
        return
      }
    }

    val loaded = readSolutionLines(appContext)
    val catalogCounts = HashMap<AdBlockSolution, Int>(loaded.size)
    loaded.forEach { (solution, lines) ->
      catalogCounts[solution] = CompiledUBlockRuleSet.countParsableRules(lines.asSequence())
    }
    val compiled = compileFromLocked(loaded, solutions, custom)
    builtinLinesBySolution = loaded
    catalogCountsBySolution = catalogCounts
    compiledRuleSet = compiled
    initializedWithContext = true
    UBlockCompiledIndexStore.save(appContext, fingerprint, catalogCounts, compiled)
    lastLoadSource = LoadSource.TEXT_COMPILED
    lastLoadDurationNs = (System.nanoTime() - startNs).coerceAtLeast(0L)
  }

  private fun readSolutionLines(appContext: Context?): HashMap<AdBlockSolution, List<String>> {
    val loaded = HashMap<AdBlockSolution, List<String>>()
    AdBlockSolution.entries.forEach { solution ->
      val overrideLines = appContext?.let { FilterListStorage.readVerifiedOverrideLines(it, solution) }
      val lines =
        overrideLines
          ?: appContext?.let { ctx ->
            runCatching {
              ctx.assets.open(solution.assetPath).bufferedReader().useLines { it.toList() }
            }.getOrNull()
          }
          ?: loadFallbackLines(solution)
      loaded[solution] = lines
    }
    return loaded
  }

  fun updateProtectionLevel(
    level: AdBlockLevel,
    rawCustomRules: String = customFilterLines.joinToString("\n"),
  ) {
    val active = level.activeSolutions()
    updateConfiguration(
      ublockOriginEnabled = AdBlockSolution.UBLOCK_ORIGIN in active,
      ghosteryEnabled = AdBlockSolution.GHOSTERY in active,
      adblockEnabled = AdBlockSolution.ADBLOCK in active,
      rawCustomRules = rawCustomRules,
    )
  }

  fun updateConfiguration(
    ublockOriginEnabled: Boolean = true,
    ghosteryEnabled: Boolean = true,
    adblockEnabled: Boolean = true,
    rawCustomRules: String = customFilterLines.joinToString("\n"),
  ) {
    val nextSolutions =
      buildSet {
        if (ublockOriginEnabled) add(AdBlockSolution.UBLOCK_ORIGIN)
        if (ghosteryEnabled) add(AdBlockSolution.GHOSTERY)
        if (adblockEnabled) add(AdBlockSolution.ADBLOCK)
      }
    val parsedLines = rawCustomRules.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    synchronized(lock) {
      activeSolutions = nextSolutions
      customFilterLines = parsedLines
      val ctx = appContextRef
      if (ctx != null) {
        val startNs = System.nanoTime()
        val fingerprint = UBlockCompiledIndexStore.computeFingerprint(ctx, nextSolutions, parsedLines)
        val cached = UBlockCompiledIndexStore.tryLoad(ctx, fingerprint)
        if (cached != null) {
          catalogCountsBySolution = cached.catalogCountsBySolution
          compiledRuleSet = cached.ruleSet
          lastLoadSource = LoadSource.PRECOMPILED_INDEX
          lastLoadDurationNs = (System.nanoTime() - startNs).coerceAtLeast(0L)
          return
        }
      }
      val base = ensureBuiltinLinesLoadedLocked(ctx)
      val compiled = compileFromLocked(base, nextSolutions, parsedLines)
      compiledRuleSet = compiled
      if (ctx != null) {
        val fingerprint = UBlockCompiledIndexStore.computeFingerprint(ctx, nextSolutions, parsedLines)
        UBlockCompiledIndexStore.save(ctx, fingerprint, catalogCountsBySolution, compiled)
      }
    }
  }

  fun updateCustomRules(rawCustomRules: String) {
    val current = activeSolutions
    updateConfiguration(
      ublockOriginEnabled = AdBlockSolution.UBLOCK_ORIGIN in current,
      ghosteryEnabled = AdBlockSolution.GHOSTERY in current,
      adblockEnabled = AdBlockSolution.ADBLOCK in current,
      rawCustomRules = rawCustomRules,
    )
  }

  fun activeSolutionsSnapshot(): Set<AdBlockSolution> = activeSolutions

  fun getStats(): EngineStats {
    val rules = getOrCompileRuleSet()
    val solutionsSnapshot = activeSolutions
    val catalogSnapshot = catalogCountsBySolution
    return EngineStats(
      totalRules = rules.totalRuleCount,
      networkRules = rules.networkRuleCount,
      cosmeticRules = rules.cosmeticRuleCount,
      scriptletRules = rules.scriptletRuleCount,
      customRules = rules.customRuleCount,
      ublockOriginRules = rules.solutionRuleCounts[AdBlockSolution.UBLOCK_ORIGIN] ?: 0,
      ghosteryRules = rules.solutionRuleCounts[AdBlockSolution.GHOSTERY] ?: 0,
      adblockRules = rules.solutionRuleCounts[AdBlockSolution.ADBLOCK] ?: 0,
      catalogUblockRules = catalogSnapshot[AdBlockSolution.UBLOCK_ORIGIN] ?: 0,
      catalogGhosteryRules = catalogSnapshot[AdBlockSolution.GHOSTERY] ?: 0,
      catalogAdblockRules = catalogSnapshot[AdBlockSolution.ADBLOCK] ?: 0,
      activeSolutions = solutionsSnapshot,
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
      solution = result.matchedSolution,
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
        secFetchDest == "serviceworker" ||
        secFetchDest == "worker" ||
        secFetchDest == "sharedworker" ||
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

  fun killSwitchBlockScript(): String = UBlockScriptlets.buildKillSwitchBlockScript()

  fun killSwitchReleaseScript(): String = UBlockScriptlets.buildKillSwitchReleaseScript()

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
      activeSolutions = activeSolutions,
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
      val ctx = appContextRef
      if (ctx != null) {
        loadAndCompileLocked(ctx, bypassIndexCache = false)
        compiledRuleSet?.let { return it }
      }
      val startNs = System.nanoTime()
      val base = ensureBuiltinLinesLoadedLocked(ctx)
      val compiled = compileFromLocked(base, activeSolutions, customFilterLines)
      compiledRuleSet = compiled
      lastLoadSource = LoadSource.TEXT_COMPILED
      lastLoadDurationNs = (System.nanoTime() - startNs).coerceAtLeast(0L)
      return compiled
    }
  }

  private fun compileFromLocked(
    baseBySolution: Map<AdBlockSolution, List<String>>,
    enabledSolutions: Set<AdBlockSolution>,
    customLines: List<String>,
  ): CompiledUBlockRuleSet {
    val streams =
      AdBlockSolution.entries
        .filter { it in enabledSolutions }
        .map { solution -> solution to (baseBySolution[solution].orEmpty().asSequence()) }
    return CompiledUBlockRuleSet.compile(streams, customLines.asSequence())
  }

  private fun ensureBuiltinLinesLoadedLocked(appContext: Context?): Map<AdBlockSolution, List<String>> {
    if (builtinLinesBySolution.size == AdBlockSolution.entries.size) return builtinLinesBySolution
    val loaded = readSolutionLines(appContext)
    val catalogCounts = HashMap<AdBlockSolution, Int>(loaded.size)
    loaded.forEach { (solution, lines) ->
      catalogCounts[solution] = CompiledUBlockRuleSet.countParsableRules(lines.asSequence())
    }
    builtinLinesBySolution = loaded
    catalogCountsBySolution = catalogCounts
    return loaded
  }

  internal fun resetInMemoryForTesting() {
    synchronized(lock) {
      initializedWithContext = false
      builtinLinesBySolution = emptyMap()
      catalogCountsBySolution = emptyMap()
      compiledRuleSet = null
      lastLoadSource = null
      lastLoadDurationNs = 0L
    }
  }

  internal fun compileColdFromTextForBenchmark(context: Context): EngineStats {
    val appCtx = context.applicationContext
    appContextRef = appCtx
    synchronized(lock) {
      resetInMemoryForTesting()
      loadAndCompileLocked(appCtx, bypassIndexCache = true)
    }
    return getStats()
  }

  private fun loadFallbackLines(solution: AdBlockSolution): List<String> {
    val candidates = listOf(
      File("app/src/main/assets/${solution.assetPath}"),
      File("src/main/assets/${solution.assetPath}"),
    )
    for (file in candidates) {
      if (file.isFile) {
        return runCatching { file.readLines() }.getOrDefault(emptyList())
      }
    }
    return fallbackRulesForSolution(solution)
  }

  private fun fallbackRulesForSolution(solution: AdBlockSolution): List<String> =
    when (solution) {
      AdBlockSolution.UBLOCK_ORIGIN -> listOf(
        "||doubleclick.net^",
        "||googlesyndication.com^",
        "||googleadservices.com^",
        "||popads.net^",
        "||youtube.com/youtubei/v1/player/ad_break\$important",
        "||googlevideo.com/videoplayback*&adformat=\$important",
        "##+js(set, canRunAds, true)",
        "##+js(nowoif)",
      )
      AdBlockSolution.GHOSTERY -> listOf(
        "||google-analytics.com^",
        "||analytics.tiktok.com^",
        "||hotjar.com^",
        "||cookiebot.com^",
        "||fpjs.io^",
        "##+js(set, __tcfapi, noopFunc)",
      )
      AdBlockSolution.ADBLOCK -> listOf(
        "||taboola.com^",
        "||outbrain.com^",
        "||criteo.com^",
        "||mgid.com^",
        "##ins.adsbygoogle",
        "##.ad-banner",
      )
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
      "script", "serviceworker", "worker", "sharedworker" -> return UBlockResourceType.SCRIPT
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
}
