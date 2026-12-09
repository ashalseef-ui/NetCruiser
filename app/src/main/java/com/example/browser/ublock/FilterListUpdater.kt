package com.example.browser.ublock

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject

/**
 * Remote filter-list manifest entry verified by SHA-256 checksum (inline or companion URL) when
 * published, and cached conditionally via HTTP ETag / If-None-Match.
 */
data class RemoteFilterListEntry(
  val solution: AdBlockSolution,
  val url: String,
  val sha256: String? = null,
  val checksumUrl: String? = null,
  val version: String = "",
)

data class FilterListManifest(
  val version: String,
  val lists: List<RemoteFilterListEntry>,
)

data class StoredFilterMeta(
  val solutionId: String,
  val version: String,
  val sha256: String,
  val ruleCount: Int,
  val sourceUrl: String,
  val updatedAtMs: Long,
  val etag: String = "",
)

data class FilterListMetadata(
  val manifestVersion: String = "Bundled",
  val manifestUrl: String = FilterListUpdater.DEFAULT_MANIFEST_URL,
  val manifestEtag: String = "",
  val lastUpdatedMs: Long = 0L,
  val entries: Map<AdBlockSolution, StoredFilterMeta> = emptyMap(),
)

sealed interface FilterUpdateResult {
  data class Updated(
    val version: String,
    val updatedSolutions: Set<AdBlockSolution>,
    val totalRules: Int,
  ) : FilterUpdateResult

  data class AlreadyUpToDate(
    val version: String,
    val totalRules: Int,
  ) : FilterUpdateResult

  data class Failed(
    val reason: String,
  ) : FilterUpdateResult
}

/**
 * Atomic, integrity-verified storage for downloaded adblock filter lists in [Context.filesDir].
 * Every downloaded list records a SHA-256 digest and is re-verified against `manifest_state.json`
 * on load; if missing or tampered, [UBlockEngine] falls back to bundled assets.
 */
object FilterListStorage {
  private const val DIR_NAME = "ublock_filters"
  private const val META_FILE_NAME = "manifest_state.json"

  private val storageLock = Any()

  fun storageDir(context: Context): File = File(context.filesDir, DIR_NAME)

  fun overrideFileFor(context: Context, solution: AdBlockSolution): File =
    File(storageDir(context), "${solution.id}.txt")

  private fun metadataFile(context: Context): File = File(storageDir(context), META_FILE_NAME)

  fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toByteString().hex().lowercase(Locale.US)

  fun isValidSha256Hex(value: String): Boolean {
    val clean = value.trim()
    if (clean.length != 64) return false
    return clean.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' }
  }

  fun constantTimeHexEquals(expectedHex: String, actualHex: String): Boolean {
    val a = expectedHex.trim().lowercase(Locale.US)
    val b = actualHex.trim().lowercase(Locale.US)
    if (!isValidSha256Hex(a) || !isValidSha256Hex(b)) return false
    return MessageDigest.isEqual(
      a.toByteArray(StandardCharsets.US_ASCII),
      b.toByteArray(StandardCharsets.US_ASCII),
    )
  }

  fun readMetadata(context: Context): FilterListMetadata? =
    synchronized(storageLock) {
      readMetadataLocked(context)
    }

