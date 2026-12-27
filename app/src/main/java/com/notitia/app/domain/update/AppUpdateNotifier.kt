package com.notitia.app.domain.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import com.notitia.app.MainActivity
import com.notitia.app.R
import java.io.File

object AppUpdateNotifier {
    const val CHANNEL_ID = "notitia_app_updates_v1"
    const val DOWNLOAD_CHANNEL_ID = "notitia_app_update_downloads_v1"
    private const val NOTIFICATION_ID = 9001
    private const val DOWNLOAD_NOTIFICATION_ID = 9002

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

        val downloadChannel = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            "Update Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent progress bar while downloading an app update"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(downloadChannel)
    }

    fun notifyUpdateAvailable(context: Context, info: AppUpdateInfo) {
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "settings")
            putExtra("open_subtab", "updates")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = if (info.releaseNotes.isNotBlank()) {
            info.releaseNotes.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)
                ?: "Tap to install ${info.tagName} inside Notitia"
        } else {
            "Tap to install ${info.tagName} inside Notitia"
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

    fun notifyDownloadProgress(
        context: Context,
        tagName: String,
        progressPercent: Int?,
        bytesRead: Long,
        totalBytes: Long
    ) {
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "settings")
            putExtra("open_subtab", "updates")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            DOWNLOAD_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = if (totalBytes > 0L) {
            val pct = progressPercent?.let { "$it% · " }.orEmpty()
            "$pct${AppUpdateInstaller.formatBytesMb(bytesRead)} / ${AppUpdateInstaller.formatBytesMb(totalBytes)}"
        } else {
            AppUpdateInstaller.formatBytesMb(bytesRead)
        }

        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Downloading Notitia $tagName")
            .setContentText(text)
            .setProgress(100, progressPercent ?: 0, progressPercent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    fun notifyDownloadComplete(context: Context, tagName: String, apkFile: File, hasInstallPermission: Boolean) {
        ensureChannel(context)
        val contentIntent = if (hasInstallPermission) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PendingIntent.getActivity(
                context,
                DOWNLOAD_NOTIFICATION_ID + 1,
                installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_tab", "settings")
                putExtra("open_subtab", "updates")
            }
            PendingIntent.getActivity(
                context,
                DOWNLOAD_NOTIFICATION_ID + 1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val body = if (hasInstallPermission) {
            "Tap to finish installing Notitia $tagName"
        } else {
            "Tap to allow install permission and update to $tagName"
        }
        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Notitia $tagName ready to install")
            .setContentText(body)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    fun notifyDownloadFailed(context: Context, tagName: String, message: String) {
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "settings")
            putExtra("open_subtab", "updates")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            DOWNLOAD_NOTIFICATION_ID + 2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Update download failed ($tagName)")
            .setContentText(message)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    fun cancelDownloadNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(DOWNLOAD_NOTIFICATION_ID)
        }
    }
}
