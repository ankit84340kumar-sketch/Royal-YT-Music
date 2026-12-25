package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Decoupled, throttled Download Progress Store (Part 3, Item 1).
 *
 * Prevents high-frequency download progress ticks from mutating `RoyalMusicUiState`
 * and recomposing the entire app tree.
 * - Throttles progress updates to at most 4 per second (250 ms) per trackId,
 *   and only emits when the percentage changes by 1% or more (or on status transitions).
 * - Exposes per-track Flows so individual cards/badges only recompose for their own `trackId`.
 */
object DownloadProgressStore {
    private const val MIN_EMIT_INTERVAL_MS = 250L // Max 4 emissions/sec per download

    private val _progressMap = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progressMap: StateFlow<Map<String, Float>> = _progressMap.asStateFlow()
    val downloadingProgress: StateFlow<Map<String, Float>> get() = progressMap

    private val _detailsMap = MutableStateFlow<Map<String, DownloadProgressInfo>>(emptyMap())
    val detailsMap: StateFlow<Map<String, DownloadProgressInfo>> = _detailsMap.asStateFlow()
    val downloadingDetails: StateFlow<Map<String, DownloadProgressInfo>> get() = detailsMap

    private val _completedHistory = MutableStateFlow<List<DownloadProgressInfo>>(emptyList())
    val completedHistory: StateFlow<List<DownloadProgressInfo>> = _completedHistory.asStateFlow()

    private val _failedDownloads = MutableStateFlow<List<FailedDownloadItem>>(emptyList())
    val failedDownloads: StateFlow<List<FailedDownloadItem>> = _failedDownloads.asStateFlow()

    private val _noticeEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val noticeEvents: SharedFlow<String> = _noticeEvents.asSharedFlow()

    private val lastEmitTimeMs = ConcurrentHashMap<String, Long>()
    private val lastEmittedPercent = ConcurrentHashMap<String, Int>()
    private val lastEmittedBytes = ConcurrentHashMap<String, Long>()
    private val lastEmittedStatus = ConcurrentHashMap<String, DownloadQueueItemStatus>()

    fun isTrackActiveOrQueued(trackId: String): Boolean =
        _progressMap.value.containsKey(trackId) || _detailsMap.value.containsKey(trackId)

    fun onDownloadQueued(
        track: TrackEntity,
        folder: FolderEntity,
        format: DownloadFormatOption
    ) {
        val queuedInfo = DownloadProgressInfo(
            trackId = track.id,
            trackTitle = track.title,
            artistName = track.artist,
            thumbnailUrl = track.thumbnailUrl,
            folderName = folder.name,
            progress = 0.02f,
            speedLabel = "Queued • ${format.badge}",
            formatBadge = format.badge,
            status = DownloadQueueItemStatus.QUEUED
        )
        emitProgress(queuedInfo, forceImmediate = true)
    }

    fun emitProgress(
        info: DownloadProgressInfo,
        forceImmediate: Boolean = false,
        force: Boolean = false
    ) {
        val trackId = info.trackId
        val now = System.currentTimeMillis()
        val pct = info.percentageInt
        val prevStatus = lastEmittedStatus[trackId]
        val statusChanged = prevStatus != info.status
        val shouldForce = forceImmediate || force

        if (!shouldForce && !statusChanged && info.status == DownloadQueueItemStatus.DOWNLOADING) {
            val prevTime = lastEmitTimeMs[trackId] ?: 0L
            val prevPct = lastEmittedPercent[trackId] ?: -10
            val prevBytes = lastEmittedBytes[trackId] ?: -1L
            val bytesDelta = abs(info.downloadedBytes - prevBytes)
            if (now - prevTime < MIN_EMIT_INTERVAL_MS || (abs(pct - prevPct) < 1 && bytesDelta < 262_144L)) {
                return
            }
        }

        lastEmitTimeMs[trackId] = now
        lastEmittedPercent[trackId] = pct
        lastEmittedBytes[trackId] = info.downloadedBytes
        lastEmittedStatus[trackId] = info.status

        _progressMap.update { it + (trackId to info.progress.coerceIn(0f, 1f)) }
        _detailsMap.update { it + (trackId to info) }
    }

