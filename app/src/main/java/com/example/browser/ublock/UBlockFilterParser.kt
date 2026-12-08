package com.example.browser.ublock

import java.util.Locale

enum class UBlockResourceType {
  DOCUMENT,
  SUBDOCUMENT,
  SCRIPT,
  IMAGE,
  STYLESHEET,
  XHR,
  MEDIA,
  FONT,
  PING,
  POPUP,
  OTHER,
}

enum class PartyConstraint {
  ANY,
  THIRD_PARTY_ONLY,
  FIRST_PARTY_ONLY,
}

internal data class UBlockNetworkRule(
  val rawRule: String,
  val isException: Boolean,
  val isImportant: Boolean,
  val anchoredDomain: String?,
  val pathAnchoredToDomain: Boolean,
  val regex: Regex?,
  val literalContains: String?,
  val matchCase: Boolean,
  val partyConstraint: PartyConstraint,
  val includeTypes: Set<UBlockResourceType>,
  val excludeTypes: Set<UBlockResourceType>,
  val includeDomains: Set<String>,
  val excludeDomains: Set<String>,
  val redirectHint: String?,
  val removeParam: String?,
  val source: AdBlockSolution? = null,
)

internal data class UBlockCosmeticRule(
  val rawRule: String,
  val isException: Boolean,
  val includeDomains: Set<String>,
  val excludeDomains: Set<String>,
  val selector: String,
)

internal data class UBlockScriptletRule(
  val rawRule: String,
  val isException: Boolean,
  val includeDomains: Set<String>,
  val excludeDomains: Set<String>,
  val name: String,
  val args: List<String>,
)

internal sealed interface ParsedUBlockLine {
  data class Network(val rule: UBlockNetworkRule) : ParsedUBlockLine
  data class Cosmetic(val rule: UBlockCosmeticRule) : ParsedUBlockLine
  data class Scriptlet(val rule: UBlockScriptletRule) : ParsedUBlockLine
}

/**
 * Parses standard Adblock Plus / uBlock Origin / Ghostery filter syntax:
 * - Network rules: `||domain^`, `|https://...`, `*`, `^`, `/regex/`, `@@` exceptions
 * - Options: `$script`, `$image`, `$stylesheet`, `$xhr`, `$subdocument`, `$document`, `$popup`,
 *   `$third-party`/`$3p`, `$first-party`/`$1p`, `$domain=a.com|~b.com`, `$important`, `$redirect=`, `$removeparam=`
 * - Cosmetic rules: `##selector`, `domain##selector`, `#@#selector`
 * - Scriptlet rules: `##+js(name, arg1, arg2)`, `domain##+js(...)`, `#@#+js(...)`
 */
internal object UBlockFilterParser {

  private val TOKEN_REGEX = Regex("[a-z0-9]{3,}")

