package com.notitia.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.notitia.app.R
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.domain.reminder.ClassRingerScheduler
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.LiveProgressNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveClassProgressService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!LiveProgressNotifier.canPost(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Immediately enter foreground cleanly on Android 8+/14+ before doing DB work
        val placeholder = NotificationCompat.Builder(this, DeadlineReminderScheduler.LIVE_PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Notitia Live Schedule")
            .setContentText("Syncing current class progress...")
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    LiveProgressNotifier.LIVE_NOTIFICATION_ID,
                    placeholder,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(LiveProgressNotifier.LIVE_NOTIFICATION_ID, placeholder)
            }
        }.isSuccess

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        startTickerLoop()
        return START_STICKY
    }

    private fun startTickerLoop() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val (mode, progress) = runCatching {
                    LiveProgressNotifier.computeCurrentLiveProgress(applicationContext)
                }.getOrDefault(LiveProgressDisplayMode.OFF to null)

                if (mode == LiveProgressDisplayMode.OFF || !LiveProgressNotifier.isActiveSchoolWindow(progress) || progress == null) {
                    LiveProgressNotifier.cancel(applicationContext)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }

                val notif = LiveProgressNotifier.buildLiveNotification(applicationContext, mode, progress)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        startForeground(
                            LiveProgressNotifier.LIVE_NOTIFICATION_ID,
                            notif,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        )
                    } else {
                        startForeground(LiveProgressNotifier.LIVE_NOTIFICATION_ID, notif)
                    }
                }
                runCatching { ClassRingerScheduler.syncAndScheduleNext(applicationContext) }
                delay(15_000L)
            }
        }
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
