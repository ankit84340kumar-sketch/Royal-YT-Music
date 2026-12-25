package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale

data class PublicMediaSaveResult(
    val storedPath: String,
    val mediaStoreUri: String?
)

/**
 * Handles offline media container verification (`MediaExtractor` + magic-byte checks),
 * ID3v2.3 / M4A `ilst` tag & cover art embedding, MediaStore (`API 29+`) output,
 * and legacy public folder (`API 24-28`) output into `Music/RoyalYTMusic` or `Movies/RoyalYTMusic`.
 */
object OfflineMediaStorageHelper {

    private const val IO_BUFFER_BYTES = 128 * 1024

    fun verifyMediaFileWithExtractor(context: Context, file: File, isVideo: Boolean): Boolean {
        if (!file.exists() || file.length() < LocalMediaDownloadEngine.MIN_VALID_MEDIA_BYTES) return false
        return verifyMediaPathOrUriWithExtractor(context, file.absolutePath, isVideo)
    }

    fun verifyMediaPathOrUriWithExtractor(
        context: Context,
        pathOrUri: String,
        isVideo: Boolean
    ): Boolean {
        if (LocalMediaDownloadEngine.getOfflineMediaSizeBytes(context, pathOrUri) <
            LocalMediaDownloadEngine.MIN_VALID_MEDIA_BYTES
        ) {
            return false
        }
        if (!hasValidMediaLeadingBytes(context, pathOrUri)) return false

        var extractor: MediaExtractor? = null
        return try {
            extractor = MediaExtractor()
            if (LocalMediaDownloadEngine.isContentUri(pathOrUri)) {
                extractor.setDataSource(context, Uri.parse(pathOrUri), null)
            } else {
                extractor.setDataSource(pathOrUri)
            }
            val trackCount = extractor.trackCount
            if (trackCount <= 0) return false

            var matchedTrackIndex = -1
            var durationUs = -1L
            for (i in 0 until trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
                val matchesType = if (isVideo) {
                    mime.startsWith("video/")
                } else {
                    mime.startsWith("audio/") || mime.startsWith("video/")
                }
                if (!matchesType) continue

                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = fmt.getLong(MediaFormat.KEY_DURATION)
                    if (durationUs <= 0L) return false
                }
                if (mime.startsWith("video/")) {
                    val w = if (fmt.containsKey(MediaFormat.KEY_WIDTH)) fmt.getInteger(MediaFormat.KEY_WIDTH) else 1
                    val h = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 1
                    if (w <= 0 || h <= 0) return false
                } else if (mime.startsWith("audio/")) {
                    val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 1
                    if (sr <= 0) return false
                }
                matchedTrackIndex = i
                break
            }
            if (matchedTrackIndex < 0) return false

            extractor.selectTrack(matchedTrackIndex)
            val sampleBuf = ByteBuffer.allocate(64 * 1024)
            var validSamples = 0
            for (step in 0 until 3) {
                sampleBuf.clear()
                val sampleSize = extractor.readSampleData(sampleBuf, 0)
                if (sampleSize <= 0) break
                validSamples++
                if (!extractor.advance()) break
            }
            val minSamples = if (durationUs >= 1_500_000L) 2 else 1
            validSamples >= minSamples
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor?.release() }
        }
    }

    private fun hasValidMediaLeadingBytes(context: Context, pathOrUri: String): Boolean {
        val header = ByteArray(16)
        val readCount = try {
            if (LocalMediaDownloadEngine.isContentUri(pathOrUri)) {
                context.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { it.read(header) } ?: -1
            } else {
                File(pathOrUri).inputStream().use { it.read(header) }
            }
        } catch (_: Exception) {
            return false
        }
        if (readCount < 8) return false

        val prefixAscii = String(header, 0, minOf(readCount, 12), Charsets.US_ASCII).lowercase(Locale.US)
        if (prefixAscii.startsWith("<!doc") ||
            prefixAscii.startsWith("<html") ||
            prefixAscii.startsWith("<?xml") ||
            prefixAscii.startsWith("{") ||
            prefixAscii.startsWith("http/")
        ) {
            return false
        }

        val isMp4OrM4a = readCount >= 8 &&
            header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
        val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
        val isEbmlWebm = (header[0].toInt() and 0xFF) == 0x1A && (header[1].toInt() and 0xFF) == 0x45 &&
            (header[2].toInt() and 0xFF) == 0xDF && (header[3].toInt() and 0xFF) == 0xA3
        val isOgg = header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
        val isMpegSync = (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0
        val isFlacOrRiff = prefixAscii.startsWith("flac") || prefixAscii.startsWith("riff")
        return isMp4OrM4a || isId3 || isEbmlWebm || isOgg || isMpegSync || isFlacOrRiff
    }

    fun inspectVideoHeight(file: File): Int {
        var extractor: MediaExtractor? = null
        return try {
            extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                    return fmt.getInteger(MediaFormat.KEY_HEIGHT)
                }
            }
            0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { extractor?.release() }
        }
    }

    fun saveToPublicCollection(
        context: Context,
        sourceFile: File,
        displayName: String,
        track: TrackEntity,
        mimeType: String,
        isVideo: Boolean
    ): PublicMediaSaveResult? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val savedUri = saveFileToMediaStoreQPlus(context, sourceFile, displayName, track, mimeType, isVideo)
                ?: return null
            if (!verifyMediaPathOrUriWithExtractor(context, savedUri, isVideo)) {
                deleteMediaStoreEntryIfPresent(context, savedUri)
                return null
            }
            return PublicMediaSaveResult(storedPath = savedUri, mediaStoreUri = savedUri)
        }
        val hasLegacyWrite = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasLegacyWrite) return null

        return try {
            @Suppress("DEPRECATION")
            val publicBase = Environment.getExternalStoragePublicDirectory(
                if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
            ) ?: return null
            val targetDir = File(publicBase, "RoyalYTMusic").apply { if (!exists()) mkdirs() }
            if (!targetDir.exists() || !targetDir.canWrite()) return null
            val targetFile = resolveUniqueFile(targetDir, displayName)
            sourceFile.inputStream().use { inp ->
                FileOutputStream(targetFile).use { out ->
                    inp.copyTo(out, IO_BUFFER_BYTES)
                    out.flush()
                }
            }
            if (!verifyMediaFileWithExtractor(context, targetFile, isVideo)) {
                runCatching { targetFile.delete() }
                return null
            }
            MediaScannerConnection.scanFile(
                context.applicationContext,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            PublicMediaSaveResult(storedPath = targetFile.absolutePath, mediaStoreUri = null)
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("LegacyPublicSave", "Could not save to public folder", e)
            null
        }
    }

    private fun saveFileToMediaStoreQPlus(
        context: Context,
        sourceFile: File,
        displayName: String,
        track: TrackEntity,
        mimeType: String,
        isVideo: Boolean
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        var insertedUri: Uri? = null
        return try {
            if (isVideo) {
                val safeMime = if (mimeType.startsWith("video/")) mimeType else "video/mp4"
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.TITLE, track.title)
                    put(MediaStore.Video.Media.ARTIST, track.artist)
                    put(MediaStore.Video.Media.MIME_TYPE, safeMime)
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RoyalYTMusic")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    values
                ) ?: return null
                insertedUri = uri
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { inp -> inp.copyTo(out, IO_BUFFER_BYTES) }
                } ?: throw IllegalStateException("Could not open MediaStore video output stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                uri.toString()
            } else {
                val safeMime = if (mimeType.startsWith("audio/")) mimeType else "audio/mp4"
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.TITLE, track.title)
                    put(MediaStore.Audio.Media.ARTIST, track.artist)
                    put(MediaStore.Audio.Media.ALBUM, track.album.ifBlank { "Royal YT Music" })
                    put(MediaStore.Audio.Media.MIME_TYPE, safeMime)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/RoyalYTMusic")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    values
                ) ?: return null
                insertedUri = uri
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { inp -> inp.copyTo(out, IO_BUFFER_BYTES) }
                } ?: throw IllegalStateException("Could not open MediaStore audio output stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                uri.toString()
            }
        } catch (e: Exception) {
            insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
            AppDiagnosticLogger.logError("MediaStoreSave", "Could not save to MediaStore", e)
            null
        }
    }

    fun deleteMediaStoreEntryIfPresent(context: Context, mediaStoreUriString: String?) {
        if (mediaStoreUriString.isNullOrBlank()) return
        try {
            context.contentResolver.delete(Uri.parse(mediaStoreUriString), null, null)
        } catch (_: Exception) {
        }
    }

    fun embedAudioTagsAndCoverArtSafely(
        context: Context,
        httpClient: OkHttpClient,
        audioFile: File,
        extension: String,
        track: TrackEntity
    ) {
        if (!audioFile.exists() || audioFile.length() < LocalMediaDownloadEngine.MIN_VALID_MEDIA_BYTES) return
        val coverJpeg = fetchThumbnailJpegBytes(httpClient, track.thumbnailUrl)
        when (extension.lowercase(Locale.US)) {
            "mp3" -> embedId3v23IntoMp3(context, audioFile, track, coverJpeg)
            "m4a" -> embedItunesIlstIntoM4a(context, audioFile, track, coverJpeg)
        }
    }

    private fun fetchThumbnailJpegBytes(httpClient: OkHttpClient, thumbnailUrl: String): ByteArray? {
        if (!thumbnailUrl.startsWith("http", ignoreCase = true)) return null
        return try {
            val req = Request.Builder()
                .url(thumbnailUrl)
                .header("User-Agent", YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.size in 256..(512 * 1024)) bytes else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun embedId3v23IntoMp3(context: Context, audioFile: File, track: TrackEntity, coverJpeg: ByteArray?) {
        val tempTagged = File(audioFile.parentFile, "${audioFile.name}.tagged.tmp")
        try {
            val framesOut = ByteArrayOutputStream()
            fun writeTextFrame(frameId: String, value: String) {
                val clean = value.trim()
                if (clean.isEmpty()) return
                val utf8 = clean.toByteArray(Charsets.UTF_8)
                val payload = ByteArray(1 + utf8.size).apply {
                    this[0] = 3
                    System.arraycopy(utf8, 0, this, 1, utf8.size)
                }
                framesOut.write(frameId.toByteArray(Charsets.US_ASCII))
                framesOut.write(be32(payload.size))
                framesOut.write(byteArrayOf(0, 0))
                framesOut.write(payload)
            }
            writeTextFrame("TIT2", track.title)
            writeTextFrame("TPE1", track.artist)
            writeTextFrame("TALB", track.album.ifBlank { "Royal YT Music" })
            if (coverJpeg != null && coverJpeg.isNotEmpty()) {
                val apic = ByteArrayOutputStream().apply {
                    write(0)
                    write("image/jpeg".toByteArray(Charsets.ISO_8859_1))
                    write(0)
                    write(3)
                    write(0)
                    write(coverJpeg)
                }.toByteArray()
                framesOut.write("APIC".toByteArray(Charsets.US_ASCII))
                framesOut.write(be32(apic.size))
                framesOut.write(byteArrayOf(0, 0))
                framesOut.write(apic)
            }
            val framePayload = framesOut.toByteArray()
            if (framePayload.isEmpty()) return

            var skipOffset = 0L
            audioFile.inputStream().use { inp ->
                val hdr = ByteArray(10)
                if (inp.read(hdr) == 10 && hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                    val existingSize = ((hdr[6].toInt() and 0x7F) shl 21) or
                        ((hdr[7].toInt() and 0x7F) shl 14) or
                        ((hdr[8].toInt() and 0x7F) shl 7) or
                        (hdr[9].toInt() and 0x7F)
                    skipOffset = 10L + existingSize.toLong()
                }
            }
            val sz = framePayload.size
            val id3Header = byteArrayOf(
                'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0,
                ((sz ushr 21) and 0x7F).toByte(), ((sz ushr 14) and 0x7F).toByte(),
                ((sz ushr 7) and 0x7F).toByte(), (sz and 0x7F).toByte()
            )
            FileOutputStream(tempTagged).use { out ->
                out.write(id3Header)
                out.write(framePayload)
                audioFile.inputStream().use { inp ->
                    if (skipOffset > 0L) inp.skip(skipOffset)
                    inp.copyTo(out, IO_BUFFER_BYTES)
                }
                out.flush()
            }
            commitTaggedIfVerified(context, tempTagged, audioFile)
        } catch (_: Exception) {
            runCatching { tempTagged.delete() }
        }
    }

    private fun embedItunesIlstIntoM4a(context: Context, audioFile: File, track: TrackEntity, coverJpeg: ByteArray?) {
        val fileLen = audioFile.length()
        if (fileLen <= 64L || fileLen > 80L * 1024L * 1024L) return
        val tempTagged = File(audioFile.parentFile, "${audioFile.name}.m4atag.tmp")
        try {
            fun atom(type: ByteArray, payload: ByteArray): ByteArray = ByteArrayOutputStream(8 + payload.size).apply {
                write(be32(8 + payload.size))
                write(type)
                write(payload)
            }.toByteArray()
            fun dataAtom(typeInd: Int, data: ByteArray): ByteArray = atom(
                "data".toByteArray(Charsets.ISO_8859_1),
                ByteArrayOutputStream(8 + data.size).apply {
                    write(be32(typeInd))
                    write(be32(0))
                    write(data)
                }.toByteArray()
            )

            val ilstContent = ByteArrayOutputStream()
            fun addTextAtom(fourcc: ByteArray, text: String) {
                val clean = text.trim()
                if (clean.isNotEmpty()) ilstContent.write(atom(fourcc, dataAtom(1, clean.toByteArray(Charsets.UTF_8))))
            }
            addTextAtom(byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()), track.title)
            addTextAtom(byteArrayOf(0xA9.toByte(), 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte()), track.artist)
            addTextAtom(byteArrayOf(0xA9.toByte(), 'a'.code.toByte(), 'l'.code.toByte(), 'b'.code.toByte()), track.album.ifBlank { "Royal YT Music" })
            if (coverJpeg != null && coverJpeg.isNotEmpty()) {
                ilstContent.write(atom("covr".toByteArray(Charsets.ISO_8859_1), dataAtom(13, coverJpeg)))
            }
            val ilstAtom = atom("ilst".toByteArray(Charsets.ISO_8859_1), ilstContent.toByteArray())
            val hdlrPayload = ByteArray(25).apply {
                "mdir".toByteArray(Charsets.ISO_8859_1).copyInto(this, 8)
                "appl".toByteArray(Charsets.ISO_8859_1).copyInto(this, 12)
            }
            val metaAtom = atom(
                "meta".toByteArray(Charsets.ISO_8859_1),
                ByteArrayOutputStream().apply {
                    write(be32(0))
                    write(atom("hdlr".toByteArray(Charsets.ISO_8859_1), hdlrPayload))
                    write(ilstAtom)
                }.toByteArray()
            )
            val udtaAtom = atom("udta".toByteArray(Charsets.ISO_8859_1), metaAtom)

            var moovOffset = -1L
            var moovSize = -1L
            var mdatOffset = -1L
            RandomAccessFile(audioFile, "r").use { raf ->
                var pos = 0L
                val hdr = ByteArray(8)
                while (pos + 8L <= fileLen) {
                    raf.seek(pos)
                    if (raf.read(hdr) != 8) break
                    val boxSize = readU32(hdr, 0)
                    val boxType = String(hdr, 4, 4, Charsets.ISO_8859_1)
                    if (boxSize < 8L || pos + boxSize > fileLen) break
                    if (boxType == "moov") { moovOffset = pos; moovSize = boxSize }
                    else if (boxType == "mdat" && mdatOffset < 0L) mdatOffset = pos
                    pos += boxSize
                }
            }
            if (moovOffset < 0L || moovSize <= 8L || moovSize > 8L * 1024L * 1024L) return

            val moovBytes = ByteArray(moovSize.toInt())
            RandomAccessFile(audioFile, "r").use { raf -> raf.seek(moovOffset); raf.readFully(moovBytes) }
            val newMoovChildren = ByteArrayOutputStream()
            var childPos = 8
            while (childPos + 8 <= moovBytes.size) {
                val cSize = readU32(moovBytes, childPos).toInt()
                if (cSize < 8 || childPos + cSize > moovBytes.size) return
                val cType = String(moovBytes, childPos + 4, 4, Charsets.ISO_8859_1)
                if (cType != "udta") newMoovChildren.write(moovBytes, childPos, cSize)
                childPos += cSize
            }
            newMoovChildren.write(udtaAtom)
            val newMoov = atom("moov".toByteArray(Charsets.ISO_8859_1), newMoovChildren.toByteArray())
            val delta = newMoov.size.toLong() - moovSize
            if (mdatOffset > moovOffset && delta != 0L) {
                patchMp4ChunkOffsets(newMoov, 8, newMoov.size, delta)
            }
            FileOutputStream(tempTagged).use { out ->
                RandomAccessFile(audioFile, "r").use { raf ->
                    copyRangeFromRaf(raf, 0L, moovOffset, out)
                    out.write(newMoov)
                    val afterStart = moovOffset + moovSize
                    copyRangeFromRaf(raf, afterStart, fileLen - afterStart, out)
                }
                out.flush()
            }
            commitTaggedIfVerified(context, tempTagged, audioFile)
        } catch (_: Exception) {
            runCatching { tempTagged.delete() }
        }
    }

    private fun commitTaggedIfVerified(context: Context, tempTagged: File, targetFile: File) {
        if (verifyMediaFileWithExtractor(context, tempTagged, isVideo = false)) {
            targetFile.delete()
            if (!tempTagged.renameTo(targetFile)) {
                tempTagged.copyTo(targetFile, overwrite = true)
                tempTagged.delete()
            }
        } else {
            tempTagged.delete()
        }
    }

    private fun be32(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun readU32(arr: ByteArray, off: Int): Long =
        ((arr[off].toLong() and 0xFFL) shl 24) or
            ((arr[off + 1].toLong() and 0xFFL) shl 16) or
            ((arr[off + 2].toLong() and 0xFFL) shl 8) or
            (arr[off + 3].toLong() and 0xFFL)

    private fun copyRangeFromRaf(raf: RandomAccessFile, start: Long, length: Long, out: FileOutputStream) {
        if (length <= 0L) return
        raf.seek(start)
        val buf = ByteArray(IO_BUFFER_BYTES)
        var remaining = length
        while (remaining > 0L) {
            val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun patchMp4ChunkOffsets(buf: ByteArray, start: Int, end: Int, delta: Long) {
        var pos = start
        while (pos + 8 <= end) {
            val size = readU32(buf, pos).toInt()
            if (size < 8 || pos + size > end) break
            val type = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            when (type) {
                "trak", "mdia", "minf", "stbl", "edts" -> patchMp4ChunkOffsets(buf, pos + 8, pos + size, delta)
                "stco" -> if (size >= 16) {
                    val count = readU32(buf, pos + 12).toInt()
                    var off = pos + 16
                    repeat(count) {
                        if (off + 4 <= pos + size) {
                            val newVal = readU32(buf, off) + delta
                            be32(newVal.toInt()).copyInto(buf, off)
                            off += 4
                        }
                    }
                }
                "co64" -> if (size >= 16) {
                    val count = readU32(buf, pos + 12).toInt()
                    var off = pos + 16
                    repeat(count) {
                        if (off + 8 <= pos + size) {
                            var oldVal = 0L
                            for (i in 0 until 8) oldVal = (oldVal shl 8) or (buf[off + i].toLong() and 0xFFL)
                            val newVal = oldVal + delta
                            for (i in 0 until 8) buf[off + i] = ((newVal ushr ((7 - i) * 8)) and 0xFF).toByte()
                            off += 8
                        }
                    }
                }
            }
            pos += size
        }
    }

    private fun resolveUniqueFile(dir: File, displayName: String): File {
        var candidate = File(dir, displayName)
        if (!candidate.exists()) return candidate
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        val ext = if (dot > 0) displayName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($index)$ext")
            index++
        }
        return candidate
    }
}
