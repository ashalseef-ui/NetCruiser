package com.example.media

import com.example.browser.MediaSniffer
import com.example.data.BrowserRepository
import com.example.data.DownloadStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Executes direct HTTP file transfers using multi-connection Range segmentation when supported
 * by the origin server, falling back cleanly to single-stream Range resume and finalizing exports.
 */
internal class DownloadTransport(
  private val okHttpClient: OkHttpClient,
  private val repository: BrowserRepository,
  private val segmentedDownloader: SegmentedDownloader,
  private val exportHelper: MediaExportHelper,
  private val resolveDownloadDirectory: () -> File,
) {
  suspend fun downloadDirectFile(
    id: Long,
    url: String,
    initialTargetFile: File,
    initialMimeType: String,
    hadExplicitName: Boolean = true,
    referer: String?,
    allowResume: Boolean = false,
    onProgressUpdate: suspend (File, Long, Long, Int) -> Unit = { _, _, _, _ -> },
  ) {
    val hasExistingSinglePartial =
      allowResume &&
        !SegmentedDownloader.segMetaFileFor(initialTargetFile).exists() &&
        initialTargetFile.exists() &&
        initialTargetFile.length() > 0L

    if (!hasExistingSinglePartial) {
      val probe = segmentedDownloader.probe(url, referer)
      if (segmentedDownloader.shouldUseSegmentedDownload(probe) && probe != null) {
        val (targetFile, resolvedFinalMime) =
          if (allowResume && SegmentedDownloader.segMetaFileFor(initialTargetFile).exists()) {
            initialTargetFile to DownloadFileNaming.resolveMimeType(initialTargetFile.name, initialMimeType)
          } else {
            resolveTargetFileAndMetadata(
              id = id,
              initialTargetFile = initialTargetFile,
              initialMimeType = initialMimeType,
              hadExplicitName = hadExplicitName,
              responseDisposition = probe.contentDisposition,
              responseContentType = DownloadFileNaming.normalizeMimeType(probe.contentType),
              finalRequestUrl = probe.finalUrl,
            )
          }

        val lastTrackedBytes = AtomicLong(0L)
        val segmentedResult =
          runCatching {
            segmentedDownloader.download(
              url = url,
              referer = referer,
              targetFile = targetFile,
              probe = probe,
              allowResume = allowResume,
            ) { downloaded, total, streams ->
              lastTrackedBytes.set(downloaded)
              repository.updateDownloadProgress(
                id = id,
                downloaded = downloaded,
                total = total,
                status = DownloadStatus.DOWNLOADING,
                localPath = targetFile.absolutePath,
              )
              onProgressUpdate(targetFile, downloaded, total, streams)
            }
          }

        if (segmentedResult.getOrDefault(false)) {
          finalizeCompletedFile(id, targetFile, resolvedFinalMime, probe.totalBytes)
          return
        }

        val err = segmentedResult.exceptionOrNull()
        if (err is CancellationException) throw err

        val savedOnDisk = SegmentedDownloader.readSavedProgressBytes(targetFile) ?: lastTrackedBytes.get()
        if (savedOnDisk > 0L) {
          throw (err ?: IOException("Segmented download interrupted at $savedOnDisk bytes"))
        }
        // Zero bytes written in segmented mode (e.g. host rejects concurrent ranges): fall back cleanly.
        runCatching { targetFile.delete() }
        SegmentedDownloader.cleanupMetaFile(targetFile)
      }
    }

    downloadDirectSingleStream(
      id = id,
      url = url,
      initialTargetFile = initialTargetFile,
      initialMimeType = initialMimeType,
      hadExplicitName = hadExplicitName,
      referer = referer,
      allowResume = allowResume,
      onProgressUpdate = onProgressUpdate,
    )
  }

  private suspend fun downloadDirectSingleStream(
    id: Long,
    url: String,
    initialTargetFile: File,
    initialMimeType: String,
    hadExplicitName: Boolean,
    referer: String?,
    allowResume: Boolean,
    onProgressUpdate: suspend (File, Long, Long, Int) -> Unit,
  ) {
    var attempt = 0
    var resetRangeAttempted = false
    while (true) {
      coroutineContext.ensureActive()
      val existingBytes =
        if ((allowResume || attempt > 0) && !resetRangeAttempted && initialTargetFile.exists()) {
          initialTargetFile.length().coerceAtLeast(0L)
        } else {
          0L
        }
      val request = buildResumeRequest(url, referer, existingBytes)

      try {
        val outcome =
          okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 416 && existingBytes > 0L && !resetRangeAttempted) {
              runCatching { initialTargetFile.delete() }
              resetRangeAttempted = true
              return@use SingleStreamOutcome.RetryImmediate
            }
            if (!response.isSuccessful || response.body == null) {
              if (response.code in RETRYABLE_HTTP_CODES) {
                throw RetryableDownloadException(response.code, "Transient server error (${response.code})")
              }
              throw IOException("Download failed (${response.code})")
            }

            val isResumed206 = existingBytes > 0L && response.code == 206
            val (targetFile, resolvedFinalMime) =
              if (isResumed206) {
                initialTargetFile to DownloadFileNaming.resolveMimeType(initialTargetFile.name, initialMimeType)
              } else {
                resolveTargetFileAndMetadata(
                  id = id,
                  initialTargetFile = initialTargetFile,
                  initialMimeType = initialMimeType,
                  hadExplicitName = hadExplicitName,
                  responseDisposition = response.header("Content-Disposition"),
                  responseContentType = DownloadFileNaming.normalizeMimeType(response.header("Content-Type")),
                  finalRequestUrl = response.request.url.toString(),
                )
              }

            val body = response.body!!
            val baseOffset = if (isResumed206) existingBytes else 0L
            val totalBytes =
              if (isResumed206) {
                parseContentRangeTotalBytes(
                  contentRange = response.header("Content-Range"),
                  existingBytes = existingBytes,
                  remainingLength = body.contentLength(),
                )
              } else {
                body.contentLength()
              }

            var downloadedBytes = baseOffset
            var lastReported = baseOffset
            val buffer = ByteArray(16 * 1024)

            body.byteStream().use { input ->
              FileOutputStream(targetFile, isResumed206).use { output ->
                while (true) {
                  coroutineContext.ensureActive()
                  val read = input.read(buffer)
                  if (read == -1) break
                  output.write(buffer, 0, read)
                  downloadedBytes += read
                  if (downloadedBytes - lastReported >= 65_536L) {
                    lastReported = downloadedBytes
                    repository.updateDownloadProgress(
                      id = id,
                      downloaded = downloadedBytes,
                      total = totalBytes,
                      status = DownloadStatus.DOWNLOADING,
                      localPath = targetFile.absolutePath,
                    )
                    onProgressUpdate(targetFile, downloadedBytes, totalBytes, 1)
                  }
                }
                output.flush()
              }
            }

            if (downloadedBytes <= 0L) {
              throw IOException("Empty download response")
            }

            finalizeCompletedFile(
              id = id,
              targetFile = targetFile,
              resolvedFinalMime = resolvedFinalMime,
              finalSizeBytes = if (totalBytes > 0L) totalBytes else downloadedBytes,
            )
            SingleStreamOutcome.Completed
          }

        if (outcome == SingleStreamOutcome.Completed) return
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (io: IOException) {
        if (attempt >= MAX_SINGLE_STREAM_RETRIES) throw io
        attempt++
        delay(SINGLE_STREAM_RETRY_BACKOFF_MS * attempt)
      }
    }
  }

  private enum class SingleStreamOutcome {
    Completed,
    RetryImmediate,
  }

  private suspend fun resolveTargetFileAndMetadata(
    id: Long,
    initialTargetFile: File,
    initialMimeType: String,
    hadExplicitName: Boolean,
    responseDisposition: String?,
    responseContentType: String,
    finalRequestUrl: String,
  ): Pair<File, String> {
    val effectiveMime =
      if (responseContentType.isNotBlank() && responseContentType != "application/octet-stream") {
        responseContentType
      } else {
        initialMimeType
      }

    var targetFile = initialTargetFile
    val headerFileName = DownloadFileNaming.parseDispositionFileName(responseDisposition)
    if (!headerFileName.isNullOrBlank()) {
      val cleaned =
        DownloadFileNaming.sanitizeFileNamePreservingExtension(
          DownloadFileNaming.ensureFileExtension(headerFileName, effectiveMime, isAdaptiveStream = false)
        )
      if (cleaned != targetFile.name) {
        targetFile =
          DownloadFileNaming.uniqueTargetFile(
            targetFile.parentFile ?: resolveDownloadDirectory(),
            cleaned,
          )
      }
    } else if (!hadExplicitName || targetFile.name.endsWith(".bin", ignoreCase = true)) {
      val guessed =
        DownloadFileNaming.guessDownloadFileName(finalRequestUrl, responseDisposition, effectiveMime, false)
      val cleaned = DownloadFileNaming.sanitizeFileNamePreservingExtension(guessed)
      if (cleaned != targetFile.name && !cleaned.endsWith(".bin", ignoreCase = true)) {
        targetFile =
          DownloadFileNaming.uniqueTargetFile(
            targetFile.parentFile ?: resolveDownloadDirectory(),
            cleaned,
          )
      }
    }

    val resolvedFinalMime = DownloadFileNaming.resolveMimeType(targetFile.name, effectiveMime)
    if (targetFile.name != initialTargetFile.name || resolvedFinalMime != initialMimeType) {
      repository.updateDownloadMetadata(
        id = id,
        fileName = targetFile.name,
        mimeType = resolvedFinalMime,
        localPath = targetFile.absolutePath,
      )
    }
    return targetFile to resolvedFinalMime
  }

  private suspend fun finalizeCompletedFile(
    id: Long,
    targetFile: File,
    resolvedFinalMime: String,
    finalSizeBytes: Long,
  ) {
    val actualSize = targetFile.length().takeIf { it > 0L } ?: finalSizeBytes
    val exportedToPublic =
      exportHelper.exportFileToPublicDownloads(targetFile, targetFile.name, resolvedFinalMime)

    repository.updateDownloadProgress(
      id = id,
      downloaded = actualSize,
      total = actualSize,
      status = DownloadStatus.COMPLETED,
      localPath = targetFile.absolutePath,
    )
    exportHelper.postDownloadNotification(
      id = id,
      title = targetFile.name,
      message =
        if (exportedToPublic) "Saved to Downloads/NetCruiser/${targetFile.name}"
        else "Saved inside NetCruiser (use Save As to export)",
      ongoing = false,
      targetFile = targetFile,
      mimeType = resolvedFinalMime,
    )
  }

  internal class RetryableDownloadException(val httpCode: Int, message: String) : IOException(message)

  companion object {
    private const val MAX_SINGLE_STREAM_RETRIES = 2
    private const val SINGLE_STREAM_RETRY_BACKOFF_MS = 600L
    private val RETRYABLE_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)

    fun isRetryableFailure(err: Throwable): Boolean =
      err is RetryableDownloadException || err is IOException || err.cause is IOException

    fun buildResumeRequest(url: String, referer: String?, existingBytes: Long): Request {
      val builder = MediaSniffer.buildBrowserRequestBuilder(url, referer)
      if (existingBytes > 0L) {
        builder.header("Range", "bytes=$existingBytes-")
      }
      return builder.build()
    }

    fun parseContentRangeTotalBytes(
      contentRange: String?,
      existingBytes: Long,
      remainingLength: Long,
    ): Long {
      val totalToken = contentRange?.substringAfterLast('/')?.trim()
      val parsedTotal = totalToken?.toLongOrNull()
      if (parsedTotal != null && parsedTotal > 0L) return parsedTotal
      return if (remainingLength > 0L) existingBytes + remainingLength else -1L
    }
  }
}
