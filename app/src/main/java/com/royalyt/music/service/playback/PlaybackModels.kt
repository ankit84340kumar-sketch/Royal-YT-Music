package com.royalyt.music.service.playback

import android.os.SystemClock
import com.royalyt.music.data.local.ActivePlaybackEngine
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.data.local.BackgroundPlaybackMode
import com.royalyt.music.data.local.HybridEngineMode
import com.royalyt.music.data.local.RepeatMode
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.SponsorSegment

data class EqualizerBandState(
    val bandIndex: Short,
    val centerFreqHz: Int,
    val label: String,
    val levelMb: Short,
    val minLevelMb: Short = -1500,
    val maxLevelMb: Short = 1500
)

enum class SleepTimerOption(val label: String, val minutes: Int?, val stopAtEndOfTrack: Boolean = false) {
    OFF("Off", null, false),
    MIN_15("15m", 15, false),
    MIN_30("30m", 30, false),
    MIN_45("45m", 45, false),
    MIN_60("1h", 60, false),
    CUSTOM("Custom", null, false),
    END_OF_TRACK("End of Track", null, true)
}

data class SponsorSkipBanner(
    val segment: SponsorSegment,
    val skippedAtElapsedMs: Long = SystemClock.elapsedRealtime()
)

data class AudioTrackOption(
    val id: String,
    val label: String,
    val languageCode: String
)

data class PlaybackServiceState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isPausedByUser: Boolean = false,
    val hasStreamError: Boolean = false,
    val streamErrorMessage: String? = null,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 1L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.ALL,
    val isAutoplayRadioEnabled: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val isBackgroundVideoDecodingPaused: Boolean = false,
    val isFloatingPopupActive: Boolean = false,
    val videoQualityLabel: String = "Auto",
    val captionsEnabled: Boolean = false,
    val availableAudioTracks: List<AudioTrackOption> = emptyList(),
    val selectedAudioLanguage: String? = null,
    val dynamicSpeedActive: Boolean = false,
    val dynamicSpeedValue: Float = 1.0f,
    val dynamicSpeedIsRewind: Boolean = false,
    val audioDelayMs: Long = 0L,
    val backgroundPlaybackMode: BackgroundPlaybackMode = BackgroundPlaybackMode.ALWAYS_ON,
    val activeSourceLabel: String = "Ready",
    val activeEngine: ActivePlaybackEngine = ActivePlaybackEngine.ENGINE_A_NATIVE,
    val hybridEngineMode: HybridEngineMode = HybridEngineMode.NATIVE_FIRST,
    val isLiveStream: Boolean = false,
    val audioSessionId: Int = 0,
    val eqPresetName: String = "Flat",
    val eqBands: List<EqualizerBandState> = defaultEqBands(),
    val bassBoostStrength: Int = 0,
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepTimerRemainingSec: Int? = null,
    val sleepTimerCustomMinutes: Int? = null,
    val crossfadeSeconds: Int = 0,
    val sponsorSkipBanner: SponsorSkipBanner? = null,
    val isBluetoothAutoResumeEnabled: Boolean = true,
    val isNativeVideoStream: Boolean = false,
    val volumeBoostPercent: Int = 100,
    val toneVocalLevel: Int = 0,
    val musicBassLevel: Int = 0,
    val audioSoundStyle: AudioSoundStyle = AudioSoundStyle.CLEAN,
    val isAntiDistortionLimiterActive: Boolean = true,
    val hasRenderedFirstFrame: Boolean = false
)

fun defaultEqBands(): List<EqualizerBandState> = listOf(
    EqualizerBandState(0, 60, "60 Hz", 0),
    EqualizerBandState(1, 230, "230 Hz", 0),
    EqualizerBandState(2, 910, "910 Hz", 0),
    EqualizerBandState(3, 3600, "3.6 kHz", 0),
    EqualizerBandState(4, 14000, "14 kHz", 0)
)
