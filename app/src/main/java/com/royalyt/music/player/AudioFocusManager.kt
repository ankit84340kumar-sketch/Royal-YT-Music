package com.royalyt.music.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Modular Audio Focus, SIM/VoIP Call Mode, Active Mic Detection & Becoming-Noisy Manager.
 * Runs all system callbacks safely without blocking the Main Thread.
 */
class AudioFocusManager(
    context: Context,
    private val onFocusChange: (Int) -> Unit,
    private val onBecomingNoisy: () -> Unit,
    private val onCallModeChanged: (Boolean) -> Unit,
    private val onMicCaptureActiveChanged: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false
    private var modeListenerAny: Any? = null
    private var recordingCallbackAny: Any? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        mainHandler.post { onFocusChange(change) }
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                mainHandler.post { onBecomingNoisy() }
            }
        }
    }

    fun startMonitoring() {
        registerNoisyReceiver()
        registerCallAndMicMonitors()
    }

    fun stopMonitoring() {
        abandonFocus()
        if (noisyReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListenerAny as? AudioManager.OnModeChangedListener)?.let {
                runCatching { am.removeOnModeChangedListener(it) }
            }
            modeListenerAny = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            (recordingCallbackAny as? AudioManager.AudioRecordingCallback)?.let {
                runCatching { am.unregisterAudioRecordingCallback(it) }
            }
            recordingCallbackAny = null
        }
    }

    fun isInVoiceOrVoipCall(): Boolean {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        return mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
    }

    fun requestMediaFocus(): Boolean {
        val am = audioManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusListener, mainHandler)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusListener) }
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }

    private fun registerCallAndMicMonitors() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && modeListenerAny == null) {
            val listener = AudioManager.OnModeChangedListener { mode ->
                val inCall = mode == AudioManager.MODE_RINGTONE ||
                    mode == AudioManager.MODE_IN_CALL ||
                    mode == AudioManager.MODE_IN_COMMUNICATION
                mainHandler.post { onCallModeChanged(inCall) }
            }
            runCatching {
                am.addOnModeChangedListener(ContextCompat.getMainExecutor(appContext), listener)
                modeListenerAny = listener
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && recordingCallbackAny == null) {
            val cb = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>?) {
                    val activeMic = !configs.isNullOrEmpty()
                    mainHandler.post { onMicCaptureActiveChanged(activeMic) }
                }
            }
            runCatching {
                am.registerAudioRecordingCallback(cb, mainHandler)
                recordingCallbackAny = cb
            }
        }
    }
}
