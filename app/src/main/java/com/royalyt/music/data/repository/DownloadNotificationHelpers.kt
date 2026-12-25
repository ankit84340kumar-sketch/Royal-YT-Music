package com.royalyt.music.data.repository

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.util.permissions.NotificationChannelManager

/**
 * Notification & filename sanitization helpers extracted from LocalMediaDownloadEngine (SN2).
 */
internal object DownloadNotificationHelpers {

    fun sanitizeSegment(raw: String, fallback: String, maxLen: Int): String {
        val cleaned = raw.trim()
            .replace(Regex("[^a-zA-Z0-9 _-]"), "")
            .replace(Regex("\\s+"), "_")
            .trim('_')
            .take(maxLen)
        return cleaned.ifBlank { fallback }
    }

    fun postProgressNotification(
        context: Context,
        notificationId: Int,
        info: DownloadProgressInfo,
        largeIcon: Bitmap?
    ) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val isCompleted = info.status == DownloadQueueItemStatus.COMPLETED
            val isPaused = info.status == DownloadQueueItemStatus.PAUSED
            val pct = info.percentageInt.coerceIn(0, 100)
            val titlePrefix = when {
                isCompleted -> "Saved Offline (${info.formatBadge})"
                isPaused -> "Paused (${info.formatBadge})"
                info.status == DownloadQueueItemStatus.MUXING -> "Muxing HD MP4"
                else -> "Downloading ${info.formatBadge}"
            }
            val subLine = buildString {
                append("$pct%")
                if (info.sizeProgressLabel.isNotBlank()) append(" • ${info.sizeProgressLabel}")
                if (!isCompleted && !isPaused && info.speedLabel.isNotBlank()) append(" • ${info.speedLabel}")
                if (!isCompleted && !isPaused && info.etaLabel.isNotBlank()) append(" • ${info.etaLabel}")
            }

            val channelToUse = if (isCompleted) {
                NotificationChannelManager.CHANNEL_GENERAL_ALERTS
            } else {
                NotificationChannelManager.CHANNEL_DOWNLOAD_PROGRESS
            }
            val builder = NotificationCompat.Builder(context, channelToUse)
                .setSmallIcon(
                    if (isCompleted) android.R.drawable.stat_sys_download_done
                    else android.R.drawable.stat_sys_download
                )
                .setLargeIcon(largeIcon)
                .setContentTitle("$titlePrefix • ${info.trackTitle}")
                .setContentText(subLine)
                .setSubText(info.folderName)
                .setOnlyAlertOnce(!isCompleted)
                .setOngoing(!isCompleted && !isPaused)
                .setAutoCancel(isCompleted)
                .setPriority(if (isCompleted) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)

            if (!isCompleted) {
                builder.setProgress(100, pct, false)
            } else {
                builder.setProgress(0, 0, false)
            }
            nm.notify(notificationId, builder.build())
        } catch (_: Exception) {
        }
    }

    fun postFailureNotification(
        context: Context,
        notificationId: Int,
        track: TrackEntity,
        folderId: Long,
        formatOption: DownloadFormatOption,
        reason: String,
        largeIcon: Bitmap?,
        retryAction: String,
        extraTrackId: String,
        extraFolderId: String,
        extraFormatId: String
    ) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val retryIntent = Intent(context, com.royalyt.music.service.download.DownloadForegroundService::class.java).apply {
                action = retryAction
                putExtra(extraTrackId, track.id)
                putExtra(extraFolderId, folderId)
                putExtra(extraFormatId, formatOption.id)
            }
            val retryFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            val retryPendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(context, notificationId, retryIntent, retryFlags)
            } else {
                PendingIntent.getService(context, notificationId, retryIntent, retryFlags)
            }

            val notification = NotificationCompat.Builder(context, NotificationChannelManager.CHANNEL_GENERAL_ALERTS)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setLargeIcon(largeIcon)
                .setContentTitle("Could not save ${track.title}")
                .setContentText("Could not save ${track.title}: $reason")
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("Could not save ${track.title}: $reason")
                )
                .setOnlyAlertOnce(true)
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .addAction(
                    android.R.drawable.ic_popup_sync,
                    "Retry",
                    retryPendingIntent
                )
                .build()
            nm.notify(notificationId, notification)
        } catch (_: Exception) {
        }
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notificationId)
        } catch (_: Exception) {
        }
    }
}
