package com.royalyt.music.util.converter

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

sealed interface Mp4ConversionResult {
    data class Success(
        val outputUri: String,
        val outputFilePath: String,
        val outputDisplayName: String,
        val fileSizeBytes: Long,
        val durationSec: Int
    ) : Mp4ConversionResult

    data class Failure(val reason: String) : Mp4ConversionResult
}

/**
 * Native On-Device MP4 Video -> M4A (AAC) Audio Converter (SN13):
 * - Runs completely offline on Dispatchers.IO using Android MediaExtractor + MediaMuxer
 *   (fast lossless AAC remux when source audio is AAC/MP4A, with MediaCodec AAC transcode fallback).
 * - Registers the extracted audio file into MediaStore Downloads/Music so it is immediately
 *   discoverable by ExoPlayer and system music apps.
 */
object Mp4ToAudioConverter {

    private const val READ_BUFFER_SIZE = 512 * 1024

    suspend fun convertToAudio(
        context: Context,
        sourcePathOrUri: String,
        desiredTitle: String,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Mp4ConversionResult = withContext(Dispatchers.IO) {
        if (sourcePathOrUri.isBlank()) {
            return@withContext Mp4ConversionResult.Failure("Source video path is empty")
        }

        val extractor = MediaExtractor()
        var tempOutputFile: File? = null
        try {
            onProgress(0.05f, "Opening video container...")
            setExtractorDataSource(context, extractor, sourcePathOrUri)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                return@withContext Mp4ConversionResult.Failure("No audio track found inside this video file")
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else 0L
            val durationSec = (durationUs / 1_000_000L).toInt().coerceAtLeast(0)

            val sanitizedBase = desiredTitle
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifBlank { "Converted_Audio_${System.currentTimeMillis()}" }
                .take(64)

            val outDir = File(context.cacheDir, "mp4_audio_convert").apply { mkdirs() }
            tempOutputFile = File(outDir, "${sanitizedBase}_${System.currentTimeMillis()}.m4a")

            extractor.selectTrack(audioTrackIndex)
            val isDirectAacCompatible = mime.contains("mp4a") || mime.contains("aac")

            if (isDirectAacCompatible) {
                onProgress(0.15f, "Extracting high-speed AAC audio stream...")
                remuxAudioTrack(extractor, audioFormat, tempOutputFile, durationUs) { pct ->
                    onProgress(0.15f + pct * 0.72f, "Extracting audio ${(pct * 100).toInt()}%")
                }
            } else {
                onProgress(0.15f, "Transcoding audio track ($mime) to AAC...")
                transcodeToAacM4a(extractor, audioFormat, tempOutputFile, durationUs) { pct ->
                    onProgress(0.15f + pct * 0.72f, "Encoding AAC ${(pct * 100).toInt()}%")
                }
            }

            if (!tempOutputFile.exists() || tempOutputFile.length() < 1024L) {
                return@withContext Mp4ConversionResult.Failure("Converted audio file is empty")
            }

            onProgress(0.92f, "Saving audio to Music/RoyalYTMusic...")
            val finalFileName = "${sanitizedBase}.m4a"
            val saved = saveConvertedFileToLibrary(context, tempOutputFile, finalFileName)
            onProgress(1f, "Conversion complete")

            Mp4ConversionResult.Success(
                outputUri = saved.first,
                outputFilePath = saved.second,
                outputDisplayName = finalFileName,
                fileSizeBytes = saved.third,
                durationSec = durationSec
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Mp4ConversionResult.Failure(e.message?.take(120) ?: "Failed to convert MP4 to audio")
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                tempOutputFile?.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun setExtractorDataSource(context: Context, extractor: MediaExtractor, pathOrUri: String) {
        if (pathOrUri.startsWith("content://", ignoreCase = true) ||
            pathOrUri.startsWith("file://", ignoreCase = true)
        ) {
            extractor.setDataSource(context, Uri.parse(pathOrUri), null)
        } else {
            val file = File(pathOrUri)
            if (!file.exists()) throw IllegalStateException("File does not exist: $pathOrUri")
            extractor.setDataSource(file.absolutePath)
        }
    }

    private suspend fun remuxAudioTrack(
        extractor: MediaExtractor,
        audioFormat: MediaFormat,
        outputFile: File,
        durationUs: Long,
        onProgress: (Float) -> Unit
    ) {
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        try {
            val trackIdx = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(READ_BUFFER_SIZE)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastReported = -1

            while (true) {
                currentCoroutineContext().ensureActive()
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                bufferInfo.flags = extractor.sampleFlags
                muxer.writeSampleData(trackIdx, buffer, bufferInfo)

                if (durationUs > 0L) {
                    val pct = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                    val step = (pct * 100f).toInt()
                    if (step != lastReported) {
                        lastReported = step
                        onProgress(pct)
                    }
                }
                extractor.advance()
            }
        } finally {
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private suspend fun transcodeToAacM4a(
        extractor: MediaExtractor,
        inputFormat: MediaFormat,
        outputFile: File,
        durationUs: Long,
        onProgress: (Float) -> Unit
    ) {
        val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
            ?: throw IllegalStateException("Missing audio MIME type")
        val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44100
        val channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
        } else 2

        val decoder = MediaCodec.createDecoderByType(inputMime)
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var muxerStarted = false
        var muxerTrackIdx = -1

        try {
            decoder.configure(inputFormat, null, null, 0)
            val encodeFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, READ_BUFFER_SIZE)
            }
            encoder.configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)

            decoder.start()
            encoder.start()

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var lastReported = -1

            while (!encoderDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)
                        if (buf != null) {
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val decodedBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (decodedBuf != null && decInfo.size > 0) {
                            val encInIdx = encoder.dequeueInputBuffer(10_000L)
                            if (encInIdx >= 0) {
                                val encBuf = encoder.getInputBuffer(encInIdx)
                                if (encBuf != null) {
                                    encBuf.clear()
                                    val copyLen = minOf(encBuf.remaining(), decInfo.size)
                                    val slice = decodedBuf.duplicate()
                                    slice.position(decInfo.offset)
                                    slice.limit(decInfo.offset + copyLen)
                                    encBuf.put(slice)
                                    encoder.queueInputBuffer(
                                        encInIdx,
                                        0,
                                        copyLen,
                                        decInfo.presentationTimeUs,
                                        if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                                    )
                                }
                            }
                        } else if (isEos) {
                            val encInIdx = encoder.dequeueInputBuffer(10_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) decoderDone = true
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
                    if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerTrackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        continue
                    }
                    if (encOutIdx >= 0) {
                        val encData = encoder.getOutputBuffer(encOutIdx)
                        if (encData != null && encInfo.size > 0 && muxerStarted &&
                            (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            encData.position(encInfo.offset)
                            encData.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxerTrackIdx, encData, encInfo)
                            if (durationUs > 0L) {
                                val pct = (encInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                                val step = (pct * 100f).toInt()
                                if (step != lastReported) {
                                    lastReported = step
                                    onProgress(pct)
                                }
                            }
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                            break
                        }
                    }
                }
            }
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun saveConvertedFileToLibrary(
        context: Context,
        tempFile: File,
        fileName: String
    ): Triple<String, String, Long> {
        val sizeBytes = tempFile.length()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/RoyalYTMusic")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        tempFile.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: throw IllegalStateException("Could not open MediaStore audio output stream")
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return Triple(uri.toString(), "${Environment.DIRECTORY_MUSIC}/RoyalYTMusic/$fileName", sizeBytes)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            }
        }

        val appMusicDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "RoyalYTMusic").apply {
            mkdirs()
        }
        val destFile = resolveUniqueFile(appMusicDir, fileName)
        tempFile.copyTo(destFile, overwrite = false)
        return Triple(Uri.fromFile(destFile).toString(), destFile.absolutePath, destFile.length())
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($index)$ext")
            index++
        }
        return candidate
    }
}
