package com.royalyt.music.service.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.LocalMediaDownloadEngine
import java.io.File

/**
 * Resolves offline-first local file or MediaStore content:// URIs, validates minimum file integrity,
 * and maps container MIME types for ExoPlayer.
 */
object PlayerController {

    private const val MIN_VALID_OFFLINE_FILE_BYTES = 4096L

    data class OfflinePlaybackResolution(
        val localFile: File?,
        val localUri: Uri?,
        val mimeType: String?,
        val isOfflineReady: Boolean,
        val shouldClearStaleDownloadFlag: Boolean
    )

    fun resolveOfflineFirstMedia(
        track: TrackEntity,
        context: Context? = null
    ): OfflinePlaybackResolution {
        val rawPath = track.localFilePath
        if (!track.isDownloaded || rawPath.isNullOrBlank()) {
            return OfflinePlaybackResolution(
                localFile = null,
                localUri = null,
                mimeType = null,
                isOfflineReady = false,
                shouldClearStaleDownloadFlag = track.isDownloaded
            )
        }
        if (rawPath.startsWith("content://", ignoreCase = true)) {
            if (context != null &&
                LocalMediaDownloadEngine.getOfflineMediaSizeBytes(context, rawPath) <= MIN_VALID_OFFLINE_FILE_BYTES
            ) {
                return OfflinePlaybackResolution(
                    localFile = null,
                    localUri = null,
                    mimeType = null,
                    isOfflineReady = false,
                    shouldClearStaleDownloadFlag = true
                )
            }
            return OfflinePlaybackResolution(
                localFile = null,
                localUri = Uri.parse(rawPath),
                mimeType = resolveMedia3MimeType(track, null),
                isOfflineReady = true,
                shouldClearStaleDownloadFlag = false
            )
        }
        val file = File(rawPath)
        if (!file.exists() || !file.isFile || file.length() <= MIN_VALID_OFFLINE_FILE_BYTES) {
            return OfflinePlaybackResolution(
                localFile = null,
                localUri = null,
                mimeType = null,
                isOfflineReady = false,
                shouldClearStaleDownloadFlag = true
            )
        }
        val resolvedMime = resolveMedia3MimeType(track, file)
        return OfflinePlaybackResolution(
            localFile = file,
            localUri = Uri.fromFile(file),
            mimeType = resolvedMime,
            isOfflineReady = true,
            shouldClearStaleDownloadFlag = false
        )
    }

    fun resolveMedia3MimeType(track: TrackEntity, file: File? = null): String {
        val dbMime = track.downloadedMimeType.trim().lowercase()
        if (dbMime.isNotEmpty()) {
            return when {
                dbMime.contains("video/mp4") -> MimeTypes.VIDEO_MP4
                dbMime.contains("video/webm") -> MimeTypes.VIDEO_WEBM
                dbMime.contains("audio/mp4") || dbMime.contains("audio/m4a") || dbMime.contains("mp4a") -> MimeTypes.AUDIO_MP4
                dbMime.contains("audio/webm") -> MimeTypes.AUDIO_WEBM
                dbMime.contains("audio/opus") || dbMime.contains("audio/ogg") -> MimeTypes.AUDIO_OPUS
                dbMime.contains("audio/mpeg") || dbMime.contains("audio/mp3") -> MimeTypes.AUDIO_MPEG
                else -> dbMime
            }
        }
        val ext = file?.extension?.lowercase()
            ?: track.localFilePath?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return when (ext) {
            "mp4" -> if (track.downloadedMediaType.contains("MP4", ignoreCase = true)) {
                MimeTypes.VIDEO_MP4
            } else {
                MimeTypes.AUDIO_MP4
            }
            "m4a", "aac" -> MimeTypes.AUDIO_MP4
            "webm" -> if (track.downloadedMediaType.contains("MP4", ignoreCase = true)) {
                MimeTypes.VIDEO_WEBM
            } else {
                MimeTypes.AUDIO_WEBM
            }
            "opus", "ogg" -> MimeTypes.AUDIO_OPUS
            "mp3" -> MimeTypes.AUDIO_MPEG
            else -> if (track.downloadedMediaType.contains("MP4", ignoreCase = true)) {
                MimeTypes.VIDEO_MP4
            } else {
                MimeTypes.AUDIO_MP4
            }
        }
    }
}
