package com.royalyt.music.ui.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.royalyt.music.util.permissions.PermissionGateHelper

/**
 * Isolated SurfaceView host and window brightness/volume gesture helpers extracted
 * from FullScreenPlayerSheet to keep the player screen modular (SN2).
 */
@Composable
internal fun PlayerVideoSurfaceBox(
    onAttachVideoSurface: (SurfaceView?) -> Unit,
    onDetachVideoSurface: (SurfaceView?) -> Unit,
    modifier: Modifier = Modifier
) {
    var heldSurfaceView by remember { mutableStateOf<SurfaceView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            heldSurfaceView?.let { onDetachVideoSurface(it) }
        }
    }
    AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).also { sv ->
                heldSurfaceView = sv
                onAttachVideoSurface(sv)
            }
        },
        update = { sv ->
            onAttachVideoSurface(sv)
        },
        modifier = modifier
    )
}

internal fun adjustWindowBrightness(context: Context, delta: Float): Int? {
    val activity: Activity = PermissionGateHelper.findActivity(context) ?: return null
    val window = activity.window ?: return null
    val lp = window.attributes
    val base = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
    val next = (base + delta).coerceIn(0.05f, 1.0f)
    lp.screenBrightness = next
    window.attributes = lp
    return (next * 100f).toInt()
}

internal fun adjustMediaVolume(context: Context, increase: Boolean): Int? {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    val next = (cur + if (increase) 1 else -1).coerceIn(0, max)
    am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
    return ((next.toFloat() / max.toFloat()) * 100f).toInt()
}
