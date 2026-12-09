package com.example.browser

import androidx.core.net.toUri
import com.example.data.BrowserSettings
import com.example.data.BrowserTabState
import com.example.data.DetectedMediaItem
import com.example.data.MediaKind
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class MediaSnifferCoordinator(
  private val speedEngine: NetCruiserSpeedEngine,
  private val scope: CoroutineScope,
  private val tabProvider: (String) -> BrowserTabState?,
  private val updateTab: (String, (BrowserTabState) -> BrowserTabState) -> Unit,
  private val onShowMessage: (String) -> Unit,
  private val settingsProvider: () -> BrowserSettings = { BrowserSettings() },
) {
  private val activeMediaScans = ConcurrentHashMap<String, AtomicInteger>()
  private val activeTabJobs = ConcurrentHashMap<String, MutableList<Job>>()
  private val rejectedMediaUrlsByTab = ConcurrentHashMap<String, MutableSet<String>>()
  private val probeSemaphore = Semaphore(MAX_CONCURRENT_PROBES)

  fun resetTab(tabId: String) {
    activeTabJobs.remove(tabId)?.let { jobs ->
      synchronized(jobs) { jobs.forEach { it.cancel() } }
    }
    activeMediaScans.remove(tabId)
    rejectedMediaUrlsByTab.remove(tabId)
  }

  fun clearAll() {
    activeTabJobs.values.forEach { jobs ->
      synchronized(jobs) { jobs.forEach { it.cancel() } }
    }
    activeTabJobs.clear()
    rejectedMediaUrlsByTab.clear()
    activeMediaScans.clear()
  }

  fun mergeAndProbeMediaItems(
    tabId: String,
    items: List<DetectedMediaItem>,
    forceReprobe: Boolean = false,
    isManualResolve: Boolean = false,
  ) {
    if (speedEngine.isKillSwitchBlocking) {
      if (isManualResolve) {
        onShowMessage("Blocked by VPN Kill Switch")
      }
      return
    }
    val currentTab = tabProvider(tabId)
    val existingMap = currentTab?.detectedMedia?.associateBy { it.url }.orEmpty()
    val rejectedSet =
      rejectedMediaUrlsByTab.computeIfAbsent(tabId) { Collections.synchronizedSet(HashSet()) }
    val dataSaverEnabled = settingsProvider().liteModeEnabled || speedEngine.isDeviceSavingData()

    val candidates =
      items
        .distinctBy { it.url }
        .filter { item ->
          val blockedByPolicy =
            MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(item.url, item.sourcePageUrl)
          val tooSmall =
            item.contentSizeBytes != null &&
              item.contentSizeBytes < MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES
          val tooShort =
            item.durationSeconds != null &&
              item.durationSeconds < MediaSniffer.MIN_DURATION_SECONDS_FOR_VIDEO
          if (blockedByPolicy || tooSmall || tooShort) {
            rejectedSet.add(item.url)
            false
          } else {
            item.kind != MediaKind.AUDIO &&
              !item.url.contains("#dash_") &&
              (forceReprobe || (!existingMap.containsKey(item.url) && !rejectedSet.contains(item.url)))
          }
        }
    if (candidates.isEmpty()) return

    val jobList =
      activeTabJobs.computeIfAbsent(tabId) { Collections.synchronizedList(mutableListOf()) }

    candidates.forEach { candidate ->
      val isPlaylistOrAdaptive =
        candidate.kind == MediaKind.PLAYLIST ||
          candidate.kind == MediaKind.STREAM_DASH ||
          candidate.kind == MediaKind.STREAM_HLS

      if (isPlaylistOrAdaptive) {
        rejectedSet.add(candidate.url)
        beginMediaScan(tabId)
        val job =
          scope.launch(Dispatchers.IO) {
            try {
              val result =
                probeSemaphore.withPermit {
                  PlaylistResolver.resolve(
                    okHttpClient = speedEngine.okHttpClient,
                    item = candidate,
                    dataSaverEnabled = dataSaverEnabled,
                  )
                }

              val directVideos = result.resolvedItems.filter { it.kind == MediaKind.VIDEO }.toMutableList()
              val hlsVideos =
                result.resolvedItems.filter {
                  it.kind == MediaKind.STREAM_HLS &&
                    (it.segmentCount ?: 0) > 0
                }.toMutableList()

              val nestedBudget = if (dataSaverEnabled) 1 else 3
              val nestedUninspectedHls =
                result.resolvedItems
                  .filter { it.kind == MediaKind.STREAM_HLS && (it.segmentCount ?: 0) == 0 }
                  .take(nestedBudget)
              nestedUninspectedHls.forEach { nested ->
                val nestedRes =
                  probeSemaphore.withPermit {
                    PlaylistResolver.resolve(
                      okHttpClient = speedEngine.okHttpClient,
                      item = nested,
                      dataSaverEnabled = dataSaverEnabled,
                    )
                  }
                directVideos.addAll(nestedRes.resolvedItems.filter { it.kind == MediaKind.VIDEO })
                hlsVideos.addAll(
                  nestedRes.resolvedItems.filter {
                    it.kind == MediaKind.STREAM_HLS &&
                      (it.segmentCount ?: 0) > 0
                  }
                )
                if (nestedRes.isParentDownloadableVideo) {
                  hlsVideos.add(nestedRes.updatedParent)
                }
              }

              val verifiedToAdd = mutableListOf<DetectedMediaItem>()
              if (result.isParentDownloadableVideo) {
                verifiedToAdd.add(result.updatedParent.copy(isResolvingMetadata = false))
              }
              verifiedToAdd.addAll(hlsVideos.map { it.copy(isResolvingMetadata = false) })

              directVideos.distinctBy { it.url }.forEach { videoChild ->
                val probe =
                  probeSemaphore.withPermit {
                    MediaSniffer.probeDownloadableVideo(
                      okHttpClient = speedEngine.okHttpClient,
                      url = videoChild.url,
                      referer = videoChild.sourcePageUrl,
                      minBytes = MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES,
                    )
                  }
                val verified = buildVerifiedVideoItem(videoChild, probe)
                if (verified != null) {
                  verifiedToAdd.add(verified)
                } else {
                  rejectedSet.add(videoChild.url)
                  probe.resolvedUrl?.let { rejectedSet.add(it) }
                }
              }

              val cleanVerified = verifiedToAdd.distinctBy { it.url }.filter(::passesFinalVideoGate)
              if (cleanVerified.isNotEmpty()) {
                upsertVerifiedDownloadableVideos(tabId, cleanVerified)
                if (isManualResolve) {
                  onShowMessage("Found ${cleanVerified.size} downloadable video(s)")
                }
              } else {
                if (forceReprobe) {
                  removeMediaItem(tabId, candidate.url)
                }
                if (isManualResolve) {
                  onShowMessage("No downloadable video >= 1 MB found at that URL")
                }
              }
            } finally {
              endMediaScan(tabId)
            }
          }
        trackTabJob(jobList, job)
      } else {
        beginMediaScan(tabId)
        val job =
          scope.launch(Dispatchers.IO) {
            try {
              val probe =
                probeSemaphore.withPermit {
                  MediaSniffer.probeDownloadableVideo(
                    okHttpClient = speedEngine.okHttpClient,
                    url = candidate.url,
                    referer = candidate.sourcePageUrl,
                    minBytes = MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES,
                  )
                }
              val verified = buildVerifiedVideoItem(candidate, probe)
              if (verified != null && passesFinalVideoGate(verified)) {
                if (verified.url != candidate.url) {
                  removeMediaItem(tabId, candidate.url)
                }
                upsertVerifiedDownloadableVideos(tabId, listOf(verified))
                if (isManualResolve) {
                  onShowMessage("Verified downloadable video (>= 1 MB)")
                }
              } else {
                rejectedSet.add(candidate.url)
                probe.resolvedUrl?.let { rejectedSet.add(it) }
                if (forceReprobe) {
                  removeMediaItem(tabId, candidate.url)
                }
                if (isManualResolve) {
                  onShowMessage("Video unavailable, an ad/preview, or smaller than 1 MB")
                }
              }
            } finally {
              endMediaScan(tabId)
            }
          }
        trackTabJob(jobList, job)
      }
    }
  }

  private fun trackTabJob(jobList: MutableList<Job>, job: Job) {
    synchronized(jobList) { jobList.add(job) }
    job.invokeOnCompletion {
      synchronized(jobList) { jobList.remove(job) }
    }
  }

  private fun passesFinalVideoGate(item: DetectedMediaItem): Boolean {
    if (item.kind != MediaKind.VIDEO && item.kind != MediaKind.STREAM_HLS) return false
    if (item.url.contains("#dash_")) return false
    if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(item.url, item.sourcePageUrl)) return false
    val size = item.contentSizeBytes
    if (size != null && size < MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES) return false
    val dur = item.durationSeconds
    if (dur != null && dur < MediaSniffer.MIN_DURATION_SECONDS_FOR_VIDEO) return false
    return true
  }

  private fun buildVerifiedVideoItem(
    baseItem: DetectedMediaItem,
    probe: MediaSniffer.VideoProbeResult,
  ): DetectedMediaItem? {
    if (!probe.isDownloadable) return null
    val verifiedSize = probe.contentSizeBytes ?: baseItem.contentSizeBytes?.takeIf { it > 0L }
    if (verifiedSize != null && verifiedSize < MediaSniffer.MIN_DOWNLOADABLE_VIDEO_BYTES) {
      return null
    }

    val finalUrl =
      probe.resolvedUrl?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
      } ?: baseItem.url

    if (MediaSniffer.isLikelyAdOrThumbnailOrPreviewUrl(finalUrl, baseItem.sourcePageUrl)) {
      return null
    }

    val resolvedTitle =
      if (finalUrl != baseItem.url) {
        val segment =
          runCatching { finalUrl.toUri().lastPathSegment }.getOrNull()
            ?.takeIf { it.isNotBlank() && it.length <= 72 && it.contains('.') }
        val genericTitles = setOf("Playlist / Media", "Resolved Video", "Web Video", "Captured Video", "")
        if (baseItem.title in genericTitles || !baseItem.title.contains('.')) {
          segment ?: baseItem.title
        } else {
          baseItem.title
        }
      } else {
        baseItem.title
      }

    return baseItem.copy(
      url = finalUrl,
      title = resolvedTitle,
      contentSizeBytes = verifiedSize,
      isSizeEstimated = false,
      mimeType = probe.mimeType?.takeIf { it.startsWith("video/", ignoreCase = true) } ?: baseItem.mimeType,
      isResolvingMetadata = false,
    )
  }

  private fun beginMediaScan(tabId: String) {
    val count = activeMediaScans.computeIfAbsent(tabId) { AtomicInteger(0) }.incrementAndGet()
    if (count > 0) {
      updateTab(tabId) { it.copy(isScanningMedia = true) }
    }
  }

  private fun endMediaScan(tabId: String) {
    val count = activeMediaScans[tabId]?.decrementAndGet() ?: 0
    if (count <= 0) {
      activeMediaScans[tabId]?.set(0)
      updateTab(tabId) { it.copy(isScanningMedia = false) }
    }
  }

  private fun upsertVerifiedDownloadableVideos(tabId: String, items: List<DetectedMediaItem>) {
    updateTab(tabId) { tab ->
      val merged = LinkedHashMap<String, DetectedMediaItem>()
      tab.detectedMedia.forEach { merged[it.url] = it }
      items.forEach { verified ->
        if (passesFinalVideoGate(verified)) {
          merged[verified.url] = verified
        }
      }
      val sorted =
        merged.values
          .filter(::passesFinalVideoGate)
          .sortedWith(
            compareBy<DetectedMediaItem> { if (it.kind == MediaKind.VIDEO) 0 else 1 }
              .thenByDescending { it.contentSizeBytes ?: it.bitrateBps ?: 0L }
          )
      tab.copy(detectedMedia = sorted)
    }
  }

  private fun removeMediaItem(tabId: String, url: String) {
    updateTab(tabId) { tab ->
      tab.copy(detectedMedia = tab.detectedMedia.filterNot { it.url == url })
    }
  }

  companion object {
    private const val MAX_CONCURRENT_PROBES = 3
  }
}
