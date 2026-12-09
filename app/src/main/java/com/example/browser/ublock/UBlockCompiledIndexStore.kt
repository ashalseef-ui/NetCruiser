package com.example.browser.ublock

import android.content.Context
import android.os.Build
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal data class CachedUBlockIndex(
  val ruleSet: CompiledUBlockRuleSet,
  val catalogCountsBySolution: Map<AdBlockSolution, Int>,
)

/**
 * Compact binary on-disk cache for compiled [CompiledUBlockRuleSet] indices.
 * Avoids re-parsing raw text filter lists on cold start until bundled APK version,
 * downloaded OTA filter lists, enabled protection level, or custom filter rules change.
 */
internal object UBlockCompiledIndexStore {

  private const val DIR_NAME = "ublock_index"
  private const val FILE_NAME = "compiled_index_v1.bin"
  private const val MAGIC = 0x4E435542 // "NCUB"
  private const val FORMAT_VERSION = 1

  private val ioLock = Any()

  fun indexDir(context: Context): File = File(context.filesDir, DIR_NAME)

  fun indexFile(context: Context): File = File(indexDir(context), FILE_NAME)

  fun invalidate(context: Context) {
    synchronized(ioLock) {
      val dir = indexDir(context)
      if (dir.exists()) {
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
      }
    }
  }

  fun computeFingerprint(
    context: Context,
    activeSolutions: Set<AdBlockSolution>,
    customLines: List<String>,
  ): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun feed(value: String) {
      val bytes = value.toByteArray(StandardCharsets.UTF_8)
      digest.update(bytes)
      digest.update(0)
    }