    fun markPaused(trackId: String, reasonLabel: String = "Paused") {
        val current = _detailsMap.value[trackId] ?: return
        val updated = current.copy(
            status = DownloadQueueItemStatus.PAUSED,
            speedLabel = "$reasonLabel • ${current.formatBadge}",
            etaLabel = "Tap Resume"
        )
        emitProgress(updated, forceImmediate = true)
    }

    fun markResumed(trackId: String) {
        val current = _detailsMap.value[trackId] ?: return
        val updated = current.copy(
            status = DownloadQueueItemStatus.DOWNLOADING,
            speedLabel = "Resuming ${current.formatBadge}…",
            etaLabel = "Calculating…"
        )
        emitProgress(updated, forceImmediate = true)
    }

    fun removeActive(trackId: String) {
        lastEmitTimeMs.remove(trackId)
        lastEmittedPercent.remove(trackId)
        lastEmittedBytes.remove(trackId)
        lastEmittedStatus.remove(trackId)
        _progressMap.update { if (it.containsKey(trackId)) it - trackId else it }
        _detailsMap.update { if (it.containsKey(trackId)) it - trackId else it }
    }

    fun removeTrack(trackId: String) = removeActive(trackId)

    fun clearAllActive() {
        lastEmitTimeMs.clear()
        lastEmittedPercent.clear()
        lastEmittedBytes.clear()
        lastEmittedStatus.clear()
        _progressMap.value = emptyMap()
        _detailsMap.value = emptyMap()
    }

    fun clearAll() = clearAllActive()

    fun recordCompleted(info: DownloadProgressInfo) {
        removeActive(info.trackId)
        _failedDownloads.update { list -> list.filterNot { it.track.id == info.trackId } }
        _completedHistory.update { list ->
            (listOf(info) + list.filterNot { it.trackId == info.trackId }).take(50)
        }
    }

    fun clearCompletedHistory() {
        _completedHistory.value = emptyList()
    }

    fun recordFailed(item: FailedDownloadItem) {
        removeActive(item.track.id)
        _failedDownloads.update { list ->
            (listOf(item) + list.filterNot { it.track.id == item.track.id }).take(50)
        }
    }

    fun removeFailed(trackId: String) {
        _failedDownloads.update { list -> list.filterNot { it.track.id == trackId } }
    }

    fun setFailedDownloads(items: List<FailedDownloadItem>) {
        _failedDownloads.value = items.take(50)
    }

    fun postNotice(message: String) {
        if (message.isNotBlank()) {
            _noticeEvents.tryEmit(message)
        }
    }

    fun observeTrackProgress(trackId: String): Flow<Float?> =
        _progressMap.map { it[trackId] }.distinctUntilChanged()

    fun observeTrackDetail(trackId: String): Flow<DownloadProgressInfo?> =
        _detailsMap.map { it[trackId] }.distinctUntilChanged()

    @Composable
    fun rememberTrackDownloadProgress(trackId: String): Float? {
        val flow = remember(trackId) { observeTrackProgress(trackId) }
        return flow.collectAsStateWithLifecycle(initialValue = _progressMap.value[trackId]).value
    }

    @Composable
    fun rememberTrackDownloadDetail(trackId: String): DownloadProgressInfo? {
        val flow = remember(trackId) { observeTrackDetail(trackId) }
        return flow.collectAsStateWithLifecycle(initialValue = _detailsMap.value[trackId]).value
    }
}

@Immutable
data class DiagnosticErrorEntry(
    val id: Long = System.nanoTime(),
    val timestampMs: Long = System.currentTimeMillis(),
    val category: String,
    val title: String,
    val reason: String,
    val stackSummary: String = ""
) {
    val formattedTime: String
        get() = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(timestampMs))
}