  private fun readMetadataLocked(context: Context): FilterListMetadata? {
    val file = metadataFile(context)
    if (!file.isFile) return null
    return runCatching {
      val root = JSONObject(file.readText(StandardCharsets.UTF_8))
      val entriesMap = HashMap<AdBlockSolution, StoredFilterMeta>()
      val arr = root.optJSONArray("entries") ?: JSONArray()
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val solutionId = obj.optString("solutionId")
        val solution = AdBlockSolution.entries.firstOrNull { it.id == solutionId } ?: continue
        val sha = obj.optString("sha256")
        if (!isValidSha256Hex(sha)) continue
        entriesMap[solution] =
          StoredFilterMeta(
            solutionId = solutionId,
            version = obj.optString("version"),
            sha256 = sha.lowercase(Locale.US),
            ruleCount = obj.optInt("ruleCount", 0),
            sourceUrl = obj.optString("sourceUrl"),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            etag = obj.optString("etag", ""),
          )
      }
      FilterListMetadata(
        manifestVersion = root.optString("manifestVersion", "Bundled"),
        manifestUrl = root.optString("manifestUrl", FilterListUpdater.DEFAULT_MANIFEST_URL),
        manifestEtag = root.optString("manifestEtag", ""),
        lastUpdatedMs = root.optLong("lastUpdatedMs", 0L),
        entries = entriesMap,
      )
    }.getOrNull()
  }

  fun readVerifiedOverrideLines(context: Context, solution: AdBlockSolution): List<String>? =
    synchronized(storageLock) {
      val meta = readMetadataLocked(context) ?: return null
      val entryMeta = meta.entries[solution] ?: return null
      val file = overrideFileFor(context, solution)
      if (!file.isFile) return null
      val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
      val actualHash = sha256Hex(bytes)
      if (!constantTimeHexEquals(entryMeta.sha256, actualHash)) {
        return null
      }
      bytes.toString(StandardCharsets.UTF_8).lineSequence().toList()
    }

  fun writeVerifiedBatch(
    context: Context,
    manifestVersion: String,
    manifestUrl: String,
    manifestEtag: String = "",
    verifiedPayloads: Map<AdBlockSolution, VerifiedListPayload>,
  ) {
    synchronized(storageLock) {
      val dir = storageDir(context)
      if (!dir.exists()) dir.mkdirs()

      val existing = readMetadataLocked(context)
      val mergedEntries = HashMap<AdBlockSolution, StoredFilterMeta>(existing?.entries.orEmpty())
      val now = System.currentTimeMillis()

      for ((solution, payload) in verifiedPayloads) {
        val target = overrideFileFor(context, solution)
        val tmp = File(dir, "${solution.id}.txt.tmp")
        tmp.writeBytes(payload.bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
          tmp.copyTo(target, overwrite = true)
          tmp.delete()
        }
        mergedEntries[solution] =
          StoredFilterMeta(
            solutionId = solution.id,
            version = payload.version.ifBlank { manifestVersion },
            sha256 = payload.sha256.lowercase(Locale.US),
            ruleCount = payload.ruleCount,
            sourceUrl = payload.sourceUrl,
            updatedAtMs = now,
            etag = payload.etag,
          )
      }

      writeMetadataLocked(
        dir = dir,
        manifestVersion = manifestVersion,
        manifestUrl = manifestUrl,
        manifestEtag = manifestEtag.ifBlank { existing?.manifestEtag.orEmpty() },
        lastUpdatedMs = now,
        entries = mergedEntries,
      )
    }
  }

  fun updateEtagsWithoutContentChange(
    context: Context,
    manifestUrl: String,
    manifestEtag: String,
    refreshedEntryEtags: Map<AdBlockSolution, String>,
  ) {
    synchronized(storageLock) {
      val existing = readMetadataLocked(context) ?: return
      val dir = storageDir(context)
      if (!dir.exists()) dir.mkdirs()
      val mergedEntries = HashMap(existing.entries)
      refreshedEntryEtags.forEach { (sol, etag) ->
        val old = mergedEntries[sol] ?: return@forEach
        if (etag.isNotBlank()) {
          mergedEntries[sol] = old.copy(etag = etag)
        }
      }
      writeMetadataLocked(
        dir = dir,
        manifestVersion = existing.manifestVersion,
        manifestUrl = manifestUrl,
        manifestEtag = manifestEtag.ifBlank { existing.manifestEtag },
        lastUpdatedMs = existing.lastUpdatedMs,
        entries = mergedEntries,
      )
    }
  }

  private fun writeMetadataLocked(
    dir: File,
    manifestVersion: String,
    manifestUrl: String,
    manifestEtag: String,
    lastUpdatedMs: Long,
    entries: Map<AdBlockSolution, StoredFilterMeta>,
  ) {
    val root =
      JSONObject().apply {
        put("manifestVersion", manifestVersion)
        put("manifestUrl", manifestUrl)
        put("manifestEtag", manifestEtag)
        put("lastUpdatedMs", lastUpdatedMs)
        val arr = JSONArray()
        entries.values.forEach { entry ->
          arr.put(
            JSONObject().apply {
              put("solutionId", entry.solutionId)
              put("version", entry.version)
              put("sha256", entry.sha256)
              put("ruleCount", entry.ruleCount)
              put("sourceUrl", entry.sourceUrl)
              put("updatedAtMs", entry.updatedAtMs)
              put("etag", entry.etag)
            }
          )
        }
        put("entries", arr)
      }
    val metaTmp = File(dir, "$META_FILE_NAME.tmp")
    val metaTarget = File(dir, META_FILE_NAME)
    metaTmp.writeText(root.toString(), StandardCharsets.UTF_8)
    if (metaTarget.exists()) metaTarget.delete()
    if (!metaTmp.renameTo(metaTarget)) {
      metaTmp.copyTo(metaTarget, overwrite = true)
      metaTmp.delete()
    }
  }

  fun clearDownloadedLists(context: Context) {
    synchronized(storageLock) {
      val dir = storageDir(context)
      if (dir.exists()) {
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
      }
    }
    UBlockCompiledIndexStore.invalidate(context)
  }

  data class VerifiedListPayload(
    val bytes: ByteArray,
    val sha256: String,
    val version: String,
    val sourceUrl: String,
    val ruleCount: Int,
    val etag: String = "",
  )
}