    feed("v=$FORMAT_VERSION")
    val pkgInfo =
      runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0)
      }.getOrNull()
    val pkgVersion =
      if (pkgInfo == null) 0L
      else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
      else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
    val pkgUpdated = pkgInfo?.lastUpdateTime ?: 0L
    feed("pkg=$pkgVersion:$pkgUpdated")

    feed("solutions=${activeSolutions.sortedBy { it.ordinal }.joinToString(",") { it.id }}")

    val meta = FilterListStorage.readMetadata(context)
    AdBlockSolution.entries.forEach { solution ->
      val entryMeta = meta?.entries?.get(solution)
      val overrideFile = FilterListStorage.overrideFileFor(context, solution)
      if (entryMeta != null && overrideFile.isFile) {
        feed("ovr:${solution.id}:${entryMeta.sha256}:${overrideFile.length()}:${entryMeta.version}")
      } else {
        feed("asset:${solution.id}:${solution.assetPath}")
      }
    }

    feed("customCount=${customLines.size}")
    customLines.forEach { feed(it) }

    return digest.digest().joinToString("") { b -> String.format(Locale.US, "%02x", b) }
  }

  fun tryLoad(context: Context, expectedFingerprint: String): CachedUBlockIndex? =
    synchronized(ioLock) {
      val file = indexFile(context)
      if (!file.isFile || file.length() <= 16L) return null
      return runCatching {
        DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { input ->
          val magic = input.readInt()
          val version = input.readInt()
          if (magic != MAGIC || version != FORMAT_VERSION) return null
          val storedFingerprint = input.readUTF()
          if (storedFingerprint != expectedFingerprint) return null

          val catalogCountSize = input.readInt()
          val catalogCounts = HashMap<AdBlockSolution, Int>(catalogCountSize)
          repeat(catalogCountSize) {
            val ord = input.readInt()
            val count = input.readInt()
            AdBlockSolution.entries.getOrNull(ord)?.let { catalogCounts[it] = count }
          }

          val totalRuleCount = input.readInt()
          val networkRuleCount = input.readInt()
          val cosmeticRuleCount = input.readInt()
          val scriptletRuleCount = input.readInt()
          val customRuleCount = input.readInt()

          val solutionCountsSize = input.readInt()
          val solutionCounts = HashMap<AdBlockSolution, Int>(solutionCountsSize)
          repeat(solutionCountsSize) {
            val ord = input.readInt()
            val count = input.readInt()
            AdBlockSolution.entries.getOrNull(ord)?.let { solutionCounts[it] = count }
          }

          val domainBlocks = readDomainRuleMap(input)
          val domainExceptions = readDomainRuleMap(input)
          val genericBlocks = readNetworkRuleList(input)
          val genericExceptions = readNetworkRuleList(input)
          val removeParamRules = readNetworkRuleList(input)

          val genericCosmeticSize = input.readInt()
          val genericCosmetic = LinkedHashSet<String>(genericCosmeticSize)
          repeat(genericCosmeticSize) { genericCosmetic.add(readStringUtf(input)) }

          val domainCosmetic = readCosmeticRuleList(input)
          val cosmeticExceptions = readCosmeticRuleList(input)
          val scriptletRules = readScriptletRuleList(input)

          CachedUBlockIndex(
            ruleSet =
              CompiledUBlockRuleSet(
                totalRuleCount = totalRuleCount,
                networkRuleCount = networkRuleCount,
                cosmeticRuleCount = cosmeticRuleCount,
                scriptletRuleCount = scriptletRuleCount,
                customRuleCount = customRuleCount,
                solutionRuleCounts = solutionCounts,
                domainBlocks = domainBlocks,
                domainExceptions = domainExceptions,
                genericBlocks = genericBlocks,
                genericExceptions = genericExceptions,
                removeParamRules = removeParamRules,
                genericCosmeticSelectors = genericCosmetic,
                domainCosmeticRules = domainCosmetic,
                cosmeticExceptions = cosmeticExceptions,
                scriptletRules = scriptletRules,
              ),
            catalogCountsBySolution = catalogCounts,
          )
        }
      }.getOrElse {
        runCatching { file.delete() }
        null
      }
    }

  fun save(
    context: Context,
    fingerprint: String,
    catalogCountsBySolution: Map<AdBlockSolution, Int>,
    ruleSet: CompiledUBlockRuleSet,
  ) {
    synchronized(ioLock) {
      val dir = indexDir(context)
      if (!dir.exists()) dir.mkdirs()
      val target = indexFile(context)
      val tmp = File(dir, "$FILE_NAME.tmp")
      runCatching {
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { out ->
          out.writeInt(MAGIC)
          out.writeInt(FORMAT_VERSION)
          out.writeUTF(fingerprint)

          out.writeInt(catalogCountsBySolution.size)
          catalogCountsBySolution.forEach { (solution, count) ->
            out.writeInt(solution.ordinal)
            out.writeInt(count)
          }

          out.writeInt(ruleSet.totalRuleCount)
          out.writeInt(ruleSet.networkRuleCount)
          out.writeInt(ruleSet.cosmeticRuleCount)
          out.writeInt(ruleSet.scriptletRuleCount)
          out.writeInt(ruleSet.customRuleCount)

          out.writeInt(ruleSet.solutionRuleCounts.size)
          ruleSet.solutionRuleCounts.forEach { (solution, count) ->
            out.writeInt(solution.ordinal)
            out.writeInt(count)
          }

          writeDomainRuleMap(out, ruleSet.domainBlocks)
          writeDomainRuleMap(out, ruleSet.domainExceptions)
          writeNetworkRuleList(out, ruleSet.genericBlocks)
          writeNetworkRuleList(out, ruleSet.genericExceptions)
          writeNetworkRuleList(out, ruleSet.removeParamRules)

          out.writeInt(ruleSet.genericCosmeticSelectors.size)
          ruleSet.genericCosmeticSelectors.forEach { writeStringUtf(out, it) }

          writeCosmeticRuleList(out, ruleSet.domainCosmeticRules)
          writeCosmeticRuleList(out, ruleSet.cosmeticExceptions)
          writeScriptletRuleList(out, ruleSet.scriptletRules)
          out.flush()
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
          tmp.copyTo(target, overwrite = true)
          tmp.delete()
        }
      }.onFailure {
        runCatching { tmp.delete() }
      }
    }
  }

  private fun writeDomainRuleMap(out: DataOutputStream, map: Map<String, List<UBlockNetworkRule>>) {
    out.writeInt(map.size)
    map.forEach { (domain, rules) ->
      writeStringUtf(out, domain)
      writeNetworkRuleList(out, rules)
    }
  }

  private fun readDomainRuleMap(input: DataInputStream): Map<String, List<UBlockNetworkRule>> {
    val size = input.readInt()
    val map = HashMap<String, List<UBlockNetworkRule>>(size)
    repeat(size) {
      val domain = readStringUtf(input)
      map[domain] = readNetworkRuleList(input)
    }
    return map
  }

  private fun writeNetworkRuleList(out: DataOutputStream, rules: List<UBlockNetworkRule>) {
    out.writeInt(rules.size)
    rules.forEach { r ->
      writeStringUtf(out, r.rawRule)
      out.writeBoolean(r.isException)
      out.writeBoolean(r.isImportant)
      writeNullableStringUtf(out, r.anchoredDomain)
      out.writeBoolean(r.pathAnchoredToDomain)
      writeNullableStringUtf(out, r.regex?.pattern)
      writeNullableStringUtf(out, r.literalContains)
      out.writeBoolean(r.matchCase)
      out.writeInt(r.partyConstraint.ordinal)
      writeResourceTypes(out, r.includeTypes)
      writeResourceTypes(out, r.excludeTypes)
      writeStringSet(out, r.includeDomains)
      writeStringSet(out, r.excludeDomains)
      writeNullableStringUtf(out, r.redirectHint)
      writeNullableStringUtf(out, r.removeParam)
      out.writeInt(r.source?.ordinal ?: -1)
    }
  }

  private fun readNetworkRuleList(input: DataInputStream): List<UBlockNetworkRule> {
    val size = input.readInt()
    val list = ArrayList<UBlockNetworkRule>(size)
    repeat(size) {
      val rawRule = readStringUtf(input)
      val isException = input.readBoolean()
      val isImportant = input.readBoolean()
      val anchoredDomain = readNullableStringUtf(input)
      val pathAnchored = input.readBoolean()
      val regexPattern = readNullableStringUtf(input)
      val literalContains = readNullableStringUtf(input)
      val matchCase = input.readBoolean()
      val partyConstraint = PartyConstraint.entries[input.readInt()]
      val includeTypes = readResourceTypes(input)
      val excludeTypes = readResourceTypes(input)
      val includeDomains = readStringSet(input)
      val excludeDomains = readStringSet(input)
      val redirectHint = readNullableStringUtf(input)
      val removeParam = readNullableStringUtf(input)
      val sourceOrd = input.readInt()
      val regexFlags = if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
      val compiledRegex = regexPattern?.let { Regex(it, regexFlags) }
      list.add(
        UBlockNetworkRule(
          rawRule = rawRule,
          isException = isException,
          isImportant = isImportant,
          anchoredDomain = anchoredDomain,
          pathAnchoredToDomain = pathAnchored,
          regex = compiledRegex,
          literalContains = literalContains,
          matchCase = matchCase,
          partyConstraint = partyConstraint,
          includeTypes = includeTypes,
          excludeTypes = excludeTypes,
          includeDomains = includeDomains,
          excludeDomains = excludeDomains,
          redirectHint = redirectHint,
          removeParam = removeParam,
          source = if (sourceOrd >= 0) AdBlockSolution.entries.getOrNull(sourceOrd) else null,
        )
      )
    }
    return list
  }

  private fun writeCosmeticRuleList(out: DataOutputStream, rules: List<UBlockCosmeticRule>) {
    out.writeInt(rules.size)
    rules.forEach { r ->
      writeStringUtf(out, r.rawRule)
      out.writeBoolean(r.isException)
      writeStringSet(out, r.includeDomains)
      writeStringSet(out, r.excludeDomains)
      writeStringUtf(out, r.selector)
    }
  }

  private fun readCosmeticRuleList(input: DataInputStream): List<UBlockCosmeticRule> {
    val size = input.readInt()
    val list = ArrayList<UBlockCosmeticRule>(size)
    repeat(size) {
      list.add(
        UBlockCosmeticRule(
          rawRule = readStringUtf(input),
          isException = input.readBoolean(),
          includeDomains = readStringSet(input),
          excludeDomains = readStringSet(input),
          selector = readStringUtf(input),
        )
      )
    }
    return list
  }

  private fun writeScriptletRuleList(out: DataOutputStream, rules: List<UBlockScriptletRule>) {
    out.writeInt(rules.size)
    rules.forEach { r ->
      writeStringUtf(out, r.rawRule)
      out.writeBoolean(r.isException)
      writeStringSet(out, r.includeDomains)
      writeStringSet(out, r.excludeDomains)
      writeStringUtf(out, r.name)
      out.writeInt(r.args.size)
      r.args.forEach { writeStringUtf(out, it) }
    }
  }

  private fun readScriptletRuleList(input: DataInputStream): List<UBlockScriptletRule> {
    val size = input.readInt()
    val list = ArrayList<UBlockScriptletRule>(size)
    repeat(size) {
      val rawRule = readStringUtf(input)
      val isException = input.readBoolean()
      val inc = readStringSet(input)
      val exc = readStringSet(input)
      val name = readStringUtf(input)
      val argCount = input.readInt()
      val args = ArrayList<String>(argCount)
      repeat(argCount) { args.add(readStringUtf(input)) }
      list.add(
        UBlockScriptletRule(
          rawRule = rawRule,
          isException = isException,
          includeDomains = inc,
          excludeDomains = exc,
          name = name,
          args = args,
        )
      )
    }
    return list
  }

  private fun writeResourceTypes(out: DataOutputStream, types: Set<UBlockResourceType>) {
    var mask = 0
    types.forEach { mask = mask or (1 shl it.ordinal) }
    out.writeInt(mask)
  }

  private fun readResourceTypes(input: DataInputStream): Set<UBlockResourceType> {
    val mask = input.readInt()
    if (mask == 0) return emptySet()
    val set = HashSet<UBlockResourceType>()
    UBlockResourceType.entries.forEach { type ->
      if ((mask and (1 shl type.ordinal)) != 0) set.add(type)
    }
    return set
  }

  private fun writeStringSet(out: DataOutputStream, set: Set<String>) {
    out.writeInt(set.size)
    set.forEach { writeStringUtf(out, it) }
  }

  private fun readStringSet(input: DataInputStream): Set<String> {
    val size = input.readInt()
    if (size == 0) return emptySet()
    val set = HashSet<String>(size)
    repeat(size) { set.add(readStringUtf(input)) }
    return set
  }

  private fun writeNullableStringUtf(out: DataOutputStream, value: String?) {
    if (value == null) {
      out.writeBoolean(false)
    } else {
      out.writeBoolean(true)
      writeStringUtf(out, value)
    }
  }

  private fun readNullableStringUtf(input: DataInputStream): String? =
    if (input.readBoolean()) readStringUtf(input) else null

  private fun writeStringUtf(out: DataOutputStream, value: String) {
    val bytes = value.toByteArray(StandardCharsets.UTF_8)
    out.writeInt(bytes.size)
    if (bytes.isNotEmpty()) out.write(bytes)
  }

  private fun readStringUtf(input: DataInputStream): String {
    val len = input.readInt()
    if (len == 0) return ""
    val bytes = ByteArray(len)
    input.readFully(bytes)
    return String(bytes, StandardCharsets.UTF_8)
  }
}
