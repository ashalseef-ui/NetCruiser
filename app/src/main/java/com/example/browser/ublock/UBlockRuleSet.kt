package com.example.browser.ublock

import java.util.Locale

internal data class UBlockMatchResult(
  val blocked: Boolean,
  val matchedRule: String? = null,
  val redirectHint: String? = null,
  val matchedSolution: AdBlockSolution? = null,
)

/**
 * Immutable compiled index of uBlock Origin, Ghostery, and Adblock network, exception,
 * `$removeparam`, cosmetic hiding, and `##+js(...)` scriptlet rules for O(depth) domain lookup.
 */
internal class CompiledUBlockRuleSet(
  val totalRuleCount: Int,
  val networkRuleCount: Int,
  val cosmeticRuleCount: Int,
  val scriptletRuleCount: Int,
  val customRuleCount: Int,
  val solutionRuleCounts: Map<AdBlockSolution, Int>,
  internal val domainBlocks: Map<String, List<UBlockNetworkRule>>,
  internal val domainExceptions: Map<String, List<UBlockNetworkRule>>,
  internal val genericBlocks: List<UBlockNetworkRule>,
  internal val genericExceptions: List<UBlockNetworkRule>,
  internal val removeParamRules: List<UBlockNetworkRule>,
  internal val genericCosmeticSelectors: Set<String>,
  internal val domainCosmeticRules: List<UBlockCosmeticRule>,
  internal val cosmeticExceptions: List<UBlockCosmeticRule>,
  internal val scriptletRules: List<UBlockScriptletRule>,
) {

  fun evaluateNetwork(
    fullUrl: String,
    requestHost: String,
    pageHost: String,
    resourceType: UBlockResourceType,
  ): UBlockMatchResult {
    if (requestHost.isEmpty()) return UBlockMatchResult(blocked = false)
    val lowerUrl = fullUrl.lowercase(Locale.US)
    val isThirdParty = computeIsThirdParty(requestHost, pageHost)
    val pathAndQuery = extractPathAndQuery(fullUrl)

    // 1. Check $important block rules first (uBO spec: $important overrides @@ exceptions)
    val importantMatch =
      findFirstMatchingRule(
        domainMap = domainBlocks,
        genericList = genericBlocks,
        requestHost = requestHost,
        pageHost = pageHost,
        fullUrl = fullUrl,
        lowerUrl = lowerUrl,
        pathAndQuery = pathAndQuery,
        resourceType = resourceType,
        isThirdParty = isThirdParty,
        requireImportant = true,
      )
    if (importantMatch != null) {
      return UBlockMatchResult(
        blocked = true,
        matchedRule = importantMatch.rawRule,
        redirectHint = importantMatch.redirectHint,
        matchedSolution = importantMatch.source,
      )
    }

    // 2. Check exception rules (@@...)
    val exceptionMatch =
      findFirstMatchingRule(
        domainMap = domainExceptions,
        genericList = genericExceptions,
        requestHost = requestHost,
        pageHost = pageHost,
        fullUrl = fullUrl,
        lowerUrl = lowerUrl,
        pathAndQuery = pathAndQuery,
        resourceType = resourceType,
        isThirdParty = isThirdParty,
        requireImportant = false,
      )
    if (exceptionMatch != null) {
      return UBlockMatchResult(
        blocked = false,
        matchedRule = exceptionMatch.rawRule,
        matchedSolution = exceptionMatch.source,
      )
    }

    // 3. Safe platform allowlist guard: never domain-blanket block critical platforms unless
    // an explicit path/regex rule matched above or matches specifically.
    val isSafePlatform = isHostInSet(requestHost, SAFE_PLATFORM_HOSTS)

    // 4. Standard block rules
    val blockMatch =
      findFirstMatchingRule(
        domainMap = domainBlocks,
        genericList = genericBlocks,
        requestHost = requestHost,
        pageHost = pageHost,
        fullUrl = fullUrl,
        lowerUrl = lowerUrl,
        pathAndQuery = pathAndQuery,
        resourceType = resourceType,
        isThirdParty = isThirdParty,
        requireImportant = false,
        skipPureDomainRules = isSafePlatform,
      )
    return if (blockMatch != null) {
      UBlockMatchResult(
        blocked = true,
        matchedRule = blockMatch.rawRule,
        redirectHint = blockMatch.redirectHint,
        matchedSolution = blockMatch.source,
      )
    } else {
      UBlockMatchResult(blocked = false)
    }
  }

  fun isDocumentException(pageHost: String, fullUrl: String): Boolean {
    if (pageHost.isEmpty()) return false
    val lowerUrl = fullUrl.lowercase(Locale.US)
    val pathAndQuery = extractPathAndQuery(fullUrl)
    val match =
      findFirstMatchingRule(
        domainMap = domainExceptions,
        genericList = genericExceptions,
        requestHost = pageHost,
        pageHost = pageHost,
        fullUrl = fullUrl,
        lowerUrl = lowerUrl,
        pathAndQuery = pathAndQuery,
        resourceType = UBlockResourceType.DOCUMENT,
        isThirdParty = false,
        requireImportant = false,
      )
    return match != null
  }

  fun documentExceptionHostsSnapshot(): List<String> =
    domainExceptions.entries
      .filter { (_, rules) -> rules.any { UBlockResourceType.DOCUMENT in it.includeTypes } }
      .map { it.key }

  fun genericCosmeticSelectorsSnapshot(): List<String> = genericCosmeticSelectors.toList()

  fun domainCosmeticRulesSnapshot(): List<UBlockCosmeticRule> = domainCosmeticRules

  fun cosmeticExceptionsSnapshot(): List<UBlockCosmeticRule> = cosmeticExceptions

  fun allActiveScriptletRulesSnapshot(): List<UBlockScriptletRule> {
    val excKeys =
      scriptletRules.filter { it.isException && it.includeDomains.isEmpty() }
        .mapTo(HashSet()) { "${it.name}|${it.args.joinToString("|")}" }
    return scriptletRules.filter { !it.isException && "${it.name}|${it.args.joinToString("|")}" !in excKeys }
  }

  fun scriptletExceptionRulesSnapshot(): List<UBlockScriptletRule> =
    scriptletRules.filter { it.isException }

  fun stripTrackingQueryParams(rawUrl: String): String {
    if (!rawUrl.contains('?') || removeParamRules.isEmpty()) return rawUrl
    val qIdx = rawUrl.indexOf('?')
    if (qIdx < 0) return rawUrl
    val hashIdx = rawUrl.indexOf('#', qIdx)
    val base = rawUrl.substring(0, qIdx)
    val query = if (hashIdx >= 0) rawUrl.substring(qIdx + 1, hashIdx) else rawUrl.substring(qIdx + 1)
    val fragment = if (hashIdx >= 0) rawUrl.substring(hashIdx) else ""
    if (query.isEmpty()) return rawUrl

    val urlHost = runCatching { UBlockFilterParser.normalizeHost(android.net.Uri.parse(rawUrl).host) }.getOrDefault("")
    val paramsToStrip =
      removeParamRules
        .filter { rule ->
          val domainOk =
            rule.anchoredDomain == null ||
              (urlHost.isNotEmpty() && isHostInSet(urlHost, setOf(rule.anchoredDomain)))
          domainOk && matchesDomainScope(urlHost, rule.includeDomains, rule.excludeDomains)
        }
        .mapNotNull { it.removeParam?.lowercase(Locale.US) }
        .toHashSet()
    if (paramsToStrip.isEmpty()) return rawUrl

    val kept = ArrayList<String>()
    var modified = false
    for (pair in query.split('&')) {
      val key = pair.substringBefore('=').lowercase(Locale.US)
      if (key in paramsToStrip) {
        modified = true
      } else if (pair.isNotEmpty()) {
        kept.add(pair)
      }
    }
    if (!modified) return rawUrl
    val rebuiltQuery = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    return base + rebuiltQuery + fragment
  }

  fun trackingParamKeys(): List<String> =
    removeParamRules.mapNotNull { it.removeParam?.lowercase(Locale.US) }.distinct()

  fun effectiveCosmeticSelectorsForHost(pageHost: String): List<String> {
    val excluded = HashSet<String>()
    for (exc in cosmeticExceptions) {
      if (matchesDomainScope(pageHost, exc.includeDomains, exc.excludeDomains)) {
        excluded.add(exc.selector)
      }
    }
    val active = LinkedHashSet<String>()
    for (sel in genericCosmeticSelectors) {
      if (sel !in excluded) active.add(sel)
    }
    for (rule in domainCosmeticRules) {
      if (matchesDomainScope(pageHost, rule.includeDomains, rule.excludeDomains) &&
        rule.selector !in excluded
      ) {
        active.add(rule.selector)
      }
    }
    return active.toList()
  }

  fun effectiveScriptletsForHost(pageHost: String): List<UBlockScriptletRule> {
    val active = ArrayList<UBlockScriptletRule>()
    val excludedKeys = HashSet<String>()
    for (rule in scriptletRules) {
      if (rule.isException && matchesDomainScope(pageHost, rule.includeDomains, rule.excludeDomains)) {
        excludedKeys.add("${rule.name}|${rule.args.joinToString("|")}")
      }
    }
    for (rule in scriptletRules) {
      if (!rule.isException && matchesDomainScope(pageHost, rule.includeDomains, rule.excludeDomains)) {
        val key = "${rule.name}|${rule.args.joinToString("|")}"
        if (key !in excludedKeys) {
          active.add(rule)
        }
      }
    }
    return active
  }

  private fun findFirstMatchingRule(
    domainMap: Map<String, List<UBlockNetworkRule>>,
    genericList: List<UBlockNetworkRule>,
    requestHost: String,
    pageHost: String,
    fullUrl: String,
    lowerUrl: String,
    pathAndQuery: String,
    resourceType: UBlockResourceType,
    isThirdParty: Boolean,
    requireImportant: Boolean,
    skipPureDomainRules: Boolean = false,
  ): UBlockNetworkRule? {
    // Walk host hierarchy: sub.ads.example.com -> ads.example.com -> example.com
    var candidate = requestHost
    while (candidate.isNotEmpty()) {
      val bucket = domainMap[candidate]
      if (bucket != null) {
        for (rule in bucket) {
          if (requireImportant && !rule.isImportant) continue
          if (skipPureDomainRules && rule.pathAnchoredToDomain && candidate in SAFE_PLATFORM_HOSTS) continue
          if (matchesNetworkRule(rule, pageHost, fullUrl, lowerUrl, pathAndQuery, resourceType, isThirdParty)) {
            return rule
          }
        }
      }
      val dotIdx = candidate.indexOf('.')
      if (dotIdx == -1 || dotIdx == candidate.lastIndex) break
      candidate = candidate.substring(dotIdx + 1)
    }

    for (rule in genericList) {
      if (requireImportant && !rule.isImportant) continue
      if (matchesNetworkRule(rule, pageHost, fullUrl, lowerUrl, pathAndQuery, resourceType, isThirdParty)) {
        return rule
      }
    }
    return null
  }

  private fun matchesNetworkRule(
    rule: UBlockNetworkRule,
    pageHost: String,
    fullUrl: String,
    lowerUrl: String,
    pathAndQuery: String,
    resourceType: UBlockResourceType,
    isThirdParty: Boolean,
  ): Boolean {
    when (rule.partyConstraint) {
      PartyConstraint.THIRD_PARTY_ONLY -> if (!isThirdParty) return false
      PartyConstraint.FIRST_PARTY_ONLY -> if (isThirdParty) return false
      PartyConstraint.ANY -> Unit
    }
    if (rule.includeTypes.isNotEmpty() && resourceType !in rule.includeTypes) return false
    if (resourceType in rule.excludeTypes) return false
    if (!matchesDomainScope(pageHost, rule.includeDomains, rule.excludeDomains)) return false

    if (rule.pathAnchoredToDomain) {
      return true
    }

    val targetForPath = if (rule.anchoredDomain != null) pathAndQuery else fullUrl
    val targetLower = if (rule.anchoredDomain != null) pathAndQuery.lowercase(Locale.US) else lowerUrl

    val literal = rule.literalContains
    if (literal != null) {
      val hit =
        if (rule.matchCase) targetForPath.contains(literal)
        else targetLower.contains(literal)
      if (!hit) return false
    }

    val regex = rule.regex
    if (regex != null) {
      return regex.containsMatchIn(targetForPath)
    }
    return literal != null
  }

  companion object {
    private val SAFE_PLATFORM_HOSTS =
      setOf(
        "youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "youtu.be",
        "ytimg.com",
        "googlevideo.com",
        "googleusercontent.com",
        "gstatic.com",
        "google.com",
        "googleapis.com",
        "github.com",
        "githubusercontent.com",
        "wikipedia.org",
        "wikimedia.org",
        "cloudflare.com",
        "cdnjs.cloudflare.com",
        "jsdelivr.net",
        "unpkg.com",
        "vimeo.com",
        "vimeocdn.com",
        "twitch.tv",
        "ttvnw.net",
        "cloudfront.net",
        "akamaihd.net",
        "fastly.net",
        "reddit.com",
        "redd.it",
        "redditmedia.com",
        "twitter.com",
        "x.com",
        "twimg.com",
        "instagram.com",
        "facebook.com",
        "fbcdn.net",
        "tiktok.com",
      )

    fun countParsableRules(lines: Sequence<String>): Int =
      lines.count { UBlockFilterParser.parseLine(it) != null }

    fun compile(
      solutionStreams: List<Pair<AdBlockSolution, Sequence<String>>>,
      customLines: Sequence<String>,
    ): CompiledUBlockRuleSet {
      val domainBlocks = HashMap<String, MutableList<UBlockNetworkRule>>()
      val domainExceptions = HashMap<String, MutableList<UBlockNetworkRule>>()
      val genericBlocks = ArrayList<UBlockNetworkRule>()
      val genericExceptions = ArrayList<UBlockNetworkRule>()
      val removeParams = ArrayList<UBlockNetworkRule>()
      val genericCosmetic = LinkedHashSet<String>()
      val domainCosmetic = ArrayList<UBlockCosmeticRule>()
      val cosmeticExceptions = ArrayList<UBlockCosmeticRule>()
      val scriptlets = ArrayList<UBlockScriptletRule>()
      val seenScriptletKeys = HashSet<String>()
      val seenRemoveParams = HashSet<String>()
      val solutionCounts = HashMap<AdBlockSolution, Int>().apply {
        AdBlockSolution.entries.forEach { put(it, 0) }
      }

      var total = 0
      var netCount = 0
      var cosCount = 0
      var scrCount = 0
      var customCount = 0

      fun ingest(line: String, source: AdBlockSolution?, isCustom: Boolean) {
        val parsed = UBlockFilterParser.parseLine(line, source = source) ?: return
        total++
        if (isCustom) customCount++
        if (source != null) {
          solutionCounts[source] = (solutionCounts[source] ?: 0) + 1
        }
        when (parsed) {
          is ParsedUBlockLine.Network -> {
            netCount++
            val rule = parsed.rule
            if (rule.removeParam != null && !rule.isException) {
              val paramKey = "${rule.anchoredDomain.orEmpty()}|${rule.removeParam.lowercase(Locale.US)}"
              if (seenRemoveParams.add(paramKey)) {
                removeParams.add(rule)
              }
              return
            }
            val domain = rule.anchoredDomain
            if (domain != null) {
              val map = if (rule.isException) domainExceptions else domainBlocks
              map.getOrPut(domain) { ArrayList(2) }.add(rule)
            } else {
              if (rule.isException) genericExceptions.add(rule) else genericBlocks.add(rule)
            }
          }
          is ParsedUBlockLine.Cosmetic -> {
            cosCount++
            val rule = parsed.rule
            when {
              rule.isException -> cosmeticExceptions.add(rule)
              rule.includeDomains.isEmpty() && rule.excludeDomains.isEmpty() -> genericCosmetic.add(rule.selector)
              else -> domainCosmetic.add(rule)
            }
          }
          is ParsedUBlockLine.Scriptlet -> {
            val dedupKey = "${parsed.rule.isException}|${parsed.rule.name}|${parsed.rule.args.joinToString("|")}|${parsed.rule.includeDomains.sorted().joinToString(",")}"
            if (seenScriptletKeys.add(dedupKey)) {
              scrCount++
              scriptlets.add(parsed.rule)
            }
          }
        }
      }

      solutionStreams.forEach { (solution, lines) ->
        lines.forEach { ingest(it, source = solution, isCustom = false) }
      }
      customLines.forEach { ingest(it, source = null, isCustom = true) }

      return CompiledUBlockRuleSet(
        totalRuleCount = total,
        networkRuleCount = netCount,
        cosmeticRuleCount = cosCount,
        scriptletRuleCount = scrCount,
        customRuleCount = customCount,
        solutionRuleCounts = solutionCounts,
        domainBlocks = domainBlocks,
        domainExceptions = domainExceptions,
        genericBlocks = genericBlocks,
        genericExceptions = genericExceptions,
        removeParamRules = removeParams,
        genericCosmeticSelectors = genericCosmetic,
        domainCosmeticRules = domainCosmetic,
        cosmeticExceptions = cosmeticExceptions,
        scriptletRules = scriptlets,
      )
    }

    private fun isHostInSet(host: String, set: Set<String>): Boolean {
      var candidate = host
      while (candidate.isNotEmpty()) {
        if (candidate in set) return true
        val dot = candidate.indexOf('.')
        if (dot == -1 || dot == candidate.lastIndex) break
        candidate = candidate.substring(dot + 1)
      }
      return false
    }

    private fun matchesDomainScope(
      pageHost: String,
      includeDomains: Set<String>,
      excludeDomains: Set<String>,
    ): Boolean {
      if (excludeDomains.isNotEmpty() && pageHost.isNotEmpty() && isHostMatchingAny(pageHost, excludeDomains)) {
        return false
      }
      if (includeDomains.isEmpty()) return true
      if (pageHost.isEmpty()) return false
      return isHostMatchingAny(pageHost, includeDomains)
    }

    private fun isHostMatchingAny(host: String, domains: Set<String>): Boolean {
      var candidate = host
      while (candidate.isNotEmpty()) {
        if (candidate in domains) return true
        val dot = candidate.indexOf('.')
        if (dot == -1 || dot == candidate.lastIndex) break
        candidate = candidate.substring(dot + 1)
      }
      return false
    }

    private fun computeIsThirdParty(requestHost: String, pageHost: String): Boolean {
      if (pageHost.isEmpty() || requestHost.isEmpty()) return false
      return registrableDomain(requestHost) != registrableDomain(pageHost)
    }

    private fun registrableDomain(host: String): String {
      val parts = host.split('.')
      if (parts.size <= 2) return host
      val sld = parts[parts.size - 2]
      val tld = parts[parts.size - 1]
      val isCompoundTld = tld.length == 2 && sld in setOf("co", "com", "org", "net", "edu", "gov", "ac")
      return if (isCompoundTld && parts.size >= 3) {
        parts.subList(parts.size - 3, parts.size).joinToString(".")
      } else {
        "$sld.$tld"
      }
    }

    private fun extractPathAndQuery(fullUrl: String): String {
      val schemeIdx = fullUrl.indexOf("://")
      val searchFrom = if (schemeIdx >= 0) schemeIdx + 3 else 0
      val slashIdx = fullUrl.indexOf('/', searchFrom)
      return if (slashIdx >= 0) fullUrl.substring(slashIdx) else "/"
    }
  }
}