  fun parseLine(rawLine: String, source: AdBlockSolution? = null): ParsedUBlockLine? {
    val line = rawLine.trim()
    if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return null

    // 1. Check cosmetic or scriptlet separator (##, #@#, ##+js, #@#+js)
    val cosmeticMatch = findCosmeticSeparator(line)
    if (cosmeticMatch != null) {
      val (sepIndex, isException) = cosmeticMatch
      val sepLen = if (isException) 3 else 2
      val domainPart = line.substring(0, sepIndex).trim()
      val body = line.substring(sepIndex + sepLen).trim()
      if (body.isEmpty()) return null

      val (incDomains, excDomains) = parseDomainList(domainPart, ',')
      if (body.startsWith("+js(") && body.endsWith(")")) {
        val inner = body.substring(4, body.length - 1).trim()
        if (inner.isEmpty()) return null
        val parts = splitScriptletArgs(inner)
        if (parts.isEmpty()) return null
        val scriptletName = parts.first().lowercase(Locale.US)
        val args = parts.drop(1)
        return ParsedUBlockLine.Scriptlet(
          UBlockScriptletRule(
            rawRule = line,
            isException = isException,
            includeDomains = incDomains,
            excludeDomains = excDomains,
            name = scriptletName,
            args = args,
          )
        )
      }
      return ParsedUBlockLine.Cosmetic(
        UBlockCosmeticRule(
          rawRule = line,
          isException = isException,
          includeDomains = incDomains,
          excludeDomains = excDomains,
          selector = body,
        )
      )
    }

    // 2. Network rule
    var working = line
    val isException = working.startsWith("@@")
    if (isException) {
      working = working.substring(2)
    }
    if (working.isEmpty()) return null

    val dollarIdx = findOptionsSeparator(working)
    val patternPart: String
    val optionsPart: String
    if (dollarIdx >= 0) {
      patternPart = working.substring(0, dollarIdx)
      optionsPart = working.substring(dollarIdx + 1)
    } else {
      patternPart = working
      optionsPart = ""
    }

    var isImportant = false
    var matchCase = false
    var partyConstraint = PartyConstraint.ANY
    val includeTypes = HashSet<UBlockResourceType>()
    val excludeTypes = HashSet<UBlockResourceType>()
    val includeDomains = HashSet<String>()
    val excludeDomains = HashSet<String>()
    var redirectHint: String? = null
    var removeParam: String? = null

    if (optionsPart.isNotEmpty()) {
      for (rawOpt in optionsPart.split(',')) {
        val opt = rawOpt.trim()
        if (opt.isEmpty()) continue
        val lowerOpt = opt.lowercase(Locale.US)
        when {
          lowerOpt == "important" -> isImportant = true
          lowerOpt == "match-case" -> matchCase = true
          lowerOpt == "badfilter" -> return null
          lowerOpt == "third-party" || lowerOpt == "3p" -> partyConstraint = PartyConstraint.THIRD_PARTY_ONLY
          lowerOpt == "~third-party" || lowerOpt == "~3p" || lowerOpt == "first-party" || lowerOpt == "1p" ->
            partyConstraint = PartyConstraint.FIRST_PARTY_ONLY
          lowerOpt.startsWith("domain=") -> {
            val (inc, exc) = parseDomainList(opt.substring(7), '|')
            includeDomains.addAll(inc)
            excludeDomains.addAll(exc)
          }
          lowerOpt.startsWith("from=") -> {
            val (inc, exc) = parseDomainList(opt.substring(5), '|')
            includeDomains.addAll(inc)
            excludeDomains.addAll(exc)
          }
          lowerOpt.startsWith("redirect=") -> redirectHint = opt.substring(9).trim()
          lowerOpt.startsWith("redirect-rule=") -> redirectHint = opt.substring(14).trim()
          lowerOpt.startsWith("removeparam=") -> removeParam = opt.substring(12).trim()
          else -> {
            val negated = lowerOpt.startsWith("~")
            val typeName = if (negated) lowerOpt.substring(1) else lowerOpt
            val resType = mapResourceType(typeName)
            if (resType != null) {
              if (negated) excludeTypes.add(resType) else includeTypes.add(resType)
            }
          }
        }
      }
    }

    val compiled = compilePattern(patternPart, matchCase)
    return ParsedUBlockLine.Network(
      UBlockNetworkRule(
        rawRule = line,
        isException = isException,
        isImportant = isImportant,
        anchoredDomain = compiled.anchoredDomain,
        pathAnchoredToDomain = compiled.pathAnchoredToDomain,
        regex = compiled.regex,
        literalContains = compiled.literalContains,
        matchCase = matchCase,
        partyConstraint = partyConstraint,
        includeTypes = includeTypes,
        excludeTypes = excludeTypes,
        includeDomains = includeDomains,
        excludeDomains = excludeDomains,
        redirectHint = redirectHint,
        removeParam = removeParam,
        source = source,
      )
    )
  }

  private fun findCosmeticSeparator(line: String): Pair<Int, Boolean>? {
    // Ignore procedural/network patterns that start with /regex/ or @@
    if (line.startsWith("@@")) return null
    val excIdx = line.indexOf("#@#")
    val incIdx = line.indexOf("##")
    return when {
      excIdx >= 0 && (incIdx == -1 || excIdx < incIdx) -> excIdx to true
      incIdx >= 0 -> incIdx to false
      else -> null
    }
  }

  private fun findOptionsSeparator(pattern: String): Int {
    // Avoid treating trailing $ inside /regex$/ as options separator
    if (pattern.startsWith("/") && pattern.lastIndexOf('/') > 0) {
      val lastSlash = pattern.lastIndexOf('/')
      val after = pattern.indexOf('$', lastSlash + 1)
      return after
    }
    return pattern.lastIndexOf('$')
  }

  private fun parseDomainList(raw: String, delimiter: Char): Pair<Set<String>, Set<String>> {
    if (raw.isBlank()) return emptySet<String>() to emptySet()
    val inc = HashSet<String>()
    val exc = HashSet<String>()
    for (item in raw.split(delimiter)) {
      val trimmed = item.trim().lowercase(Locale.US)
      if (trimmed.isEmpty()) continue
      if (trimmed.startsWith("~")) {
        val clean = normalizeHost(trimmed.substring(1))
        if (clean.isNotEmpty()) exc.add(clean)
      } else {
        val clean = normalizeHost(trimmed)
        if (clean.isNotEmpty()) inc.add(clean)
      }
    }
    return inc to exc
  }

  private fun splitScriptletArgs(inner: String): List<String> {
    val result = ArrayList<String>()
    val current = StringBuilder()
    var inQuotes = false
    var quoteChar = '\u0000'
    for (ch in inner) {
      when {
        inQuotes -> {
          if (ch == quoteChar) inQuotes = false else current.append(ch)
        }
        ch == '\'' || ch == '"' -> {
          inQuotes = true
          quoteChar = ch
        }
        ch == ',' -> {
          result.add(current.toString().trim())
          current.clear()
        }
        else -> current.append(ch)
      }
    }
    if (current.isNotEmpty()) {
      result.add(current.toString().trim())
    }
    return result.filter { it.isNotEmpty() }
  }

