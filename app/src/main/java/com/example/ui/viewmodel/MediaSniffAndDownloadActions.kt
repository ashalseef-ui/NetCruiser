package com.example.ui.viewmodel

import android.net.Uri
import com.example.browser.MediaSniffer
import com.example.browser.MediaSnifferCoordinator
import com.example.browser.WebViewTabPool
import com.example.data.BrowserRepository
import com.example.data.BrowserTabState
import com.example.data.DetectedMediaItem
import com.example.data.DownloadItemEntity
import com.example.data.MediaKind
import com.example.media.MediaDownloader
import com.example.media.MediaPlaybackManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Handles media sniffing scans, playlist resolution, and download queue operations. */
internal class MediaSniffAndDownloadActions(
  private val scope: CoroutineScope,
  private val repository: BrowserRepository,
  private val webViewPool: WebViewTabPool,
  private val mediaManager: MediaPlaybackManager,
  private val mediaDownloader: MediaDownloader,
  private val mediaSnifferCoordinator: MediaSnifferCoordinator,
  private val activeTabProvider: () -> BrowserTabState,
  private val isKillSwitchBlocking: () -> Boolean = { false },
  private val onCloseSheet: () -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  fun rescanActivePageMedia() {
    val tab = activeTabProvider()
    if (tab.isSpeedDial || tab.url.isBlank()) {
      onShowMessage("Open a webpage first, or paste a link in URL & Local")
      return
    }
    mediaSnifferCoordinator.resetTab(tab.id)
    webViewPool.triggerMediaScan(tab.id)
    requeryAllMediaSizes()
    onShowMessage("Scanning page for downloadable videos (> 1 MB)...")
  }

  fun resolveMediaOrPlaylistUrl(rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
      onShowMessage("Enter a valid http:// or https:// playlist or video URL")
      return
    }
    val active = activeTabProvider()
    val classified =
      MediaSniffer.classifyUrl(trimmed, active.url.ifBlank { "Direct URL" }, "Playlist / Media")
        ?: DetectedMediaItem(
          url = trimmed,
          title = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "Resolved Video" },
          kind =
            when {
              trimmed.contains(".m3u8", ignoreCase = true) -> MediaKind.STREAM_HLS
              trimmed.contains(".mpd", ignoreCase = true) -> MediaKind.STREAM_DASH
              else -> MediaKind.PLAYLIST
            },
          mimeType =
            when {
              trimmed.contains(".m3u8", ignoreCase = true) -> "application/x-mpegURL"
              trimmed.contains(".mpd", ignoreCase = true) -> "application/dash+xml"
              else -> "text/plain"
            },
          sourcePageUrl = active.url.ifBlank { "Direct Playlist" },
        )
    if (classified.kind == MediaKind.AUDIO) {
      onShowMessage("Audio-only links are excluded — showing downloadable videos > 1 MB only")
      return
    }
    mediaSnifferCoordinator.mergeAndProbeMediaItems(
      tabId = active.id,
      items = listOf(classified),
      forceReprobe = true,
      isManualResolve = true,
    )
    onShowMessage("Resolving link & checking downloadable videos (> 1 MB)...")
  }

  fun requeryAllMediaSizes() {
    val tab = activeTabProvider()
    if (tab.detectedMedia.isEmpty()) return
    mediaSnifferCoordinator.mergeAndProbeMediaItems(tab.id, tab.detectedMedia, forceReprobe = true)
  }

  fun streamDirectMediaUrl(url: String) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
      onShowMessage("Enter a valid http:// or https:// media link")
      return
    }
    val item =
      MediaSniffer.classifyUrl(trimmed, "Direct URL", "Direct Stream")
        ?: DetectedMediaItem(
          url = trimmed,
          title = "Direct Media Stream",
          kind = MediaKind.VIDEO,
          mimeType = "video/mp4",
          sourcePageUrl = "Direct URL",
        )
    onCloseSheet()
    mediaManager.playMedia(item)
  }

  fun downloadMedia(
    url: String,
    fileName: String? = null,
    mimeType: String = "application/octet-stream",
    referer: String? = activeTabProvider().url.takeIf { it.startsWith("http") },
    contentDisposition: String? = null,
  ) {
    if (isKillSwitchBlocking()) {
      onShowMessage("Blocked by VPN Kill Switch")
      return
    }
    val trimmed = url.trim()
    val isHttp = trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)
    val isDataUrl = trimmed.startsWith("data:", true)
    if (!isHttp && !isDataUrl) {
      onShowMessage("Unsupported download link")
      return
    }
    mediaDownloader.enqueueDownload(
      url = trimmed,
      suggestedFileName = fileName,
      mimeType = mimeType,
      referer = referer,
      contentDisposition = contentDisposition,
    )
    onShowMessage("Downloading — will auto-save to Downloads/NetCruiser")
  }

  fun cancelDownload(id: Long) {
    mediaDownloader.cancelDownload(id)
    onShowMessage("Download cancelled")
  }

  /** Resumes a paused/failed HTTP download via HTTP Range when partial bytes exist, or retries cleanly. */
  fun retryDownload(item: DownloadItemEntity) {
    if (isKillSwitchBlocking()) {
      onShowMessage("Blocked by VPN Kill Switch")
      return
    }
    scope.launch {
      if (item.url.startsWith("data:", ignoreCase = true) && MediaDownloader.parseDataUrl(item.url) == null) {
        onShowMessage("Blob/data download expired — please trigger it from the webpage again")
        return@launch
      }
      val referer = activeTabProvider().url.takeIf { it.startsWith("http") }
      mediaDownloader.resumeOrRetryDownload(item, referer)
      onShowMessage("Resuming download...")
    }
  }

  fun exportDownloadToDevice(item: DownloadItemEntity) {
    scope.launch {
      val ok = withContext(Dispatchers.IO) { mediaDownloader.exportToPublicDownloads(item) }
      onShowMessage(
        if (ok) "Saved to device Downloads/NetCruiser"
        else "Use Save As to choose a folder on this Android version"
      )
    }
  }

  fun saveDownloadAsUri(item: DownloadItemEntity, destUri: Uri) {
    scope.launch {
      val ok = withContext(Dispatchers.IO) { mediaDownloader.copyDownloadedFileToUri(item, destUri) }
      onShowMessage(
        if (ok) "Saved to selected device folder"
        else "Could not save file to selected location"
      )
    }
  }

  fun shareDownload(item: DownloadItemEntity) {
    mediaDownloader.shareDownloadedFile(item)
  }

  fun deleteDownload(item: DownloadItemEntity) {
    mediaDownloader.cancelDownload(item.id)
    scope.launch {
      runCatching {
        val file = File(item.localPath)
        file.delete()
        File(file.parentFile, "${file.name}.segmeta").delete()
      }
      repository.deleteDownload(item.id)
    }
  }
}