/**
 * Downloads over-the-air filter list manifests and individual rule files, strictly enforcing
 * HTTPS (or loopback for local test servers), HTTP ETag / If-None-Match conditional requests,
 * response size bounds, rule parsability, and SHA-256 verification against published checksums
 * before atomically swapping [UBlockEngine] live (retaining the last good rules on failure).
 */
object FilterListUpdater {
  const val DEFAULT_MANIFEST_URL =
    "https://raw.githubusercontent.com/ashalseef-ui/Browser/main/filters/manifest.json"
  private const val MAX_MANIFEST_BYTES = 512L * 1024L
  private const val MAX_CHECKSUM_BYTES = 4L * 1024L
  private const val MAX_FILTER_LIST_BYTES = 16L * 1024L * 1024L

  private sealed interface ConditionalFetch {
    data class Content(val bytes: ByteArray, val etag: String) : ConditionalFetch
    data class NotModified(val etag: String) : ConditionalFetch
  }

  fun isAllowedUpdateUrl(rawUrl: String, allowLoopbackHttp: Boolean = true): Boolean {
    val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
    val scheme = parsed.scheme?.lowercase(Locale.US) ?: return false
    val host = parsed.host?.lowercase(Locale.US) ?: return false
    if (scheme == "https") return true
    if (allowLoopbackHttp && scheme == "http" && host in setOf("127.0.0.1", "localhost", "::1", "[::1]")) {
      return true
    }
    return false
  }

  fun parseManifestJson(rawJson: String): FilterListManifest? {
    return runCatching {
      val obj = JSONObject(rawJson)
      val version = obj.optString("version").trim()
      if (version.isEmpty()) return null
      val listArray = obj.optJSONArray("lists") ?: return null
      val entries = ArrayList<RemoteFilterListEntry>(listArray.length())
      for (i in 0 until listArray.length()) {
        val item = listArray.optJSONObject(i) ?: continue
        val solutionId = item.optString("solutionId").trim()
        val solution = AdBlockSolution.entries.firstOrNull { it.id == solutionId } ?: continue
        val url = item.optString("url").trim()
        val rawSha = item.optString("sha256", "").trim().lowercase(Locale.US)
        if (rawSha.isNotEmpty() && !FilterListStorage.isValidSha256Hex(rawSha)) {
          return null
        }
        val checksumUrl = item.optString("checksumUrl", "").trim().takeIf { it.isNotEmpty() }
        val entryVersion = item.optString("version", version).trim()
        if (url.isEmpty()) {
          return null
        }
        entries.add(
          RemoteFilterListEntry(
            solution = solution,
            url = url,
            sha256 = rawSha.takeIf { it.isNotEmpty() },
            checksumUrl = checksumUrl,
            version = entryVersion,
          )
        )
      }
      if (entries.isEmpty()) return null
      FilterListManifest(version = version, lists = entries)
    }.getOrNull()
  }