@Immutable
data class ResolutionStepDiagnostic(
    val clientName: String,
    val httpCode: Int? = null,
    val playabilityStatus: String? = null,
    val playabilityReason: String? = null,
    val urlReturned: Boolean = false,
    val probeHttpCode: Int? = null,
    val detail: String = ""
) {
    fun toCompactLine(): String = buildString {
        append(clientName)
        if (httpCode != null) append(" | HTTP $httpCode")
        if (!playabilityStatus.isNullOrBlank()) {
            append(" | status=$playabilityStatus")
            if (!playabilityReason.isNullOrBlank()) {
                append(" (${playabilityReason.take(90)})")
            }
        }
        append(if (urlReturned) " | url=YES" else " | url=NO")
        if (probeHttpCode != null) {
            append(" | probe=HTTP $probeHttpCode")
        }
        if (detail.isNotBlank()) {
            append(" | ${detail.take(100)}")
        }
    }
}

@Immutable
data class StreamResolutionAttempt(
    val id: Long = System.nanoTime(),
    val timestampMs: Long = System.currentTimeMillis(),
    val operation: String, // PLAYBACK_AUDIO, PLAYBACK_VIDEO, SHORTS, DOWNLOAD_AUDIO, DOWNLOAD_VIDEO, DOWNLOAD_DASH
    val videoId: String,
    val trackTitle: String,
    val isLoggedIn: Boolean,
    val succeeded: Boolean,
    val summary: String,
    val steps: List<ResolutionStepDiagnostic>
) {
    val formattedTime: String
        get() = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(timestampMs))

    fun toCopyableText(): String = buildString {
        appendLine("[$formattedTime] $operation • $trackTitle ($videoId)")
        appendLine("Account: ${if (isLoggedIn) "Signed In" else "Signed Out"} | Result: ${if (succeeded) "OK" else "FAILED"} — $summary")
        if (steps.isEmpty()) {
            appendLine("  (no resolver steps recorded)")
        } else {
            steps.forEachIndexed { idx, step ->
                appendLine("  ${idx + 1}. ${step.toCompactLine()}")
            }
        }
    }.trimEnd()

    fun toShortBannerReason(): String {
        if (steps.isEmpty()) return summary
        val stepSummaries = steps.joinToString(" -> ") { step ->
            val parts = mutableListOf<String>()
            parts.add(step.clientName)
            step.httpCode?.let { parts.add("HTTP $it") }
            step.playabilityStatus?.takeIf { it.isNotBlank() }?.let { st ->
                val r = step.playabilityReason?.takeIf { it.isNotBlank() }?.take(45)
                parts.add(if (r != null) "$st:$r" else st)
            }
            parts.add(if (step.urlReturned) "url=OK" else "url=NO")
            step.probeHttpCode?.let { parts.add("probe=$it") }
            if (step.httpCode == null && step.playabilityStatus.isNullOrBlank() && step.detail.isNotBlank()) {
                parts.add(step.detail.take(55))
            }
            parts.joinToString(" ")
        }
        return stepSummaries
    }
}

/**
 * Centralized Stream Resolution & Error Diagnostic Logger.
 * - Keeps the last 20 playback/download stream resolution attempts (every client step, HTTP code,
 *   playabilityStatus + reason, URL presence, and 1-byte Range probe HTTP status).
 * - Keeps the last 50 runtime/crash error log entries.
 */
object AppDiagnosticLogger {
    private const val MAX_LOG_ENTRIES = 50
    private const val MAX_STREAM_ATTEMPTS = 20
    private const val DEFAULT_TAG = "RoyalYTDiag"

    private val _entries = MutableStateFlow<List<DiagnosticErrorEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticErrorEntry>> = _entries.asStateFlow()

    private val _streamAttempts = MutableStateFlow<List<StreamResolutionAttempt>>(emptyList())
    val streamAttempts: StateFlow<List<StreamResolutionAttempt>> = _streamAttempts.asStateFlow()

    @Volatile
    private var crashHookInstalled = false

