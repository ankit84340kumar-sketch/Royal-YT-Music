package com.royalyt.music.data.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Native Android MediaStore scanner for Local Audio & Video files (SN12).
 * Queries MediaStore.Audio.Media & MediaStore.Video.Media on Dispatchers.IO so user's
 * offline MP3, M4A, FLAC, WAV, AAC, and MP4 files appear seamlessly in Library -> Local Files.
 */
object LocalMediaScanner {

    data class ScannedLocalMedia(
        val audioTracks: List<TrackEntity> = emptyList(),
        val videoTracks: List<TrackEntity> = emptyList()
    ) {
        val allTracks: List<TrackEntity>
            get() = (audioTracks + videoTracks).sortedByDescending { it.downloadedAt }
    }

    suspend fun scanDeviceMedia(context: Context): ScannedLocalMedia = withContext(Dispatchers.IO) {
        kotlinx.coroutines.withTimeoutOrNull(4_000L) {
            val audio = queryAudioFiles(context)
            val video = queryVideoFiles(context)
            ScannedLocalMedia(audioTracks = audio, videoTracks = video)
        } ?: ScannedLocalMedia()
    }

    private fun queryAudioFiles(context: Context): List<TrackEntity> {
        val results = mutableListOf<TrackEntity>()
        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.ALBUM_ID
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
        }
        val projection = projectionList.toTypedArray()
        val selection = "${MediaStore.Audio.Media.DURATION} >= 4000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else -1

                while (cursor.moveToNext() && results.size < 400) {
                    val mediaId = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.trim().orEmpty().ifBlank { "Local Audio #$mediaId" }
                    val rawArtist = cursor.getString(artistCol)?.trim().orEmpty()
                    val artist = if (rawArtist.isBlank() || rawArtist.equals("<unknown>", true)) "Local Device" else rawArtist
                    val album = cursor.getString(albumCol)?.trim().orEmpty().ifBlank { "Local Audio" }
                    val durSec = (cursor.getLong(durCol) / 1000L).toInt().coerceAtLeast(1)
                    val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val mime = cursor.getString(mimeCol)?.trim().orEmpty().ifBlank { "audio/mpeg" }
                    val modMs = cursor.getLong(dateCol) * 1000L
                    val albumId = cursor.getLong(albumIdCol)
                    val folderName = if (bucketCol >= 0) {
                        cursor.getString(bucketCol)?.trim().orEmpty().ifBlank { "Local Audio" }
                    } else "Local Audio"

                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId).toString()
                    val albumArtUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
                    } else ""

                    results.add(
                        TrackEntity(
                            id = "local_audio_$mediaId",
                            youtubeVideoId = "",
                            title = title,
                            artist = artist,
                            album = album,
                            durationSec = durSec,
                            thumbnailUrl = albumArtUri,
                            remoteAudioUrl = contentUri,
                            localFilePath = contentUri,
                            isDownloaded = true,
                            downloadedFolderName = folderName,
                            fileSizeBytes = sizeBytes,
                            downloadedMediaType = if (mime.contains("mp4") || mime.contains("m4a")) "Local M4A" else "Local Audio",
                            category = "Local Audio",
                            bitrateKbps = 256,
                            downloadedAt = modMs,
                            downloadedMimeType = mime,
                            mediaStoreUri = contentUri
                        )
                    )
                }
            }
        }
        return results
    }

    private fun queryVideoFiles(context: Context): List<TrackEntity> {
        val results = mutableListOf<TrackEntity>()
        val projectionList = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        }
        val projection = projectionList.toTypedArray()
        val selection = "${MediaStore.Video.Media.DURATION} >= 3000"
        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                } else -1

                while (cursor.moveToNext() && results.size < 300) {
                    val mediaId = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.trim().orEmpty().ifBlank { "Local Video #$mediaId" }
                    val durSec = (cursor.getLong(durCol) / 1000L).toInt().coerceAtLeast(1)
                    val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val mime = cursor.getString(mimeCol)?.trim().orEmpty().ifBlank { "video/mp4" }
                    val modMs = cursor.getLong(dateCol) * 1000L
                    val folderName = if (bucketCol >= 0) {
                        cursor.getString(bucketCol)?.trim().orEmpty().ifBlank { "Local Video" }
                    } else "Local Video"

                    val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, mediaId).toString()

                    results.add(
                        TrackEntity(
                            id = "local_video_$mediaId",
                            youtubeVideoId = "",
                            title = title,
                            artist = "Local Video",
                            album = "Device Videos",
                            durationSec = durSec,
                            thumbnailUrl = contentUri,
                            remoteAudioUrl = contentUri,
                            localFilePath = contentUri,
                            isDownloaded = true,
                            downloadedFolderName = folderName,
                            fileSizeBytes = sizeBytes,
                            downloadedMediaType = "MP4 Video",
                            category = "Local Video",
                            bitrateKbps = 192,
                            downloadedAt = modMs,
                            downloadedMimeType = mime,
                            mediaStoreUri = contentUri
                        )
                    )
                }
            }
        }
        return results
    }
}