  fun parsePublishedChecksumText(rawText: String): String? {
    val candidate = rawText.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
    return candidate.lowercase(Locale.US).takeIf { FilterListStorage.isValidSha256Hex(it) }
  }

  suspend fun checkAndUpdateFromManifest(
    context: Context,
    okHttpClient: OkHttpClient,
    manifestUrl: String = DEFAULT_MANIFEST_URL,
  ): FilterUpdateResult =
    withContext(Dispatchers.IO) {
      val cleanManifestUrl = manifestUrl.trim()
      if (!isAllowedUpdateUrl(cleanManifestUrl)) {
        return@withContext FilterUpdateResult.Failed("Manifest URL must use HTTPS")
      }

      val currentMeta = FilterListStorage.readMetadata(context)
      val manifestIfNoneMatch =
        currentMeta?.takeIf {
          it.manifestUrl == cleanManifestUrl &&
            it.entries.isNotEmpty() &&
            it.entries.keys.all { sol -> FilterListStorage.readVerifiedOverrideLines(context, sol) != null }
        }?.manifestEtag?.takeIf { it.isNotBlank() }

      val manifestFetch =
        try {
          fetchConditionalBytes(okHttpClient, cleanManifestUrl, MAX_MANIFEST_BYTES, manifestIfNoneMatch)
        } catch (e: IOException) {
          return@withContext FilterUpdateResult.Failed(e.message ?: "Manifest download failed")
        }

      if (manifestFetch is ConditionalFetch.NotModified && currentMeta != null) {
        val stats = UBlockEngine.getStats()
        return@withContext FilterUpdateResult.AlreadyUpToDate(
          version = currentMeta.manifestVersion,
          totalRules = stats.totalRules,
        )
      }

      val manifestContent = manifestFetch as ConditionalFetch.Content
      val manifest =
        parseManifestJson(manifestContent.bytes.toString(StandardCharsets.UTF_8))
          ?: return@withContext FilterUpdateResult.Failed("Invalid filter manifest format or checksum")

      val stagedPayloads = LinkedHashMap<AdBlockSolution, FilterListStorage.VerifiedListPayload>()
      val refreshedEtags = LinkedHashMap<AdBlockSolution, String>()

      for (entry in manifest.lists) {
        if (!isAllowedUpdateUrl(entry.url)) {
          return@withContext FilterUpdateResult.Failed("Insecure filter URL for ${entry.solution.displayName}")
        }

        val publishedSha256 =
          when {
            entry.sha256 != null -> entry.sha256
            entry.checksumUrl != null -> {
              if (!isAllowedUpdateUrl(entry.checksumUrl)) {
                return@withContext FilterUpdateResult.Failed("Insecure checksum URL for ${entry.solution.displayName}")
              }
              val checksumFetch =
                try {
                  fetchConditionalBytes(okHttpClient, entry.checksumUrl, MAX_CHECKSUM_BYTES, null) as ConditionalFetch.Content
                } catch (e: IOException) {
                  return@withContext FilterUpdateResult.Failed(
                    "Failed to fetch SHA-256 checksum for ${entry.solution.displayName}: ${e.message}"
                  )
                }
              parsePublishedChecksumText(checksumFetch.bytes.toString(StandardCharsets.UTF_8))
                ?: return@withContext FilterUpdateResult.Failed(
                  "Invalid published SHA-256 checksum for ${entry.solution.displayName}"
                )
            }
            else -> null
          }

        val existingMeta = currentMeta?.entries?.get(entry.solution)
        val intactExistingLines = FilterListStorage.readVerifiedOverrideLines(context, entry.solution)
        val hasMatchingKnownChecksum =
          publishedSha256 != null &&
            existingMeta != null &&
            FilterListStorage.constantTimeHexEquals(publishedSha256, existingMeta.sha256) &&
            intactExistingLines != null
        if (hasMatchingKnownChecksum) {
          continue
        }

        val entryIfNoneMatch =
          if (intactExistingLines != null &&
            existingMeta != null &&
            existingMeta.sourceUrl == entry.url &&
            existingMeta.etag.isNotBlank()
          ) {
            existingMeta.etag
          } else {
            null
          }

        val listFetch =
          try {
            fetchConditionalBytes(okHttpClient, entry.url, MAX_FILTER_LIST_BYTES, entryIfNoneMatch)
          } catch (e: IOException) {
            return@withContext FilterUpdateResult.Failed(
              "Failed to download ${entry.solution.displayName}: ${e.message}"
            )
          }

        if (listFetch is ConditionalFetch.NotModified && intactExistingLines != null && existingMeta != null) {
          if (publishedSha256 != null &&
            !FilterListStorage.constantTimeHexEquals(publishedSha256, existingMeta.sha256)
          ) {
            return@withContext FilterUpdateResult.Failed(
              "SHA-256 mismatch on cached ${entry.solution.displayName}"
            )
          }
          if (listFetch.etag.isNotBlank()) {
            refreshedEtags[entry.solution] = listFetch.etag
          }
          continue
        }

        val listContent = listFetch as ConditionalFetch.Content
        val actualSha256 = FilterListStorage.sha256Hex(listContent.bytes)
        if (publishedSha256 != null &&
          !FilterListStorage.constantTimeHexEquals(publishedSha256, actualSha256)
        ) {
          return@withContext FilterUpdateResult.Failed(
            "SHA-256 checksum mismatch for ${entry.solution.displayName}"
          )
        }

        val lines = listContent.bytes.toString(StandardCharsets.UTF_8).lineSequence().toList()
        val ruleCount = CompiledUBlockRuleSet.countParsableRules(lines.asSequence())
        if (ruleCount <= 0) {
          return@withContext FilterUpdateResult.Failed(
            "${entry.solution.displayName} list contained zero valid rules"
          )
        }

        stagedPayloads[entry.solution] =
          FilterListStorage.VerifiedListPayload(
            bytes = listContent.bytes,
            sha256 = actualSha256,
            version = entry.version.ifBlank { manifest.version },
            sourceUrl = entry.url,
            ruleCount = ruleCount,
            etag = listContent.etag,
          )
      }

      if (stagedPayloads.isEmpty()) {
        if (manifestContent.etag.isNotBlank() || refreshedEtags.isNotEmpty()) {
          FilterListStorage.updateEtagsWithoutContentChange(
            context = context,
            manifestUrl = cleanManifestUrl,
            manifestEtag = manifestContent.etag,
            refreshedEntryEtags = refreshedEtags,
          )
        }
        val stats = UBlockEngine.getStats()
        return@withContext FilterUpdateResult.AlreadyUpToDate(
          version = currentMeta?.manifestVersion ?: manifest.version,
          totalRules = stats.totalRules,
        )
      }

      FilterListStorage.writeVerifiedBatch(
        context = context,
        manifestVersion = manifest.version,
        manifestUrl = cleanManifestUrl,
        manifestEtag = manifestContent.etag,
        verifiedPayloads = stagedPayloads,
      )
      val updatedStats = UBlockEngine.reloadDownloadedLists(context)
      FilterUpdateResult.Updated(
        version = manifest.version,
        updatedSolutions = stagedPayloads.keys.toSet(),
        totalRules = updatedStats.totalRules,
      )
    }

