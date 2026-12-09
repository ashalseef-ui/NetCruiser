package com.example.media

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.work.WorkManager
import com.example.data.BrowserRepository
import com.example.data.DownloadItemEntity
import com.example.data.DownloadStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Coordinates WorkManager-backed persistent download queues, multi-connection HTTP Range
 * segmented transfers, single-stream HTTP Range resume, RFC 2397 `data:` decoding, and
 * adaptive HLS/DASH stream MP4 exports.
 */
class MediaDownloader(
  private val context: Context,
  private val okHttpClient: OkHttpClient,
  private val repository: BrowserRepository,
  private val scope: CoroutineScope,
  maxSegments: Int = SegmentedDownloader.DEFAULT_MAX_SEGMENTS,
  minSegmentedBytes: Long = SegmentedDownloader.DEFAULT_MIN_SEGMENTED_BYTES,
  private val isKillSwitchBlocking: () -> Boolean = { false },
) {
  private val activeJobs = ConcurrentHashMap<Long, Job>()
  private val exportHelper = MediaExportHelper(context)
  private val segmentedDownloader =
    SegmentedDownloader(
      okHttpClient = okHttpClient,
      maxSegments = maxSegments,
      minSegmentedBytes = minSegmentedBytes,
    )
  private val transport =
    DownloadTransport(
      okHttpClient = okHttpClient,
      repository = repository,
      segmentedDownloader = segmentedDownloader,
      exportHelper = exportHelper,
      resolveDownloadDirectory = ::resolveDownloadDirectory,
    )
  private val adaptiveExporter =
    AdaptiveStreamExporter(
      context = context,
      okHttpClient = okHttpClient,
      repository = repository,
      scope = scope,
      exportHelper = exportHelper,
      resolveUniqueFile = DownloadFileNaming::uniqueTargetFile,
    )

  fun enqueueDownload(
    url: String,
    suggestedFileName: String? = null,
    mimeType: String = "application/octet-stream",
    referer: String? = null,
    contentDisposition: String? = null,
  ) {
    val trimmedUrl = url.trim()
    val isHttp = trimmedUrl.startsWith("http://", true) || trimmedUrl.startsWith("https://", true)
    val isDataUrl = trimmedUrl.startsWith("data:", ignoreCase = true)
    if (!isHttp && !isDataUrl) return
    if (isHttp && isKillSwitchBlocking()) return

    if (isDataUrl) {
      enqueueDataUrlDownload(trimmedUrl, suggestedFileName, mimeType, contentDisposition)
      return
    }

    val lowerUrl = trimmedUrl.lowercase(Locale.US)
    val cleanMime = DownloadFileNaming.normalizeMimeType(mimeType)
    val isHls = lowerUrl.contains(".m3u8") || cleanMime.equals("application/x-mpegurl", true)
    val isDash = lowerUrl.contains(".mpd") || cleanMime.equals("application/dash+xml", true)
    val isAdaptiveStream = isHls || isDash

    val guessedName =
      if (!suggestedFileName.isNullOrBlank()) {
        DownloadFileNaming.ensureFileExtension(suggestedFileName, cleanMime, isAdaptiveStream)
      } else {
        DownloadFileNaming.guessDownloadFileName(
          trimmedUrl,
          contentDisposition,
          cleanMime,
          isAdaptiveStream,
        )
      }
    val resolvedName = DownloadFileNaming.sanitizeFileNamePreservingExtension(guessedName)
    val resolvedMime =
      if (isAdaptiveStream) "video/mp4"
      else DownloadFileNaming.resolveMimeType(resolvedName, cleanMime)
    val hadExplicitName = !suggestedFileName.isNullOrBlank() || !contentDisposition.isNullOrBlank()

    scope.launch(Dispatchers.IO) {
      val downloadDir = resolveDownloadDirectory()
      val targetFile = DownloadFileNaming.uniqueTargetFile(downloadDir, resolvedName)
      val id =
        repository.insertDownload(
          DownloadItemEntity(
            url = trimmedUrl,
            fileName = targetFile.name,
            localPath = targetFile.absolutePath,
            mimeType = resolvedMime,
            status = DownloadStatus.QUEUED.name,
          )
        )
      scheduleDownloadExecution(
        id = id,
        trimmedUrl = trimmedUrl,
        isAdaptiveStream = isAdaptiveStream,
        isHls = isHls,
        targetFile = targetFile,
        resolvedMime = resolvedMime,
        hadExplicitName = hadExplicitName,
        referer = referer,
        resumePartial = false,
      )
    }
  }

  /**
   * Resumes a paused/failed HTTP download via per-chunk `.segmeta` or single-stream HTTP `Range`
   * when partial state exists on disk, or restarts cleanly if adaptive or missing on disk.
   */
  fun resumeOrRetryDownload(item: DownloadItemEntity, referer: String? = null) {
    if (isKillSwitchBlocking()) return
    val trimmedUrl = item.url.trim()
    val lowerUrl = trimmedUrl.lowercase(Locale.US)
    val cleanMime = DownloadFileNaming.normalizeMimeType(item.mimeType)
    val isHls = lowerUrl.contains(".m3u8") || cleanMime.equals("application/x-mpegurl", true)
    val isDash = lowerUrl.contains(".mpd") || cleanMime.equals("application/dash+xml", true)
    val isAdaptiveStream = isHls || isDash
    val partialFile = item.localPath.takeIf { it.isNotBlank() }?.let(::File)
    val hasPartialSegments = partialFile != null && SegmentedDownloader.segMetaFileFor(partialFile).exists()
    val hasPartialSingle = partialFile != null && partialFile.exists() && partialFile.length() > 0L

    if (isAdaptiveStream || (!hasPartialSegments && !hasPartialSingle)) {
      scope.launch(Dispatchers.IO) {
        repository.deleteDownload(item.id)
        enqueueDownload(
          url = trimmedUrl,
          suggestedFileName = item.fileName,
          mimeType = item.mimeType,
          referer = referer,
        )
      }
      return
    }

    activeJobs.remove(item.id)?.cancel()
    val resolvedPartial = partialFile
    scope.launch(Dispatchers.IO) {
      val savedBytes =
        SegmentedDownloader.readSavedProgressBytes(resolvedPartial)
          ?: resolvedPartial.length().coerceAtLeast(0L)
      repository.updateDownloadProgress(
        id = item.id,
        downloaded = savedBytes,
        total = item.totalBytes,
        status = DownloadStatus.QUEUED,
        localPath = resolvedPartial.absolutePath,
      )
      scheduleDownloadExecution(
        id = item.id,
        trimmedUrl = trimmedUrl,
        isAdaptiveStream = false,
        isHls = false,
        targetFile = resolvedPartial,
        resolvedMime = DownloadFileNaming.resolveMimeType(item.fileName, item.mimeType),
        hadExplicitName = true,
        referer = referer,
        resumePartial = true,
      )
    }
  }

  /**
   * Reconciles orphaned `DOWNLOADING`/`QUEUED` records left behind if the OS killed the app process,
   * re-enqueuing resumable HTTP transfers or finalizing expired data URLs cleanly.
   */
  suspend fun recoverInterruptedDownloads() {
    if (isKillSwitchBlocking()) return
    val orphaned = repository.getActiveDownloadsSnapshot()
    if (orphaned.isEmpty()) return

    orphaned.forEach { item ->
      if (activeJobs.containsKey(item.id)) return@forEach
      val hasActiveWorker =
        runCatching {
          WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(MediaDownloadWorker.uniqueWorkName(item.id))
            .get()
            .any { !it.state.isFinished }
        }.getOrDefault(false)
      if (hasActiveWorker) return@forEach

      val targetFile =
        item.localPath.takeIf { it.isNotBlank() }?.let(::File)
          ?: DownloadFileNaming.uniqueTargetFile(resolveDownloadDirectory(), item.fileName)

      if (item.url.startsWith("data:", ignoreCase = true)) {
        repository.updateDownloadProgress(
          id = item.id,
          downloaded = 0L,
          total = item.totalBytes,
          status = DownloadStatus.FAILED,
          localPath = targetFile.absolutePath,
        )
        return@forEach
      }

      val lowerUrl = item.url.lowercase(Locale.US)
      val cleanMime = DownloadFileNaming.normalizeMimeType(item.mimeType)
      val isHls = lowerUrl.contains(".m3u8") || cleanMime.equals("application/x-mpegurl", true)
      val isDash = lowerUrl.contains(".mpd") || cleanMime.equals("application/dash+xml", true)
      val isAdaptive = isHls || isDash
      val savedBytes =
        SegmentedDownloader.readSavedProgressBytes(targetFile)
          ?: if (targetFile.exists()) targetFile.length().coerceAtLeast(0L) else 0L

      repository.updateDownloadProgress(
        id = item.id,
        downloaded = savedBytes,
        total = item.totalBytes,
        status = DownloadStatus.QUEUED,
        localPath = targetFile.absolutePath,
      )
      scheduleDownloadExecution(
        id = item.id,
        trimmedUrl = item.url.trim(),
        isAdaptiveStream = isAdaptive,
        isHls = isHls,
        targetFile = targetFile,
        resolvedMime = DownloadFileNaming.resolveMimeType(item.fileName, item.mimeType),
        hadExplicitName = true,
        referer = null,
        resumePartial = savedBytes > 0L && !isAdaptive,
      )
    }
  }

  private fun scheduleDownloadExecution(
    id: Long,
    trimmedUrl: String,
    isAdaptiveStream: Boolean,
    isHls: Boolean,
    targetFile: File,
    resolvedMime: String,
    hadExplicitName: Boolean,
    referer: String?,
    resumePartial: Boolean,
  ) {
    val queuedInWorkManager =
      MediaDownloadWorker.enqueueOrFallback(
        context = context,
        downloadId = id,
        url = trimmedUrl,
        targetPath = targetFile.absolutePath,
        mimeType = resolvedMime,
        isAdaptive = isAdaptiveStream,
        isHls = isHls,
        hadExplicitName = hadExplicitName,
        referer = referer,
        resumePartial = resumePartial,
      )
    if (!queuedInWorkManager) {
      scope.launchDownloadJob(
        id = id,
        trimmedUrl = trimmedUrl,
        isAdaptiveStream = isAdaptiveStream,
        isHls = isHls,
        targetFile = targetFile,
        resolvedMime = resolvedMime,
        hadExplicitName = hadExplicitName,
        referer = referer,
        resumePartial = resumePartial,
      )
    }
  }

  /**
   * Executes a queued download synchronously inside either [MediaDownloadWorker] or an
   * in-process fallback job. Throws on failure so WorkManager can apply backoff/retry logic.
   */
  internal suspend fun executeWorkerDownload(
    id: Long,
    trimmedUrl: String,
    isAdaptiveStream: Boolean,
    isHls: Boolean,
    targetFile: File,
    resolvedMime: String,
    hadExplicitName: Boolean,
    referer: String?,
    resumePartial: Boolean,
    onProgressUpdate: suspend (file: File, downloaded: Long, total: Long, streams: Int) -> Unit = { _, _, _, _ -> },
  ) {
    if (isKillSwitchBlocking()) {
      throw IOException("Blocked by NetCruiser VPN Kill Switch")
    }
    if (isAdaptiveStream) {
      adaptiveExporter.downloadAdaptiveStreamAsMp4(
        id = id,
        playlistUrl = trimmedUrl,
        isHls = isHls,
        targetFile = targetFile,
        referer = referer,
        onByteRangeMp4Fallback = { mp4Url, outFile ->
          transport.downloadDirectFile(
            id = id,
            url = mp4Url,
            initialTargetFile = outFile,
            initialMimeType = "video/mp4",
            hadExplicitName = true,
            referer = referer,
            allowResume = false,
            onProgressUpdate = onProgressUpdate,
          )
        },
      )
    } else {
      transport.downloadDirectFile(
        id = id,
        url = trimmedUrl,
        initialTargetFile = targetFile,
        initialMimeType = resolvedMime,
        hadExplicitName = hadExplicitName,
        referer = referer,
        allowResume = resumePartial,
        onProgressUpdate = onProgressUpdate,
      )
    }
  }

  private fun CoroutineScope.launchDownloadJob(
    id: Long,
    trimmedUrl: String,
    isAdaptiveStream: Boolean,
    isHls: Boolean,
    targetFile: File,
    resolvedMime: String,
    hadExplicitName: Boolean,
    referer: String?,
    resumePartial: Boolean,
  ) {
    val job =
      launch(Dispatchers.IO) {
        try {
          repository.updateDownloadProgress(
            id = id,
            downloaded = SegmentedDownloader.readSavedProgressBytes(targetFile) ?: 0L,
            total = -1L,
            status = DownloadStatus.DOWNLOADING,
            localPath = targetFile.absolutePath,
          )
          executeWorkerDownload(
            id = id,
            trimmedUrl = trimmedUrl,
            isAdaptiveStream = isAdaptiveStream,
            isHls = isHls,
            targetFile = targetFile,
            resolvedMime = resolvedMime,
            hadExplicitName = hadExplicitName,
            referer = referer,
            resumePartial = resumePartial,
          )
        } catch (_: CancellationException) {
          runCatching { targetFile.delete() }
          SegmentedDownloader.cleanupMetaFile(targetFile)
          repository.updateDownloadProgress(
            id = id,
            downloaded = 0L,
            total = -1L,
            status = DownloadStatus.CANCELLED,
            localPath = targetFile.absolutePath,
          )
        } catch (_: Exception) {
          val savedBytes =
            SegmentedDownloader.readSavedProgressBytes(targetFile)
              ?: if (targetFile.exists()) targetFile.length().coerceAtLeast(0L) else 0L
          repository.updateDownloadProgress(
            id = id,
            downloaded = savedBytes,
            total = -1L,
            status = DownloadStatus.FAILED,
            localPath = targetFile.absolutePath,
          )
          exportHelper.postDownloadNotification(
            id,
            targetFile.name,
            "Download interrupted — tap Resume",
            ongoing = false,
          )
        } finally {
          activeJobs.remove(id)
        }
      }
    activeJobs[id] = job
  }

  private fun enqueueDataUrlDownload(
    dataUrl: String,
    suggestedFileName: String?,
    mimeType: String,
    contentDisposition: String?,
  ) {
    scope.launch(Dispatchers.IO) {
      val decoded = parseDataUrl(dataUrl) ?: return@launch
      val resolvedMime =
        DownloadFileNaming.resolveMimeType(
          fileName = suggestedFileName.orEmpty(),
          rawMimeType = decoded.mimeType.ifBlank { mimeType },
        )
      val rawName =
        suggestedFileName?.takeIf { it.isNotBlank() }
          ?: DownloadFileNaming.parseDispositionFileName(contentDisposition)
          ?: "NetCruiser_file_${System.currentTimeMillis() % 100_000}"
      val ensured =
        DownloadFileNaming.ensureFileExtension(rawName, resolvedMime, isAdaptiveStream = false)
      val finalName = DownloadFileNaming.sanitizeFileNamePreservingExtension(ensured)
      val downloadDir = resolveDownloadDirectory()
      val targetFile = DownloadFileNaming.uniqueTargetFile(downloadDir, finalName)

      val id =
        repository.insertDownload(
          DownloadItemEntity(
            url = dataUrl.take(256),
            fileName = targetFile.name,
            localPath = targetFile.absolutePath,
            mimeType = resolvedMime,
            totalBytes = decoded.bytes.size.toLong(),
            status = DownloadStatus.DOWNLOADING.name,
          )
        )

      try {
        FileOutputStream(targetFile).use { out ->
          out.write(decoded.bytes)
          out.flush()
        }
        val exported = exportHelper.exportFileToPublicDownloads(targetFile, targetFile.name, resolvedMime)
        repository.updateDownloadProgress(
          id = id,
          downloaded = decoded.bytes.size.toLong(),
          total = decoded.bytes.size.toLong(),
          status = DownloadStatus.COMPLETED,
          localPath = targetFile.absolutePath,
        )
        exportHelper.postDownloadNotification(
          id = id,
          title = targetFile.name,
          message =
            if (exported) "Saved to Downloads/NetCruiser/${targetFile.name}"
            else "Saved inside NetCruiser (use Save As to export)",
          ongoing = false,
          targetFile = targetFile,
          mimeType = resolvedMime,
        )
      } catch (_: Exception) {
        repository.updateDownloadProgress(
          id = id,
          downloaded = 0L,
          total = -1L,
          status = DownloadStatus.FAILED,
          localPath = targetFile.absolutePath,
        )
      }
    }
  }

  private fun resolveDownloadDirectory(): File {
    val dir =
      context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: File(context.filesDir, "downloads")
    if (!dir.exists()) dir.mkdirs()
    return dir
  }

  fun cancelDownload(id: Long) {
    MediaDownloadWorker.userCancelledIds.add(id)
    activeJobs.remove(id)?.cancel()
    runCatching { WorkManager.getInstance(context).cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(id)) }
    scope.launch(Dispatchers.IO) {
      val existing = repository.getDownloadById(id)
      if (existing != null) {
        if (existing.localPath.isNotBlank()) {
          val file = File(existing.localPath)
          runCatching { file.delete() }
          SegmentedDownloader.cleanupMetaFile(file)
        }
        repository.updateDownloadProgress(
          id = id,
          downloaded = 0L,
          total = -1L,
          status = DownloadStatus.CANCELLED,
          localPath = existing.localPath,
        )
      }
    }
  }

  fun cancelAllDownloads() {
    val jobs = activeJobs.values.toList()
    activeJobs.clear()
    jobs.forEach { it.cancel() }
    runCatching { WorkManager.getInstance(context).cancelAllWorkByTag(MediaDownloadWorker.WORK_TAG) }
  }

  fun exportToPublicDownloads(item: DownloadItemEntity): Boolean =
    exportHelper.exportToPublicDownloads(item)

  fun copyDownloadedFileToUri(item: DownloadItemEntity, destUri: Uri): Boolean =
    exportHelper.copyDownloadedFileToUri(item, destUri)

  fun openDownloadedFile(item: DownloadItemEntity): Boolean =
    exportHelper.openDownloadedFile(item)

  fun shareDownloadedFile(item: DownloadItemEntity) =
    exportHelper.shareDownloadedFile(item)

  companion object {
    const val MAX_DATA_URL_BYTES = DataUrlDecoder.MAX_DATA_URL_BYTES

    fun buildResumeRequest(url: String, referer: String?, existingBytes: Long): Request =
      DownloadTransport.buildResumeRequest(url, referer, existingBytes)

    fun parseContentRangeTotalBytes(
      contentRange: String?,
      existingBytes: Long,
      remainingLength: Long,
    ): Long = DownloadTransport.parseContentRangeTotalBytes(contentRange, existingBytes, remainingLength)

    fun normalizeMimeType(rawMime: String?): String = DownloadFileNaming.normalizeMimeType(rawMime)

    fun resolveMimeType(fileName: String, rawMimeType: String?): String =
      DownloadFileNaming.resolveMimeType(fileName, rawMimeType)

    fun parseDispositionFileName(contentDisposition: String?): String? =
      DownloadFileNaming.parseDispositionFileName(contentDisposition)

    fun ensureFileExtension(name: String, mimeType: String?, isAdaptiveStream: Boolean): String =
      DownloadFileNaming.ensureFileExtension(name, mimeType, isAdaptiveStream)

    fun guessDownloadFileName(
      url: String,
      contentDisposition: String?,
      mimeType: String?,
      isAdaptiveStream: Boolean,
    ): String = DownloadFileNaming.guessDownloadFileName(url, contentDisposition, mimeType, isAdaptiveStream)

    fun sanitizeFileNamePreservingExtension(raw: String): String =
      DownloadFileNaming.sanitizeFileNamePreservingExtension(raw)

    fun parseDataUrl(dataUrl: String): DecodedDataUrl? = DataUrlDecoder.parse(dataUrl)
  }
}
