package com.royalyt.music.service.audio_effects

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.service.playback.PlaybackServiceState

/**
 * Manages Equalizer, BassBoost, LoudnessEnhancer (0–300% boost), and API 28+ DynamicsProcessing
 * anti-distortion limiter with single-bind per `audioSessionId`.
 */
@OptIn(UnstableApi::class)
class PlaybackAudioEffectsController {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var presetReverb: PresetReverb? = null

    @Volatile
    private var attachedAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var presetReverbUnsupported: Boolean = false

    fun currentSessionId(): Int = attachedAudioSessionId

    fun computeEffectiveBaseVolumeFraction(
        state: PlaybackServiceState,
        isMuted: Boolean
    ): Float {
        return if (isMuted) 0f else (state.volumeBoostPercent / 100f).coerceIn(0f, 1f)
    }

    fun attachOrUpdate(
        player: ExoPlayer?,
        state: PlaybackServiceState,
        isMuted: Boolean,
        updatePlayerVolume: Boolean = true
    ) {
        if (updatePlayerVolume) {
            val effectiveVol = computeEffectiveBaseVolumeFraction(state, isMuted)
            try {
                player?.volume = effectiveVol
            } catch (_: Exception) {
            }
        }

        val sessionId = player?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return

        if (sessionId != attachedAudioSessionId) {
            release()
            attachedAudioSessionId = sessionId
            presetReverbUnsupported = false
            bindEffectsOnceForSession(sessionId)
        }

        val compositeBands = computeCompositeBandsMb(state)
        val bassStrength = computeCompositeBassStrength(state)
        val boostPercent = state.volumeBoostPercent.coerceIn(0, 300)

        val rawGainMb = if (boostPercent > 100) ((boostPercent - 100) * 9).coerceIn(0, 1800) else 0
        val bassRatio = (bassStrength / 1000f).coerceIn(0f, 1f)
        val boostExcess = ((boostPercent - 100).coerceAtLeast(0) / 200f).coerceIn(0f, 1f)
        val smoothHeadroomReductionMb = (bassRatio * boostExcess * 240f).toInt().coerceIn(0, 240)
        val gainMb = (rawGainMb - smoothHeadroomReductionMb).coerceAtLeast(0)

        try {
            equalizer?.let { eq ->
                if (!eq.enabled) eq.enabled = true
                val numBands = eq.numberOfBands.toInt()
                for (i in 0 until minOf(numBands, compositeBands.size)) {
                    eq.setBandLevel(i.toShort(), compositeBands[i].toShort())
                }
            }
        } catch (_: Exception) {
        }

        try {
            bassBoost?.let { bb ->
                if (!bb.enabled) bb.enabled = true
                bb.setStrength(bassStrength.toShort())
            }
        } catch (_: Exception) {
        }

        try {
            loudnessEnhancer?.let { le ->
                if (!le.enabled) le.enabled = true
                le.setTargetGain(gainMb)
            }
        } catch (_: Exception) {
        }

        try {
            val wantsReverb = state.audioSoundStyle == AudioSoundStyle.LO_FI ||
                state.audioSoundStyle == AudioSoundStyle.SLOW_MO
            if (wantsReverb && presetReverb == null && !presetReverbUnsupported && !isStubbedEmulatorAudioHal()) {
                val descriptors = supportedEffectDescriptors()
                if (hasStrictInsertEffect(descriptors, android.media.audiofx.AudioEffect.EFFECT_TYPE_PRESET_REVERB)) {
                    try {
                        presetReverb = PresetReverb(0, sessionId).apply {
                            preset = PresetReverb.PRESET_LARGEHALL
                            enabled = true
                        }
                    } catch (_: Throwable) {
                        presetReverbUnsupported = true
                        presetReverb = null
                    }
                } else {
                    presetReverbUnsupported = true
                }
            }
            presetReverb?.let { pr ->
                val targetPreset = if (wantsReverb) PresetReverb.PRESET_LARGEHALL else PresetReverb.PRESET_NONE
                pr.preset = targetPreset
                pr.enabled = wantsReverb
            }
        } catch (_: Exception) {
            presetReverbUnsupported = true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                dynamicsProcessing?.let { dp ->
                    val thresholdDb = when {
                        boostPercent > 100 -> -0.6f - (boostExcess * 1.4f)
                        bassStrength > 200 || compositeBands.any { it > 300 } -> -0.6f
                        else -> -0.3f
                    }
                    val limiter = DynamicsProcessing.Limiter(
                        true,
                        true,
                        0,
                        1.5f,
                        60.0f,
                        12.0f,
                        thresholdDb,
                        0.0f
                    )
                    dp.setLimiterAllChannelsTo(limiter)
                    if (!dp.enabled) dp.enabled = true
                }
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        try { equalizer?.release() } catch (_: Exception) {}
        equalizer = null
        try { bassBoost?.release() } catch (_: Exception) {}
        bassBoost = null
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null
        try { dynamicsProcessing?.release() } catch (_: Exception) {}
        dynamicsProcessing = null
        try { presetReverb?.release() } catch (_: Exception) {}
        presetReverb = null
        presetReverbUnsupported = false
        attachedAudioSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun isStubbedEmulatorAudioHal(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val product = Build.PRODUCT.lowercase()
        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("vbox") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            product.contains("sdk_gphone") ||
            product.contains("emulator")
    }

    private fun supportedEffectDescriptors(): List<android.media.audiofx.AudioEffect.Descriptor> {
        return try {
            android.media.audiofx.AudioEffect.queryEffects()?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun hasStrictInsertEffect(
        descriptors: List<android.media.audiofx.AudioEffect.Descriptor>,
        typeUuid: java.util.UUID
    ): Boolean {
        return descriptors.any { desc ->
            desc.type == typeUuid &&
                desc.connectMode == android.media.audiofx.AudioEffect.EFFECT_INSERT
        }
    }

    private fun bindEffectsOnceForSession(sessionId: Int) {
        // Generic Android emulator AudioFlinger HALs advertise Equalizer/BassBoost/PresetReverb
        // descriptors but fail set() with status -38 (ENOSYS) and initCheck -3.
        if (isStubbedEmulatorAudioHal()) return

        val descriptors = supportedEffectDescriptors()
        if (descriptors.isEmpty()) return

        if (hasStrictInsertEffect(descriptors, android.media.audiofx.AudioEffect.EFFECT_TYPE_EQUALIZER)) {
            try { equalizer = Equalizer(0, sessionId).apply { enabled = true } } catch (_: Throwable) {}
        }
        if (hasStrictInsertEffect(descriptors, android.media.audiofx.AudioEffect.EFFECT_TYPE_BASS_BOOST)) {
            try {
                bassBoost = BassBoost(0, sessionId).apply {
                    setStrength(0)
                    enabled = true
                }
            } catch (_: Throwable) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT &&
            hasStrictInsertEffect(descriptors, android.media.audiofx.AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER)
        ) {
            try {
                loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                    setTargetGain(0)
                    enabled = true
                }
            } catch (_: Throwable) {}
        }
        // Note: PresetReverb is intentionally NOT bound eagerly here because Android HALs
        // fail with AudioFlinger status -38 / initCheck -3 when creating it on an insert sessionId > 0.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            hasStrictInsertEffect(descriptors, android.media.audiofx.AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING)
        ) {
            try {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    1,
                    false,
                    0,
                    false,
                    0,
                    false,
                    0,
                    true
                ).build()
                dynamicsProcessing = DynamicsProcessing(0, sessionId, cfg).apply { enabled = true }
            } catch (_: Throwable) {}
        }
    }

    private fun computeCompositeBandsMb(state: PlaybackServiceState): List<Int> {
        val styleBase = when (state.audioSoundStyle) {
            AudioSoundStyle.CLEAN -> listOf(0, 0, 0, 0, 0)
            AudioSoundStyle.LO_FI -> listOf(380, 320, 140, -450, -850)
            AudioSoundStyle.SLOW_MO -> listOf(520, 380, 60, -260, -540)
            AudioSoundStyle.DJ_SONG -> listOf(820, 520, -180, 420, 720)
            AudioSoundStyle.IPHONE_CRISP -> listOf(280, 120, 260, 620, 740)
            AudioSoundStyle.CUSTOM -> listOf(
                state.eqBands.getOrNull(0)?.levelMb?.toInt() ?: 0,
                state.eqBands.getOrNull(1)?.levelMb?.toInt() ?: 0,
                state.eqBands.getOrNull(2)?.levelMb?.toInt() ?: 0,
                state.eqBands.getOrNull(3)?.levelMb?.toInt() ?: 0,
                state.eqBands.getOrNull(4)?.levelMb?.toInt() ?: 0
            )
        }
        val bass = state.musicBassLevel.coerceIn(-10, 10)
        val tone = state.toneVocalLevel.coerceIn(-10, 10)
        val bassMod = listOf(bass * 85, bass * 60, 0, 0, 0)
        val toneMod = listOf(0, tone * 15, tone * 65, tone * 85, tone * 55)
        return (0 until 5).map { i ->
            (styleBase[i] + bassMod[i] + toneMod[i]).coerceIn(-1500, 1500)
        }
    }

    private fun computeCompositeBassStrength(state: PlaybackServiceState): Int {
        val styleFloor = when (state.audioSoundStyle) {
            AudioSoundStyle.LO_FI -> 240
            AudioSoundStyle.SLOW_MO -> 320
            AudioSoundStyle.DJ_SONG -> 520
            else -> 0
        }
        return (styleFloor + state.bassBoostStrength + (state.musicBassLevel * 60)).coerceIn(0, 1000)
    }
}