  suspend fun updateSingleList(
    context: Context,
    okHttpClient: OkHttpClient,
    solution: AdBlockSolution,
    listUrl: String,
    expectedSha256: String? = null,
    version: String = "custom",
  ): FilterUpdateResult =
    withContext(Dispatchers.IO) {
      val cleanUrl = listUrl.trim()
      if (!isAllowedUpdateUrl(cleanUrl)) {
        return@withContext FilterUpdateResult.Failed("Filter list URL must use HTTPS")
      }
      val normalizedExpected = expectedSha256?.trim()?.takeIf { it.isNotEmpty() }
      if (normalizedExpected != null && !FilterListStorage.isValidSha256Hex(normalizedExpected)) {
        return@withContext FilterUpdateResult.Failed("Invalid SHA-256 checksum format")
      }

      val existingMeta = FilterListStorage.readMetadata(context)?.entries?.get(solution)
      val intactExisting = FilterListStorage.readVerifiedOverrideLines(context, solution)
      val ifNoneMatch =
        if (intactExisting != null && existingMeta != null && existingMeta.sourceUrl == cleanUrl) {
          existingMeta.etag.takeIf { it.isNotBlank() }
        } else {
          null
        }

      val fetchResult =
        try {
          fetchConditionalBytes(okHttpClient, cleanUrl, MAX_FILTER_LIST_BYTES, ifNoneMatch)
        } catch (e: IOException) {
          return@withContext FilterUpdateResult.Failed(e.message ?: "Filter download failed")
        }

      if (fetchResult is ConditionalFetch.NotModified && existingMeta != null) {
        if (normalizedExpected != null &&
          !FilterListStorage.constantTimeHexEquals(normalizedExpected, existingMeta.sha256)
        ) {
          return@withContext FilterUpdateResult.Failed("SHA-256 checksum mismatch for ${solution.displayName}")
        }
        return@withContext FilterUpdateResult.AlreadyUpToDate(
          version = existingMeta.version.ifBlank { version },
          totalRules = UBlockEngine.getStats().totalRules,
        )
      }

      val listContent = fetchResult as ConditionalFetch.Content
      val actualSha256 = FilterListStorage.sha256Hex(listContent.bytes)
      if (normalizedExpected != null &&
        !FilterListStorage.constantTimeHexEquals(normalizedExpected, actualSha256)
      ) {
        return@withContext FilterUpdateResult.Failed("SHA-256 checksum mismatch for ${solution.displayName}")
      }

      val lines = listContent.bytes.toString(StandardCharsets.UTF_8).lineSequence().toList()
      val ruleCount = CompiledUBlockRuleSet.countParsableRules(lines.asSequence())
      if (ruleCount <= 0) {
        return@withContext FilterUpdateResult.Failed("${solution.displayName} list contained zero valid rules")
      }

      FilterListStorage.writeVerifiedBatch(
        context = context,
        manifestVersion = version,
        manifestUrl = cleanUrl,
        verifiedPayloads =
          mapOf(
            solution to
              FilterListStorage.VerifiedListPayload(
                bytes = listContent.bytes,
                sha256 = actualSha256,
                version = version,
                sourceUrl = cleanUrl,
                ruleCount = ruleCount,
                etag = listContent.etag,
              )
          ),
      )
      val stats = UBlockEngine.reloadDownloadedLists(context)
      FilterUpdateResult.Updated(
        version = version,
        updatedSolutions = setOf(solution),
        totalRules = stats.totalRules,
      )
    }

