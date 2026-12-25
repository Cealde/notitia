package com.notitia.app.domain.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.notitia.app.NotitiaApplication
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class AppUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NotitiaApplication ?: return Result.success()
        val prefs = app.container.userPreferences
        val dismissedTag = prefs.dismissedUpdateTag.first()

        return when (val result = AppUpdateChecker.checkForUpdate()) {
            is UpdateCheckResult.UpdateAvailable -> {
                prefs.setLastUpdateCheckMillis(System.currentTimeMillis())
                if (result.info.tagName != dismissedTag) {
                    AppUpdateNotifier.notifyUpdateAvailable(applicationContext, result.info)
                }
                Result.success()
            }
            is UpdateCheckResult.UpToDate,
            is UpdateCheckResult.NoReleasesYet -> {
                prefs.setLastUpdateCheckMillis(System.currentTimeMillis())
                Result.success()
            }
            is UpdateCheckResult.Error -> Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "notitia_github_update_check"

        fun schedulePeriodicCheck(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
