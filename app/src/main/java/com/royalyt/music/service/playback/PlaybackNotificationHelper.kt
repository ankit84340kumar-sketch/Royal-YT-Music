package com.royalyt.music.service.playback

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.session.SessionCommand
import com.royalyt.music.MainActivity
import com.royalyt.music.R
import com.royalyt.music.data.local.RepeatMode
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.util.permissions.NotificationChannelManager
import java.io.ByteArrayOutputStream

/**
 * Builds Jetpack Media3 [MediaMetadata], custom [CommandButton] layouts, and
 * [MediaStyleNotificationHelper.MediaStyle] playback notifications.
 */
@OptIn(UnstableApi::class)
object PlaybackNotificationHelper {

    fun createNotificationChannel(context: Context) {
        NotificationChannelManager.createAllChannels(context)
    }

    fun buildMedia3Metadata(
        track: TrackEntity,
        artworkBitmap: Bitmap?,
        isVideo: Boolean
    ): MediaMetadata {
        val artworkBytes = compressArtworkToJpeg(artworkBitmap)
        return MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album.ifBlank { "Royal YT Music" })
            .setDisplayTitle(track.title)
            .setSubtitle(track.artist)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(
                if (isVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_MUSIC
            )
            .apply {
                if (track.durationSec > 0) {
                    setDurationMs(track.durationSec.toLong() * 1000L)
                }
                if (track.thumbnailUrl.startsWith("http", ignoreCase = true)) {
                    setArtworkUri(Uri.parse(track.thumbnailUrl))
                }
                if (artworkBytes != null) {
                    setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
            }
            .build()
    }

    fun buildCustomLayoutButtons(state: PlaybackServiceState): List<CommandButton> {
        val shuffleLabel = if (state.isShuffleEnabled) "Shuffle On" else "Shuffle Off"
        val repeatLabel = when (state.repeatMode) {
            RepeatMode.OFF -> "Repeat Off"
            RepeatMode.ALL -> "Repeat All"
            RepeatMode.ONE -> "Repeat One"
        }
        return listOf(
            CommandButton.Builder()
                .setDisplayName(shuffleLabel)
                .setIconResId(android.R.drawable.ic_menu_sort_by_size)
                .setSessionCommand(SessionCommand(AudioPlaybackService.ACTION_SHUFFLE, Bundle.EMPTY))
                .build(),
            CommandButton.Builder()
                .setDisplayName(repeatLabel)
                .setIconResId(android.R.drawable.ic_menu_rotate)
                .setSessionCommand(SessionCommand(AudioPlaybackService.ACTION_REPEAT, Bundle.EMPTY))
                .build(),
            CommandButton.Builder()
                .setDisplayName("Close Player")
                .setIconResId(android.R.drawable.ic_menu_close_clear_cancel)
                .setSessionCommand(SessionCommand(AudioPlaybackService.ACTION_CLOSE, Bundle.EMPTY))
                .build()
        )
    }

    fun buildMediaNotification(
        context: Context,
        state: PlaybackServiceState,
        mediaSession: MediaSession?,
        artworkBitmap: Bitmap?
    ): Notification {
        val track = state.currentTrack
        val title = track?.title ?: "Royal YT Music"
        val artist = track?.artist ?: "Audio Stream"
        val subText = when {
            track?.isDownloaded == true ->
                "Offline • ${track.downloadedMediaType} (${track.downloadedFolderName ?: "Downloads"})"
            track?.isLocal == true ->
                "Device Media • Local Storage"
            track?.category.equals("LIVE", ignoreCase = true) ||
                track?.category.equals("Live 24/7", ignoreCase = true) ->
                "LIVE Audio Stream"
            else -> "Royal YT Music"
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_PREV, 101)
        val togglePending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_TOGGLE, 102)
        val nextPending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_NEXT, 103)
        val repeatPending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_REPEAT, 105)
        val closePending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_CLOSE, 106)
        val popupPending = serviceActionPendingIntent(context, AudioPlaybackService.ACTION_OPEN_POPUP, 107)

        val playPauseIcon = if (state.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = if (state.isPlaying) "Pause" else "Play"
        val repeatLabel = "Repeat (${state.repeatMode.name})"

        val builder = NotificationCompat.Builder(context, NotificationChannelManager.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_play)
            .setLargeIcon(artworkBitmap)
            .setContentTitle(title)
            .setContentText(artist)
            .setSubText(subText)
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(closePending)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(0xFFFF1744.toInt())
            .setColorized(true)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevPending)
            .addAction(playPauseIcon, playPauseLabel, togglePending)
            .addAction(android.R.drawable.ic_media_next, "Next", nextPending)
            .addAction(android.R.drawable.ic_menu_crop, "Popup", popupPending)
            .addAction(android.R.drawable.ic_menu_rotate, repeatLabel, repeatPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close", closePending)

        if (mediaSession != null) {
            builder.setStyle(
                MediaStyleNotificationHelper.MediaStyle(mediaSession)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }
        return builder.build()
    }

    private fun serviceActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, AudioPlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun compressArtworkToJpeg(bitmap: Bitmap?): ByteArray? {
        if (bitmap == null || bitmap.isRecycled) return null
        return try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }
}
