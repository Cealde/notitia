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
        val blocked = prefs.cutInternetAccess.first()
        AppUpdateChecker.internetAccessBlocked = blocked
        if (blocked) {
            return Result.success()
        }
        val dismissedTag = prefs.dismissedUpdateTag.first()
        val updateNotifEnabled = prefs.updateNotificationsEnabled.first()
        val lastNotifiedTag = prefs.lastNotifiedUpdateTag.first()

        return when (val result = AppUpdateChecker.checkForUpdate()) {
            is UpdateCheckResult.UpdateAvailable -> {
                prefs.setLastUpdateCheckMillis(System.currentTimeMillis())
                if (updateNotifEnabled &&
                    result.info.tagName != dismissedTag &&
                    result.info.tagName != lastNotifiedTag
                ) {
                    AppUpdateNotifier.notifyUpdateAvailable(applicationContext, result.info)
                    prefs.setLastNotifiedUpdateTag(result.info.tagName)
                }
                Result.success()
            }
            is UpdateCheckResult.UpToDate,
            is UpdateCheckResult.NoReleasesYet,
            is UpdateCheckResult.InternetBlocked -> {
                if (result !is UpdateCheckResult.InternetBlocked) {
                    prefs.setLastUpdateCheckMillis(System.currentTimeMillis())
                }
                Result.success()
            }
            is UpdateCheckResult.Error -> Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "notitia_github_update_check"

        fun schedulePeriodicCheck(context: Context) {
            if (AppUpdateChecker.internetAccessBlocked) {
                cancelPeriodicCheck(context)
                return
            }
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

        fun cancelPeriodicCheck(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
