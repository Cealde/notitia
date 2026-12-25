package com.notitia.app.domain.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.notitia.app.R

object AppUpdateNotifier {
    const val CHANNEL_ID = "notitia_app_updates_v1"
    private const val NOTIFICATION_ID = 9001

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when a newer version of Notitia is available on GitHub"
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyUpdateAvailable(context: Context, info: AppUpdateInfo) {
        ensureChannel(context)
        val url = info.apkDownloadUrl ?: info.htmlUrl
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = if (info.releaseNotes.isNotBlank()) {
            info.releaseNotes.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)
                ?: "Tap to download ${info.tagName} from GitHub"
        } else {
            "Tap to download ${info.tagName} from GitHub"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Notitia ${info.tagName} available")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }
}
