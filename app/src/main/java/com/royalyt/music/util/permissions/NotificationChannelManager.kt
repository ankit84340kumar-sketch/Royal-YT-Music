package com.royalyt.music.util.permissions

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import com.royalyt.music.R

/**
 * Centralized NotificationChannel setup (SN25):
 * - Playback Controls: IMPORTANCE_LOW, silent (ongoing media session)
 * - Download Progress: IMPORTANCE_LOW, silent (continuous progress updates)
 * - General Alerts & Completion: IMPORTANCE_DEFAULT, uses bundled `res/raw/royal_notif_sound.mp3`
 */
object NotificationChannelManager {

    const val CHANNEL_PLAYBACK = "royal_yt_music_playback_channel"
    const val CHANNEL_DOWNLOAD_PROGRESS = "royal_yt_music_download_progress"
    const val CHANNEL_GENERAL_ALERTS = "royal_yt_music_alerts_v1"
    const val CHANNEL_NEW_VIDEOS = "royal_yt_music_new_videos_v1"
    const val CHANNEL_ERRORS = "royal_yt_music_errors_v1"

    fun createAllChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val playbackChannel = NotificationChannel(
            CHANNEL_PLAYBACK,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }

        val downloadChannel = NotificationChannel(
            CHANNEL_DOWNLOAD_PROGRESS,
            context.getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.download_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }

        val soundUri = Uri.parse("android.resource://${context.packageName}/${R.raw.royal_notif_sound}")
        val soundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val alertsChannel = NotificationChannel(
            CHANNEL_GENERAL_ALERTS,
            context.getString(R.string.alerts_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.alerts_channel_desc)
            setShowBadge(true)
            setSound(soundUri, soundAttrs)
            enableVibration(true)
        }

        val newVideosChannel = NotificationChannel(
            CHANNEL_NEW_VIDEOS,
            context.getString(R.string.new_videos_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.new_videos_channel_desc)
            setShowBadge(true)
            setSound(soundUri, soundAttrs)
            enableVibration(true)
        }

        val errorsChannel = NotificationChannel(
            CHANNEL_ERRORS,
            context.getString(R.string.errors_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.errors_channel_desc)
            setShowBadge(true)
            setSound(soundUri, soundAttrs)
            enableVibration(true)
        }

        nm.createNotificationChannels(
            listOf(
                playbackChannel,
                downloadChannel,
                alertsChannel,
                newVideosChannel,
                errorsChannel
            )
        )
    }
}
