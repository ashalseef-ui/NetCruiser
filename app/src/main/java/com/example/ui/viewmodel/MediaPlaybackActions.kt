package com.example.ui.viewmodel

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.example.browser.MediaSniffer
import com.example.data.DetectedMediaItem
import com.example.data.DownloadItemEntity
import com.example.data.MediaKind
import com.example.media.MediaDownloader
import com.example.media.MediaPlaybackManager
import java.io.File

/** Handles Media3 internal playback, external media queues, external player chooser intents, and URL sharing. */
internal class MediaPlaybackActions(
  private val app: Application,
  private val mediaManager: MediaPlaybackManager,
  private val mediaDownloader: MediaDownloader,
  private val onClearContextMenu: () -> Unit,
  private val onCloseSheet: () -> Unit,
  private val onShowMessage: (String) -> Unit,
) {
  fun playMediaUrlInternally(
    url: String,
    title: String?,
    kind: MediaKind?,
    pageUrl: String,
  ) {
    onClearContextMenu()
    onCloseSheet()
    val resolvedKind =
      kind
        ?: MediaSniffer.classifyUrl(url, pageUrl, title.orEmpty())?.kind
        ?: MediaKind.VIDEO
    val resolvedMime =
      when (resolvedKind) {
        MediaKind.AUDIO -> "audio/*"
        MediaKind.STREAM_HLS -> "application/x-mpegURL"
        MediaKind.STREAM_DASH -> "application/dash+xml"
        else -> "video/mp4"
      }
    val item =
      DetectedMediaItem(
        url = url,
        title =
          title?.takeIf { it.isNotBlank() }
            ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "Web Media" },
        kind = resolvedKind,
        mimeType = resolvedMime,
        sourcePageUrl = pageUrl,
      )
    mediaManager.playMedia(item)
  }

  fun playExternalMediaItem(item: DetectedMediaItem) {
    onClearContextMenu()
    onCloseSheet()
    mediaManager.playMedia(item)
  }

  fun openMediaUrlExternally(
    url: String,
    title: String?,
    kind: MediaKind?,
    pageUrl: String,
  ) {
    onClearContextMenu()
    val resolvedKind =
      kind
        ?: MediaSniffer.classifyUrl(url, pageUrl, title.orEmpty())?.kind
        ?: MediaKind.VIDEO
    val item =
      DetectedMediaItem(
        url = url,
        title = title?.takeIf { it.isNotBlank() } ?: "Web Media",
        kind = resolvedKind,
        mimeType = if (resolvedKind == MediaKind.AUDIO) "audio/*" else "video/*",
        sourcePageUrl = pageUrl,
      )
    openInExternalPlayer(item)
  }

  fun shareUrl(url: String, title: String? = null) {
    onClearContextMenu()
    val trimmed = url.trim()
    if (trimmed.isBlank()) return
    val intent =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, trimmed)
      }
    val chooser =
      Intent.createChooser(intent, "Share link").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    runCatching { app.startActivity(chooser) }
  }

  fun playDetectedMedia(item: DetectedMediaItem) {
    onCloseSheet()
    mediaManager.playMedia(item)
  }

  fun playLocalMediaUri(uri: Uri, title: String, isVideo: Boolean) {
    onCloseSheet()
    val item =
      DetectedMediaItem(
        url = uri.toString(),
        title = title,
        kind = if (isVideo) MediaKind.VIDEO else MediaKind.AUDIO,
        mimeType = if (isVideo) "video/*" else "audio/*",
        sourcePageUrl = "Device Storage",
      )
    mediaManager.playMedia(item)
  }

  fun playLocalMediaQueue(entries: List<Triple<Uri, String, Boolean>>) {
    if (entries.isEmpty()) return
    onCloseSheet()
    val queue =
      entries.map { (uri, title, isVideo) ->
        DetectedMediaItem(
          url = uri.toString(),
          title = title,
          kind = if (isVideo) MediaKind.VIDEO else MediaKind.AUDIO,
          mimeType = if (isVideo) "video/*" else "audio/*",
          sourcePageUrl = "Device Storage",
        )
      }
    mediaManager.playQueue(queue, 0)
    if (queue.size > 1) {
      onShowMessage("Playing ${queue.size} queued external media files")
    }
  }

  fun playDownloadedFile(download: DownloadItemEntity) {
    val file = File(download.localPath)
    if (!file.exists()) {
      onShowMessage("Downloaded file is no longer available")
      return
    }
    val isAudio = download.mimeType.startsWith("audio/")
    val item =
      DetectedMediaItem(
        url = Uri.fromFile(file).toString(),
        title = download.fileName,
        kind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
        mimeType = download.mimeType,
        sourcePageUrl = download.url,
      )
    onCloseSheet()
    mediaManager.playMedia(item)
  }

  fun openInExternalPlayer(item: DetectedMediaItem) {
    val currentMediaState = mediaManager.uiState.value
    val isSameAsActive = currentMediaState.activeMedia?.url == item.url
    val startPositionMs = if (isSameAsActive) currentMediaState.positionMs else 0L
    if (currentMediaState.isPlaying) {
      mediaManager.togglePlayPause()
    }
    val rawUrl = item.url.trim()
    val targetUri: Uri
    var grantRead = false
    if (rawUrl.startsWith("file://")) {
      val path = rawUrl.toUri().path
      val file = path?.let(::File)
      if (file == null || !file.exists()) {
        onShowMessage("Local file is no longer available")
        return
      }
      targetUri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
      grantRead = true
    } else {
      targetUri = rawUrl.toUri()
      grantRead = rawUrl.startsWith("content://")
    }

    val mime =
      when {
        item.kind == MediaKind.AUDIO ->
          item.mimeType.takeIf { it.startsWith("audio/") } ?: "audio/*"
        item.kind == MediaKind.STREAM_HLS -> "application/x-mpegURL"
        item.kind == MediaKind.STREAM_DASH -> "application/dash+xml"
        item.mimeType.isNotBlank() && item.mimeType != "application/octet-stream" -> item.mimeType
        else -> "video/*"
      }

    launchExternalPlayerIntent(
      uri = targetUri,
      mimeType = mime,
      title = item.title,
      grantReadPermission = grantRead,
      startPositionMs = startPositionMs,
    )
  }

  fun openDownloadInExternalPlayer(download: DownloadItemEntity) {
    val file = File(download.localPath)
    if (!file.exists()) {
      onShowMessage("Downloaded file is no longer available")
      return
    }
    val contentUri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    val mime =
      when {
        download.mimeType.startsWith("audio/") -> download.mimeType
        download.mimeType.startsWith("video/") -> download.mimeType
        download.fileName.endsWith(".mp3", true) || download.fileName.endsWith(".m4a", true) -> "audio/*"
        else -> "video/*"
      }
    launchExternalPlayerIntent(contentUri, mime, download.fileName, grantReadPermission = true)
  }

  fun openDownloadedFile(download: DownloadItemEntity) {
    val file = File(download.localPath)
    if (!file.exists()) {
      onShowMessage("Downloaded file is no longer available")
      return
    }
    if (!mediaDownloader.openDownloadedFile(download)) {
      onShowMessage("No installed app found to open ${download.fileName}")
    }
  }

  fun openDirectUrlInExternalPlayer(rawUrl: String) {
    val trimmed = rawUrl.trim()
    val validScheme =
      trimmed.startsWith("http://", true) ||
        trimmed.startsWith("https://", true) ||
        trimmed.startsWith("content://", true)
    if (!validScheme) {
      onShowMessage("Enter a valid http://, https://, or content:// media link")
      return
    }
    val item =
      MediaSniffer.classifyUrl(trimmed, "Direct URL", "External Stream")
        ?: DetectedMediaItem(
          url = trimmed,
          title = "External Media Stream",
          kind = MediaKind.VIDEO,
          mimeType = "video/*",
          sourcePageUrl = "Direct URL",
        )
    openInExternalPlayer(item)
  }

  private fun launchExternalPlayerIntent(
    uri: Uri,
    mimeType: String,
    title: String,
    grantReadPermission: Boolean,
    startPositionMs: Long = 0L,
  ) {
    val primaryIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        putExtra("title", title)
        if (startPositionMs > 0L) {
          putExtra("position", startPositionMs.toInt())
        }
        if (grantReadPermission) {
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          clipData = ClipData.newRawUri(title, uri)
        }
      }
    val fallbackMime = if (mimeType.startsWith("audio/")) "audio/*" else "video/*"
    val fallbackIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, fallbackMime)
        putExtra("title", title)
        if (startPositionMs > 0L) {
          putExtra("position", startPositionMs.toInt())
        }
        if (grantReadPermission) {
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          clipData = ClipData.newRawUri(title, uri)
        }
      }

    val pm = app.packageManager
    val resolvedIntent =
      when {
        primaryIntent.resolveActivity(pm) != null -> primaryIntent
        fallbackIntent.resolveActivity(pm) != null -> fallbackIntent
        else -> primaryIntent
      }

    try {
      val chooser =
        Intent.createChooser(resolvedIntent, "Play \"$title\" with").apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          if (grantReadPermission) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(title, uri)
          }
        }
      app.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
      onShowMessage("No external video/audio player app found on device")
    } catch (_: Exception) {
      onShowMessage("Unable to open external player for this link")
    }
  }
}
