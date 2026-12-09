package com.example.browser.ublock

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.NetCruiserApp
import com.example.data.NetCruiserPreferences
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

/**
 * Background WorkManager worker refreshing checksum-verified adblock filter lists on unmetered
 * networks without requiring an app update.
 */
class FilterListUpdateWorker(
  appContext: Context,
  workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    val app = applicationContext as? NetCruiserApp
    val speedEngine = app?.speedEngine
    if (speedEngine?.isKillSwitchBlocking == true) {
      return Result.retry()
    }

    val prefs = NetCruiserPreferences(applicationContext)
    val settings = prefs.settings.first()
    if (!settings.ublockEnabled) {
      return Result.success()
    }

    val manifestUrl =
      inputData.getString(KEY_MANIFEST_URL)?.takeIf { it.isNotBlank() }
        ?: settings.filterListManifestUrl.ifBlank { FilterListUpdater.DEFAULT_MANIFEST_URL }
    val isKillSwitchBlocking = { (applicationContext as? NetCruiserApp)?.speedEngine?.isKillSwitchBlocking == true }
    val okHttpClient =
      speedEngine?.okHttpClient
        ?: OkHttpClient.Builder()
          .addInterceptor { chain ->
            if (isKillSwitchBlocking()) {
              throw IOException("Blocked by NetCruiser VPN Kill Switch")
            }
            chain.proceed(chain.request())
          }
          .build()

    return when (val result = FilterListUpdater.checkAndUpdateFromManifest(applicationContext, okHttpClient, manifestUrl)) {
      is FilterUpdateResult.Updated -> {
        prefs.recordFilterListUpdate(
          manifestUrl = manifestUrl,
          version = result.version,
          updatedAtMs = System.currentTimeMillis(),
        )
        Result.success()
      }
      is FilterUpdateResult.AlreadyUpToDate -> Result.success()
      is FilterUpdateResult.Failed -> {
        if (runAttemptCount < 2) Result.retry() else Result.failure()
      }
    }
  }

  companion object {
    const val KEY_MANIFEST_URL = "manifest_url"
    private const val PERIODIC_WORK_NAME = "netcruiser_filter_list_update"

    fun schedulePeriodic(context: Context) {
      val constraints =
        Constraints.Builder()
          .setRequiredNetworkType(NetworkType.UNMETERED)
          .setRequiresBatteryNotLow(true)
          .build()
      val request =
        PeriodicWorkRequestBuilder<FilterListUpdateWorker>(24L, TimeUnit.HOURS)
          .setConstraints(constraints)
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
          .build()
      runCatching {
        WorkManager.getInstance(context)
          .enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
          )
      }
    }
  }
}