  private fun mapResourceType(name: String): UBlockResourceType? =
    when (name) {
      "document", "doc" -> UBlockResourceType.DOCUMENT
      "subdocument", "frame" -> UBlockResourceType.SUBDOCUMENT
      "script" -> UBlockResourceType.SCRIPT
      "image", "img" -> UBlockResourceType.IMAGE
      "stylesheet", "css" -> UBlockResourceType.STYLESHEET
      "xmlhttprequest", "xhr", "fetch" -> UBlockResourceType.XHR
      "media" -> UBlockResourceType.MEDIA
      "font" -> UBlockResourceType.FONT
      "ping", "beacon" -> UBlockResourceType.PING
      "popup", "popunder" -> UBlockResourceType.POPUP
      "other" -> UBlockResourceType.OTHER
      else -> null
    }

  private data class CompiledPattern(
    val anchoredDomain: String?,
    val pathAnchoredToDomain: Boolean,
    val regex: Regex?,
    val literalContains: String?,
  )

  private fun compilePattern(rawPattern: String, matchCase: Boolean): CompiledPattern {
    val p = rawPattern.trim()
    val flags = if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)

    if (p.isEmpty() || p == "*") {
      return CompiledPattern(null, false, null, null)
    }

    // Explicit /regex/ rule
    if (p.length >= 2 && p.startsWith("/") && p.endsWith("/")) {
      val body = p.substring(1, p.length - 1)
      val compiled = runCatching { Regex(body, flags) }.getOrNull()
      val hint = extractLongestToken(body)
      return CompiledPattern(null, false, compiled, hint)
    }

    // Domain anchor ||domain...
    if (p.startsWith("||")) {
      val rest = p.substring(2)
      // Pure host rule like ||doubleclick.net^ or ||doubleclick.net
      val hostOnlyEnd = rest.indexOfAny(charArrayOf('^', '/', '*', '?', '='))
      if (hostOnlyEnd == -1) {
        val domain = normalizeHost(rest)
        if (isValidHostPattern(domain)) {
          return CompiledPattern(domain, true, null, null)
        }
      } else {
        val domainCandidate = normalizeHost(rest.substring(0, hostOnlyEnd))
        val remainder = rest.substring(hostOnlyEnd)
        if (isValidHostPattern(domainCandidate)) {
          if (remainder == "^" || remainder == "^*") {
            return CompiledPattern(domainCandidate, true, null, null)
          }
          val pathGlob = remainder.trimStart('^')
          val compiled = buildGlobRegex(pathGlob, anchorStart = false, anchorEnd = p.endsWith("|"), matchCase = matchCase)
          val literal = extractLongestToken(pathGlob)
          return CompiledPattern(domainCandidate, false, compiled, literal)
        }
      }
    }

    val anchorStart = p.startsWith("|") && !p.startsWith("||")
    val anchorEnd = p.endsWith("|")
    val stripped = p.removePrefix("|").removeSuffix("|")
    val hasWildcardsOrSep = stripped.contains('*') || stripped.contains('^') || anchorStart || anchorEnd
    if (!hasWildcardsOrSep) {
      val literal = if (matchCase) stripped else stripped.lowercase(Locale.US)
      return CompiledPattern(null, false, null, literal)
    }

    val regex = buildGlobRegex(stripped, anchorStart = anchorStart, anchorEnd = anchorEnd, matchCase = matchCase)
    val literal = extractLongestToken(stripped)
    return CompiledPattern(null, false, regex, literal)
  }

  private fun buildGlobRegex(
    glob: String,
    anchorStart: Boolean,
    anchorEnd: Boolean,
    matchCase: Boolean,
  ): Regex {
    val sb = StringBuilder()
    if (anchorStart) sb.append('^')
    for (ch in glob) {
      when (ch) {
        '*' -> sb.append(".*")
        '^' -> sb.append("""(?:[^a-zA-Z0-9_.\-%]|$)""")
        '.', '+', '?', '(', ')', '[', ']', '{', '}', '\\', '$', '|' -> sb.append('\\').append(ch)
        else -> sb.append(ch)
      }
    }
    if (anchorEnd) sb.append('$')
    val flags = if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
    return Regex(sb.toString(), flags)
  }

  private fun extractLongestToken(text: String): String? {
    val clean = text.lowercase(Locale.US)
    if (clean.contains('*') || clean.contains('^') || clean.contains('\\')) {
      return TOKEN_REGEX.findAll(clean).map { it.value }.maxByOrNull { it.length }
    }
    return clean.takeIf { it.length >= 3 }
  }

  private fun isValidHostPattern(host: String): Boolean {
    if (host.isEmpty() || host.contains('*') || host.contains(' ')) return false
    return host.contains('.')
  }

  fun normalizeHost(rawHost: String?): String =
    rawHost?.trim()?.lowercase(Locale.US)?.removePrefix("www.")?.trimEnd('.').orEmpty()
}
