package com.notitia.app.domain.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.notitia.app.NotitiaApplication
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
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

        val outcome = when (val result = AppUpdateChecker.checkForUpdate()) {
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

        // Schedule the next daily 6:00 AM / 4:30 PM check slot
        if (outcome == Result.success() && !AppUpdateChecker.internetAccessBlocked) {
            scheduleNextDailyCheck(applicationContext)
        }
        return outcome
    }

    companion object {
        private const val LEGACY_PERIODIC_WORK_NAME = "notitia_github_update_check"
        private const val DAILY_SLOT_WORK_NAME = "notitia_github_update_daily_slot"
        private val CHECK_TIMES = listOf(
            LocalTime.of(6, 0),   // 6:00 AM
            LocalTime.of(16, 30)  // 4:30 PM
        )

        fun computeNextCheckDelayMillis(now: LocalDateTime = LocalDateTime.now()): Long {
            val todayCandidates = CHECK_TIMES.map { now.toLocalDate().atTime(it) }
            val nextTarget = todayCandidates.firstOrNull { it.isAfter(now) }
                ?: now.toLocalDate().plusDays(1).atTime(CHECK_TIMES.first())
            return Duration.between(now, nextTarget).toMillis().coerceAtLeast(60_000L)
        }

        fun scheduleNextDailyCheck(context: Context) {
            if (AppUpdateChecker.internetAccessBlocked) {
                cancelPeriodicCheck(context)
                return
            }
            val delayMs = computeNextCheckDelayMillis()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<AppUpdateWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .build()
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
            wm.enqueueUniqueWork(
                DAILY_SLOT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun schedulePeriodicCheck(context: Context) {
            scheduleNextDailyCheck(context)
        }

        fun cancelPeriodicCheck(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(DAILY_SLOT_WORK_NAME)
        }
    }
}