  @Throws(IOException::class)
  private fun fetchConditionalBytes(
    okHttpClient: OkHttpClient,
    url: String,
    maxBytes: Long,
    ifNoneMatch: String?,
  ): ConditionalFetch {
    val reqBuilder =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json, text/plain;q=0.9, */*;q=0.5")
    if (!ifNoneMatch.isNullOrBlank()) {
      reqBuilder.header("If-None-Match", ifNoneMatch)
    }
    okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
      val responseEtag = response.header("ETag").orEmpty().trim()
      if (response.code == 304) {
        return ConditionalFetch.NotModified(etag = responseEtag.ifBlank { ifNoneMatch.orEmpty() })
      }
      if (!response.isSuccessful) {
        throw IOException("HTTP ${response.code}")
      }
      val body = response.body ?: throw IOException("Empty response body")
      val declaredLen = body.contentLength()
      if (declaredLen > maxBytes) {
        throw IOException("Response exceeds max allowed size")
      }
      val source = body.source()
      val buffer = okio.Buffer()
      var totalRead = 0L
      val chunk = okio.Buffer()
      while (true) {
        val read = source.read(chunk, 8192L)
        if (read == -1L) break
        totalRead += read
        if (totalRead > maxBytes) {
          throw IOException("Response exceeded max allowed size ($maxBytes bytes)")
        }
        buffer.write(chunk, read)
      }
      return ConditionalFetch.Content(bytes = buffer.readByteArray(), etag = responseEtag)
    }
  }
}
