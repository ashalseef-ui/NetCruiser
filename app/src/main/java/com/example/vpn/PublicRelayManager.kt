package com.example.vpn

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.example.vpn.relay.RelayFeedFetcher
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class PublicIpInfo(
  val ip: String,
  val country: String = "",
  val countryCode: String = "",
)

data class RelayScanSummary(
  val relays: List<PublicRelayNode>,
  val totalCandidatesScanned: Int,
)

class PublicRelayManager(
  private val isKillSwitchBlocking: () -> Boolean = { false },
) {

  private val proxyExecutor = Dispatchers.IO.asExecutor()

  private val directClient: OkHttpClient =
    OkHttpClient.Builder()
      .proxy(Proxy.NO_PROXY)
      .addInterceptor { chain ->
        if (isKillSwitchBlocking()) {
          throw IOException("Blocked by NetCruiser VPN Kill Switch")
        }
        chain.proceed(chain.request())
      }
      .connectionPool(ConnectionPool(24, 2, TimeUnit.MINUTES))
      .connectTimeout(2200, TimeUnit.MILLISECONDS)
      .readTimeout(2200, TimeUnit.MILLISECONDS)
      .build()

  suspend fun fetchCurrentExitIp(
    viaRelay: PublicRelayNode? = null,
    timeoutMs: Long = 1800L,
  ): PublicIpInfo? =
    withContext(Dispatchers.IO) {
      if (isKillSwitchBlocking()) return@withContext null
      val client =
        if (viaRelay == null) {
          directClient
        } else {
          directClient.newBuilder()
            .proxy(toJavaNetProxy(viaRelay))
            .apply {
              val user = viaRelay.username
              val pass = viaRelay.password.orEmpty()
              if (!user.isNullOrBlank()) {
                proxyAuthenticator { _, response ->
                  if (response.request.header("Proxy-Authorization") != null) null
                  else {
                    response.request
                      .newBuilder()
                      .header("Proxy-Authorization", Credentials.basic(user, pass))
                      .build()
                  }
                }
              }
            }
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        }

      val traceResult =
        runCatching {
          val req = Request.Builder().url("https://1.1.1.1/cdn-cgi/trace").build()
          client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@runCatching null
            parseCloudflareTrace(res.body?.string().orEmpty())
          }
        }.getOrNull()

      if (traceResult != null) {
        return@withContext traceResult.copy(
          country = traceResult.country.ifBlank { viaRelay?.country.orEmpty() },
          countryCode = traceResult.countryCode.ifBlank { viaRelay?.countryCode.orEmpty() },
        )
      }

      if (viaRelay != null && viaRelay.source != "Custom") return@withContext null

      runCatching {
        val request = Request.Builder().url("https://api.ipify.org?format=json").build()
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) return@withContext null
          val body = response.body?.string().orEmpty()
          val ip = JSONObject(body).optString("ip")
          if (ip.isBlank()) return@withContext null
          PublicIpInfo(
            ip = ip,
            country = viaRelay?.country.orEmpty(),
            countryCode = viaRelay?.countryCode.orEmpty(),
          )
        }
      }.getOrNull()
    }

  suspend fun fetchAndProbePublicRelays(
    excludeIds: Set<String> = emptySet(),
    tcpPoolLimit: Int = 100,
    httpsVerifyLimit: Int = 36,
    tcpTimeoutMs: Int = 550,
    httpsTimeoutMs: Long = 1800L,
  ): RelayScanSummary =
    withContext(Dispatchers.IO) {
      if (isKillSwitchBlocking()) {
        return@withContext RelayScanSummary(emptyList(), 0)
      }
      val candidates = RelayFeedFetcher.fetchMultiSourceCandidates(directClient, excludeIds)
      if (candidates.isEmpty()) {
        return@withContext RelayScanSummary(emptyList(), 0)
      }

      val prioritizedCandidates = prioritizePreferredCandidates(candidates).take(tcpPoolLimit)
      val tcpSemaphore = Semaphore(40)

      val tcpAlive =
        coroutineScope {
          prioritizedCandidates.map { node ->
            async {
              tcpSemaphore.withPermit {
                val tcpMs = probeTcpConnect(node.ip, node.port, timeoutMs = tcpTimeoutMs)
                if (tcpMs != null) node to tcpMs else null
              }
            }
          }.awaitAll()
            .filterNotNull()
            .sortedWith(
              compareByDescending<Pair<PublicRelayNode, Long>> { it.first.isPreferredRegion }
                .thenBy { it.second }
            )
            .map { it.first }
        }

      if (tcpAlive.isEmpty()) {
        return@withContext RelayScanSummary(
          relays = prioritizedCandidates.take(10).map { it.copy(isReachable = false, latencyMs = null) },
          totalCandidatesScanned = prioritizedCandidates.size,
        )
      }

      val httpsSemaphore = Semaphore(24)
      val verified =
        coroutineScope {
          tcpAlive.take(httpsVerifyLimit).map { node ->
            async {
              httpsSemaphore.withPermit {
                verifyHttpsRelay(node, timeoutMs = httpsTimeoutMs)
              }
            }
          }.awaitAll()
        }.sortedWith(relayRankingComparator)

      RelayScanSummary(
        relays = verified,
        totalCandidatesScanned = prioritizedCandidates.size,
      )
    }

  suspend fun findFastestStartupBatch(excludeIds: Set<String> = emptySet()): RelayScanSummary =
    fetchAndProbePublicRelays(
      excludeIds = excludeIds,
      tcpPoolLimit = 56,
      httpsVerifyLimit = 16,
      tcpTimeoutMs = 450,
      httpsTimeoutMs = 1500L,
    )

  private suspend fun verifyHttpsRelay(
    node: PublicRelayNode,
    timeoutMs: Long,
  ): PublicRelayNode {
    val started = System.currentTimeMillis()
    val probeIp = fetchCurrentExitIp(node, timeoutMs = timeoutMs)
    val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
    return if (probeIp != null) {
      val resolvedCode = probeIp.countryCode.ifBlank { node.countryCode }
      val resolvedCountry = probeIp.country.ifBlank { countryCodeToName(resolvedCode) }
      node.copy(
        countryCode = resolvedCode,
        country = resolvedCountry,
        latencyMs = elapsed,
        isReachable = true,
        resolvedExitIp = probeIp.ip,
      )
    } else {
      node.copy(latencyMs = null, isReachable = false)
    }
  }

  private fun probeTcpConnect(ip: String, port: Int, timeoutMs: Int): Long? {
    if (isKillSwitchBlocking()) return null
    val started = System.currentTimeMillis()
    return runCatching {
      Socket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), timeoutMs)
        (System.currentTimeMillis() - started).coerceAtLeast(1L)
      }
    }.getOrNull()
  }

  fun applyWebViewProxy(relay: PublicRelayNode, onApplied: (Boolean) -> Unit) {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
      val rule =
        if (relay.protocol.equals("SOCKS5", ignoreCase = true)) {
          "socks5://${relay.ip}:${relay.port}"
        } else {
          "http://${relay.ip}:${relay.port}"
        }
      val config =
        ProxyConfig.Builder()
          .addProxyRule(rule)
          .addBypassRule("<-loopback>")
          .build()
      ProxyController.getInstance().setProxyOverride(config, proxyExecutor) {
        onApplied(true)
      }
    } else {
      onApplied(false)
    }
  }

  fun clearWebViewProxy(onCleared: () -> Unit) {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
      ProxyController.getInstance().clearProxyOverride(proxyExecutor) {
        onCleared()
      }
    } else {
      onCleared()
    }
  }

  fun applyKillSwitchDeadProxy(onApplied: (Boolean) -> Unit = {}) {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
      val config =
        ProxyConfig.Builder()
          .addProxyRule("http://127.0.0.1:9")
          .build()
      ProxyController.getInstance().setProxyOverride(config, proxyExecutor) {
        onApplied(true)
      }
    } else {
      onApplied(false)
    }
  }

  companion object {
    val PREFERRED_COUNTRY_CODES = RelayFeedFetcher.PREFERRED_COUNTRY_CODES
    val relayRankingComparator: Comparator<PublicRelayNode> = RelayFeedFetcher.relayRankingComparator

    fun prioritizePreferredCandidates(candidates: List<PublicRelayNode>): List<PublicRelayNode> =
      RelayFeedFetcher.prioritizePreferredCandidates(candidates)

    fun toJavaNetProxy(relay: PublicRelayNode): Proxy = RelayFeedFetcher.toJavaNetProxy(relay)

    fun isPublicRoutableIp(ip: String): Boolean = RelayFeedFetcher.isPublicRoutableIp(ip)

    fun parseSingleProxy(rawInput: String, protocol: String): PublicRelayNode? =
      RelayFeedFetcher.parseSingleProxy(rawInput, protocol)

    fun parsePlainProxyLines(
      rawText: String,
      protocol: String,
      source: String,
      defaultCountryCode: String = "AUTO",
    ): List<PublicRelayNode> =
      RelayFeedFetcher.parsePlainProxyLines(rawText, protocol, source, defaultCountryCode)

    fun parseCloudflareTrace(body: String): PublicIpInfo? =
      RelayFeedFetcher.parseCloudflareTrace(body)

    fun countryCodeToName(code: String): String = RelayFeedFetcher.countryCodeToName(code)
  }
}
