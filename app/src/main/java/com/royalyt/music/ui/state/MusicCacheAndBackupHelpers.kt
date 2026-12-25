package com.royalyt.music.ui.state

import com.royalyt.music.data.local.UserAppPrefs
import java.io.File

/**
 * Pure cache filesystem and backup snapshot helpers extracted from MusicViewModel (SN2).
 */
internal object MusicCacheAndBackupHelpers {

    fun computeDirSizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length().coerceAtLeast(0L)
        var sum = 0L
        dir.listFiles()?.forEach { child ->
            sum += computeDirSizeBytes(child)
        }
        return sum
    }

    fun clearDirContentsBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            val childBytes = computeDirSizeBytes(child)
            if (child.deleteRecursively()) {
                freed += childBytes
            }
        }
        return freed
    }

    fun buildUserAppPrefsSnapshot(state: MusicUiState): UserAppPrefs = UserAppPrefs(
        appearanceMode = state.appearanceMode,
        defaultPlayerMode = state.defaultPlayerMode,
        downloadFormat = state.downloadFormat,
        downloadOverWifiOnly = state.downloadOverWifiOnly,
        alsoSaveToMediaStore = state.alsoSaveToMediaStore,
        adaptiveQualityPolicy = state.adaptiveQualityPolicy,
        audioOnlyOnMobileData = state.audioOnlyOnMobileData,
        mobileQualityPref = state.mobileQualityPref,
        wifiQualityPref = state.wifiQualityPref,
        backgroundPlaybackMode = state.backgroundPlaybackMode,
        doubleTapSeekSeconds = state.doubleTapSeekSeconds,
        crossfadeSeconds = state.crossfadeSeconds,
        skipSilenceEnabled = state.skipSilenceEnabled,
        sponsorBlockEnabled = state.sponsorBlockEnabled,
        restrictedMode = state.restrictedMode,
        pauseWatchHistory = state.pauseWatchHistory,
        pauseSearchHistory = state.pauseSearchHistory,
        subscribedChannels = state.subscribedChannels,
        volumeBoostPercent = state.volumeBoostPercent,
        toneVocalLevel = state.toneVocalLevel,
        musicBassLevel = state.musicBassLevel,
        audioSoundStyle = state.audioSoundStyle,
        captionPosition = state.captionPosition,
        captionColorHex = state.captionColorHex,
        captionFontSizeSp = state.captionFontSizeSp
    )
}