    fun installUncaughtExceptionHook() {
        if (crashHookInstalled) return
        synchronized(this) {
            if (crashHookInstalled) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    recordError(
                        category = "CRASH",
                        title = "Uncaught exception on ${thread.name}",
                        reason = throwable.message ?: throwable.javaClass.simpleName,
                        throwable = throwable
                    )
                } catch (_: Throwable) {
                } finally {
                    previous?.uncaughtException(thread, throwable)
                }
            }
            crashHookInstalled = true
        }
    }

    fun recordStreamAttempt(attempt: StreamResolutionAttempt) {
        Log.i(
            "$DEFAULT_TAG:${attempt.operation}",
            "${attempt.videoId} (${if (attempt.succeeded) "OK" else "FAIL"}): ${attempt.toShortBannerReason()}"
        )
        _streamAttempts.update { current ->
            (listOf(attempt) + current).take(MAX_STREAM_ATTEMPTS)
        }
    }

    fun getLatestAttemptForVideo(videoId: String): StreamResolutionAttempt? {
        val clean = videoId.removePrefix("yt_live_").removePrefix("yt_").removePrefix("yt_short_").trim()
        return _streamAttempts.value.firstOrNull {
            it.videoId == clean || it.videoId == videoId
        } ?: _streamAttempts.value.firstOrNull()
    }

    fun buildCopyableDiagnosticForVideo(videoId: String, fallbackError: String? = null): String {
        val attempt = getLatestAttemptForVideo(videoId)
        return buildString {
            if (attempt != null) {
                appendLine(attempt.toCopyableText())
            } else if (!fallbackError.isNullOrBlank()) {
                appendLine("Diagnostic: $fallbackError")
            } else {
                appendLine("No resolution attempt recorded for $videoId.")
            }
        }.trim()
    }

    fun logError(
        category: String,
        reason: String,
        throwable: Throwable? = null
    ) {
        recordError(
            category = category,
            title = category,
            reason = reason,
            throwable = throwable
        )
    }

    fun recordError(
        category: String,
        title: String,
        reason: String,
        throwable: Throwable? = null
    ) {
        val cleanReason = reason.ifBlank {
            throwable?.message?.takeIf { it.isNotBlank() }
                ?: throwable?.javaClass?.simpleName
                ?: "Unknown error"
        }
        Log.w("$DEFAULT_TAG:$category", "$title — $cleanReason", throwable)
        val stackSnippet = throwable?.stackTrace
            ?.take(4)
            ?.joinToString(" <- ") { "${it.fileName ?: it.className}:${it.lineNumber}" }
            .orEmpty()
        val entry = DiagnosticErrorEntry(
            category = category,
            title = title,
            reason = cleanReason,
            stackSummary = stackSnippet
        )
        _entries.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    fun clearLogs() {
        _entries.value = emptyList()
        _streamAttempts.value = emptyList()
    }

    fun clear() = clearLogs()

    fun exportCopyableText(): String = buildCopyableReport()

    fun buildCopyableReport(): String {
        val attempts = _streamAttempts.value
        val list = _entries.value
        val adSummary = runCatching { com.royalyt.music.util.ads.AdManager.buildDiagnosticsSummary() }
            .getOrDefault("Start.io Diagnostics unavailable")
        return buildString {
            appendLine("Royal YT Music — Playback, Download & Ad Diagnostics")
            appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("============================================================")
            appendLine("START.IO AD DIAGNOSTICS:")
            appendLine(adSummary)
            appendLine("------------------------------------------------------------")
            if (attempts.isNotEmpty()) {
                appendLine("STREAM & DOWNLOAD ATTEMPTS (last ${attempts.size}/$MAX_STREAM_ATTEMPTS):")
                appendLine("------------------------------------------------------------")
                attempts.forEachIndexed { idx, attempt ->
                    appendLine("#${idx + 1} ${attempt.toCopyableText()}")
                    appendLine()
                }
            }
            if (list.isNotEmpty()) {
                appendLine("RUNTIME & ERROR LOG (${list.size}/$MAX_LOG_ENTRIES):")
                appendLine("------------------------------------------------------------")
                list.forEachIndexed { idx, item ->
                    appendLine("${idx + 1}. [${item.formattedTime}] [${item.category}] ${item.title}")
                    appendLine("   Reason: ${item.reason}")
                    if (item.stackSummary.isNotBlank()) {
                        appendLine("   Trace:  ${item.stackSummary}")
                    }
                }
            }
            if (attempts.isEmpty() && list.isEmpty()) {
                appendLine("(No playback stream failures or runtime errors recorded.)")
            }
        }.trimEnd()
    }
}
