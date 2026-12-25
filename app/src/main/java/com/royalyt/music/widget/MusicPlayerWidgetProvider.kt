package com.royalyt.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.royalyt.music.MainActivity
import com.royalyt.music.R
import com.royalyt.music.service.playback.AudioPlaybackService
import com.royalyt.music.service.playback.PlaybackServiceState

/**
 * Home Screen Music Widget for Royal YT Music.
 * Displays active artwork, track title, artist, and Previous / Play-Pause / Next controls
 * wired directly to [AudioPlaybackService]. Tapping artwork or title opens [MainActivity].
 */
class MusicPlayerWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_WIDGET_PREV = "com.royalyt.music.widget.ACTION_PREV"
        const val ACTION_WIDGET_TOGGLE = "com.royalyt.music.widget.ACTION_TOGGLE"
        const val ACTION_WIDGET_NEXT = "com.royalyt.music.widget.ACTION_NEXT"

        fun updateAllWidgets(
            context: Context,
            state: PlaybackServiceState = AudioPlaybackService.playbackState.value,
            artworkBitmap: Bitmap? = null
        ) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val componentName = ComponentName(context, MusicPlayerWidgetProvider::class.java)
                val widgetIds = appWidgetManager.getAppWidgetIds(componentName)
                if (widgetIds == null || widgetIds.isEmpty()) return

                val views = buildRemoteViews(context, state, artworkBitmap)
                for (widgetId in widgetIds) {
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } catch (_: Exception) {
            }
        }

        private fun buildRemoteViews(
            context: Context,
            state: PlaybackServiceState,
            artworkBitmap: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_royal_music)
            val track = state.currentTrack

            if (track != null) {
                views.setTextViewText(R.id.widget_title, track.title)
                views.setTextViewText(R.id.widget_artist, track.artist)
            } else {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_artist, "Tap to play music")
            }

            if (artworkBitmap != null && !artworkBitmap.isRecycled) {
                views.setImageViewBitmap(R.id.widget_artwork, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.royal_yt_logo)
            }

            val playPauseIcon = if (state.isPlaying) {
                android.R.drawable.ic_media_pause
            } else {
                android.R.drawable.ic_media_play
            }
            views.setImageViewResource(R.id.widget_btn_play_pause, playPauseIcon)

            // Tapping artwork, text, or card background opens MainActivity
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                501,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_artwork, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_text_container, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            // Transport controls routed through widget receiver -> AudioPlaybackService
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                widgetBroadcastPendingIntent(context, ACTION_WIDGET_PREV, 502)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                widgetBroadcastPendingIntent(context, ACTION_WIDGET_TOGGLE, 503)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                widgetBroadcastPendingIntent(context, ACTION_WIDGET_NEXT, 504)
            )
            return views
        }

        private fun widgetBroadcastPendingIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, MusicPlayerWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateAllWidgets(context, AudioPlaybackService.playbackState.value, null)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val serviceAction = when (intent.action) {
            ACTION_WIDGET_PREV -> AudioPlaybackService.ACTION_PREV
            ACTION_WIDGET_TOGGLE -> AudioPlaybackService.ACTION_TOGGLE
            ACTION_WIDGET_NEXT -> AudioPlaybackService.ACTION_NEXT
            else -> null
        } ?: return

        val state = AudioPlaybackService.playbackState.value
        if (state.currentTrack == null) {
            // No active track yet: open app cleanly
            try {
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                context.startActivity(openIntent)
            } catch (_: Exception) {
            }
            return
        }

        val serviceIntent = Intent(context, AudioPlaybackService::class.java).apply {
            action = serviceAction
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && serviceAction != AudioPlaybackService.ACTION_PAUSE) {
                ContextCompat.startForegroundService(context, serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (_: Exception) {
            try {
                context.startService(serviceIntent)
            } catch (_: Exception) {
            }
        }
    }
}
