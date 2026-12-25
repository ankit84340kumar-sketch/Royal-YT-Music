package com.royalyt.music.service.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.royalyt.music.MainActivity
import com.royalyt.music.R
import com.royalyt.music.data.local.ActiveQualityPolicyHolder
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.DownloadQueueEntity
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.RoyalMusicDatabase
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.ConcurrencyPermitLease
import com.royalyt.music.data.repository.DownloadProgressInfo
import com.royalyt.music.data.repository.DownloadProgressStore
import com.royalyt.music.data.repository.DownloadQueueItemStatus
import com.royalyt.music.data.repository.FailedDownloadItem
import com.royalyt.music.data.repository.LocalDownloadResult
import com.royalyt.music.data.repository.LocalMediaDownloadEngine
import com.royalyt.music.data.repository.MusicRepository
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.network.NetworkStatus
import com.royalyt.music.util.permissions.NotificationChannelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

sealed class DownloadServiceEvent {
    data class Started(val track: TrackEntity, val folder: FolderEntity, val format: DownloadFormatOption) : DownloadServiceEvent()
    data class Completed(
        val track: TrackEntity,
        val folder: FolderEntity,
        val format: DownloadFormatOption,
        val fileSizeBytes: Long,
        val fallbackNotice: String? = null
    ) : DownloadServiceEvent()
    data class Failed(
        val track: TrackEntity,
        val folder: FolderEntity,
        val format: DownloadFormatOption,
        val reason: String
    ) : DownloadServiceEvent()
    data class StatusNotice(val message: String) : DownloadServiceEvent()
}

/**
 * Background-surviving Foreground Service (`dataSync`) executing the Room-persisted download queue
 * with up to 3 parallel downloads, cooperative pause/resume, Wi-Fi-only auto-pause, silent grouped
 * progress updates on [NotificationChannelManager.CHANNEL_DOWNLOAD_PROGRESS], and audible
 * completion/failure notifications on [NotificationChannelManager.CHANNEL_GENERAL_ALERTS].
 */
class DownloadForegroundService : Service() {

    companion object {
        private const val GROUPED_NOTIFICATION_ID = 7399
        private const val MAX_CONCURRENT_DOWNLOADS = 3
        private const val MAX_FAILED_HISTORY = 50
        private const val NOTIFICATION_UPDATE_THROTTLE_MS = 1000L

        const val ACTION_ENQUEUE = "com.royalyt.music.service.action.ENQUEUE"
        const val ACTION_RESUME_PENDING = "com.royalyt.music.service.action.RESUME_PENDING"
        const val ACTION_PAUSE_TRACK = "com.royalyt.music.service.action.PAUSE_TRACK"
        const val ACTION_RESUME_TRACK = "com.royalyt.music.service.action.RESUME_TRACK"
        const val ACTION_CANCEL_TRACK = "com.royalyt.music.service.action.CANCEL_TRACK"
        const val ACTION_PAUSE_ALL = "com.royalyt.music.service.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.royalyt.music.service.action.RESUME_ALL"
        const val ACTION_CANCEL_ALL = "com.royalyt.music.service.action.CANCEL_ALL"
        const val ACTION_RETRY_ALL_FAILED = "com.royalyt.music.service.action.RETRY_ALL_FAILED"
        const val ACTION_CLEAR_COMPLETED = "com.royalyt.music.service.action.CLEAR_COMPLETED"

        private val _events = MutableSharedFlow<DownloadServiceEvent>(extraBufferCapacity = 32)
        val events: SharedFlow<DownloadServiceEvent> = _events.asSharedFlow()

        private val _failedDownloads = MutableStateFlow<List<FailedDownloadItem>>(emptyList())
        val failedDownloads: StateFlow<List<FailedDownloadItem>> = _failedDownloads.asStateFlow()

        private val _isPausedForWifi = MutableStateFlow(false)
        val isPausedForWifi: StateFlow<Boolean> = _isPausedForWifi.asStateFlow()

        fun enqueueDownload(
            context: Context,
            trackId: String,
            folderId: Long,
            formatOption: DownloadFormatOption
        ) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DownloadForegroundService::class.java).apply {
                action = ACTION_ENQUEUE
                putExtra(LocalMediaDownloadEngine.EXTRA_TRACK_ID, trackId)
                putExtra(LocalMediaDownloadEngine.EXTRA_FOLDER_ID, folderId)
                putExtra(LocalMediaDownloadEngine.EXTRA_FORMAT_ID, formatOption.id)
            }
            startServiceSafely(appCtx, intent)
        }

        fun resumePendingQueue(context: Context) {
            val appCtx = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = RoyalMusicDatabase.getInstance(appCtx).musicDao()
                    val hasPending = dao.getDownloadQueueOnce().any { row ->
                        row.status == DownloadQueueItemStatus.QUEUED.name ||
                            row.status == DownloadQueueItemStatus.DOWNLOADING.name ||
                            row.status == DownloadQueueItemStatus.PAUSED.name
                    }
                    if (!hasPending) return@launch
                    val intent = Intent(appCtx, DownloadForegroundService::class.java).apply {
                        action = ACTION_RESUME_PENDING
                    }
                    startServiceSafely(appCtx, intent)
                } catch (_: Exception) {
                }
            }
        }

        fun sendTrackAction(context: Context, action: String, trackId: String) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DownloadForegroundService::class.java).apply {
                this.action = action
                putExtra(LocalMediaDownloadEngine.EXTRA_TRACK_ID, trackId)
            }
            startServiceSafely(appCtx, intent)
        }

        fun sendGlobalAction(context: Context, action: String) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DownloadForegroundService::class.java).apply {
                this.action = action
            }
            startServiceSafely(appCtx, intent)
        }

        fun dismissFailedDownload(trackId: String) {
            _failedDownloads.update { list -> list.filterNot { it.track.id == trackId } }
        }

        private fun startServiceSafely(context: Context, intent: Intent) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                try {
                    context.startService(intent)
                } catch (inner: Exception) {
                    AppDiagnosticLogger.logError("DownloadServiceStart", "Could not start DownloadForegroundService", inner)
                }
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencySemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val wifiAutoPausedIds = ConcurrentHashMap.newKeySet<String>()
    private val networkAutoPausedIds = ConcurrentHashMap.newKeySet<String>()
    private val completedInBatch = AtomicInteger(0)
    private val pendingCommandOps = AtomicInteger(0)
    private val lastGroupedNotifUpdateMs = AtomicLong(0L)
    private val isForegroundStarted = AtomicBoolean(false)

    @Volatile
    private var latestStartId: Int = -1

    private lateinit var database: RoyalMusicDatabase
    private lateinit var repository: MusicRepository
    private lateinit var networkMonitor: NetworkMonitor

    @Volatile
    private var cachedLargeIcon: Bitmap? = null
    private var serviceWakeLock: PowerManager.WakeLock? = null
    private val lastWakeLockAcquireMs = AtomicLong(0L)

    override fun onCreate() {
        super.onCreate()
        database = RoyalMusicDatabase.getInstance(applicationContext)
        repository = MusicRepository(applicationContext, database.musicDao())
        networkMonitor = NetworkMonitor(applicationContext)
        NotificationChannelManager.createAllChannels(this)
        promoteToForegroundWithGroupedNotification(force = true, requireStartForeground = true)
        observeNetworkChangesForWifiPolicy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        NotificationChannelManager.createAllChannels(this)
        promoteToForegroundWithGroupedNotification(force = true, requireStartForeground = true)

        val action = intent?.action ?: ACTION_RESUME_PENDING
        val trackId = intent?.getStringExtra(LocalMediaDownloadEngine.EXTRA_TRACK_ID).orEmpty()
        val folderId = intent?.getLongExtra(LocalMediaDownloadEngine.EXTRA_FOLDER_ID, -1L) ?: -1L
        val formatId = intent?.getStringExtra(LocalMediaDownloadEngine.EXTRA_FORMAT_ID).orEmpty()

        when (action) {
            ACTION_ENQUEUE, LocalMediaDownloadEngine.ACTION_RETRY_FAILED_DOWNLOAD -> {
                if (trackId.isNotBlank()) {
                    val format = DownloadFormatOption.fromId(formatId)
                    runPendingOp { enqueueAndLaunch(trackId, folderId, format) }
                } else {
                    checkIdleAndStopIfDone()
                }
            }
            ACTION_RESUME_PENDING -> runPendingOp { resumeUnfinishedQueueFromDatabase() }
            ACTION_PAUSE_TRACK -> if (trackId.isNotBlank()) pauseSingleDownload(trackId, isWifiAutoPause = false)
            ACTION_RESUME_TRACK -> if (trackId.isNotBlank()) resumeSingleDownload(trackId)
            ACTION_CANCEL_TRACK -> if (trackId.isNotBlank()) cancelSingleDownload(trackId)
            ACTION_PAUSE_ALL -> pauseAllActiveDownloads(isWifiAutoPause = false)
            ACTION_RESUME_ALL -> resumeAllPausedDownloads()
            ACTION_CANCEL_ALL -> cancelAllDownloads()
            ACTION_RETRY_ALL_FAILED -> runPendingOp { retryAllFailedDownloadsInternal() }
            ACTION_CLEAR_COMPLETED -> runPendingOp {
                database.musicDao().deleteDownloadQueueByStatus(DownloadQueueItemStatus.COMPLETED.name)
            }
            else -> checkIdleAndStopIfDone()
        }

        return START_NOT_STICKY
    }

    private fun runPendingOp(block: suspend () -> Unit) {
        pendingCommandOps.incrementAndGet()
        serviceScope.launch {
            try {
                block()
            } finally {
                pendingCommandOps.decrementAndGet()
                checkIdleAndStopIfDone()
            }
        }
    }

    private fun observeNetworkChangesForWifiPolicy() {
        serviceScope.launch {
            var previousStatus: NetworkStatus? = null
            networkMonitor.networkStatusFlow.collect { status ->
                val wifiOnly = ActiveQualityPolicyHolder.downloadOverWifiOnly
                val transportChanged = previousStatus != null &&
                    previousStatus?.isOnline == true &&
                    status.isOnline &&
                    (previousStatus?.isWifi != status.isWifi ||
                        previousStatus?.isMeteredMobileData != status.isMeteredMobileData)

                if (status.isOnline && (!wifiOnly || status.isWifi)) {
                    runCatching { LocalMediaDownloadEngine.sharedDownloadHttpClient.connectionPool.evictAll() }
                    if (transportChanged && activeJobs.isNotEmpty()) {
                        _events.tryEmit(DownloadServiceEvent.StatusNotice("Switched to ${status.label} — continuing downloads"))
                    }
                    if (_isPausedForWifi.value || wifiAutoPausedIds.isNotEmpty() || networkAutoPausedIds.isNotEmpty()) {
                        _isPausedForWifi.value = false
                        val toResume = (wifiAutoPausedIds.toList() + networkAutoPausedIds.toList()).distinct()
                        wifiAutoPausedIds.clear()
                        networkAutoPausedIds.clear()
                        toResume.forEach { resumeSingleDownload(it) }
                    }
                    resumeUnfinishedQueueFromDatabase()
                } else if (wifiOnly && status.isOnline && !status.isWifi) {
                    if (!_isPausedForWifi.value && activeJobs.isNotEmpty()) {
                        _isPausedForWifi.value = true
                        pauseAllActiveDownloads(isWifiAutoPause = true)
                        _events.tryEmit(DownloadServiceEvent.StatusNotice("Paused downloads — waiting for Wi-Fi"))
                    }
                } else if (!status.isOnline && activeJobs.isNotEmpty()) {
                    delay(4_500L)
                    val refreshed = networkMonitor.getCurrentNetworkStatus()
                    if (!refreshed.isOnline && activeJobs.isNotEmpty()) {
                        pauseAllActiveDownloads(isWifiAutoPause = false, isNetworkWaitPause = true)
                        _events.tryEmit(DownloadServiceEvent.StatusNotice("Waiting for Mobile Data or Wi-Fi…"))
                    }
                }
                previousStatus = status
            }
        }
    }

    private suspend fun enqueueAndLaunch(
        trackId: String,
        requestedFolderId: Long,
        format: DownloadFormatOption
    ) {
        val dao = database.musicDao()
        val track = dao.getTrackById(trackId) ?: return
        val folder = resolveFolder(requestedFolderId)
        if (ContentSafetyFilter.isTrackBlocked(track)) {
            dao.deleteDownloadQueueItem(track.id)
            DownloadProgressStore.removeTrack(track.id)
            _events.tryEmit(DownloadServiceEvent.Failed(track, folder, format, ContentSafetyFilter.NOT_FOUND_ERROR_MESSAGE))
            return
        }

        repository.clearDownloadCancelFlag(trackId, clearPause = true)
        dismissFailedDownload(trackId)

        dao.upsertDownloadQueueItem(
            DownloadQueueEntity(
                trackId = track.id,
                youtubeVideoId = track.youtubeVideoId,
                title = track.title,
                artist = track.artist,
                album = track.album,
                thumbnailUrl = track.thumbnailUrl,
                durationSec = track.durationSec,
                remoteAudioUrl = track.remoteAudioUrl,
                category = track.category,
                folderId = folder.folderId,
                folderName = folder.name,
                formatOptionId = format.id,
                status = DownloadQueueItemStatus.QUEUED.name,
                errorReason = "",
                retryCount = 0,
                queuedAt = System.currentTimeMillis()
            )
        )

        DownloadProgressStore.onDownloadQueued(track, folder, format)
        promoteToForegroundWithGroupedNotification(force = true)
        launchDownloadWorkerIfNeeded(track, folder, format)
    }

    private suspend fun resumeUnfinishedQueueFromDatabase(includePaused: Boolean = false) {
        val dao = database.musicDao()
        val pendingRows = dao.getDownloadQueueOnce().filter {
            it.status == DownloadQueueItemStatus.QUEUED.name ||
                it.status == DownloadQueueItemStatus.DOWNLOADING.name ||
                it.status == DownloadQueueItemStatus.PAUSED.name
        }
        if (pendingRows.isEmpty()) return

        val wifiOnly = ActiveQualityPolicyHolder.downloadOverWifiOnly
        val netStatus = networkMonitor.getCurrentNetworkStatus()
        val isNetAllowedNow = netStatus.isOnline && (!wifiOnly || netStatus.isWifi)

        for (row in pendingRows) {
            if (activeJobs.containsKey(row.trackId)) continue
            val track = dao.getTrackById(row.trackId)
            if (track == null || (track.isDownloaded && !track.localFilePath.isNullOrBlank())) {
                dao.deleteDownloadQueueItem(row.trackId)
                continue
            }
            if (ContentSafetyFilter.isTrackBlocked(track)) {
                dao.deleteDownloadQueueItem(row.trackId)
                DownloadProgressStore.removeTrack(row.trackId)
                continue
            }
            val folder = resolveFolder(row.folderId)
            val format = DownloadFormatOption.fromId(row.formatId)
            val isPausedRow = row.status == DownloadQueueItemStatus.PAUSED.name
            val isWaitingForWifi = row.errorReason == "Waiting for Wi-Fi"
            val isWaitingForNet = row.errorReason == "Waiting for network"
            val shouldStart = !isPausedRow || includePaused ||
                (isWaitingForWifi && isNetAllowedNow) || (isWaitingForNet && isNetAllowedNow)

            if (!shouldStart) {
                repository.pauseDownload(track.id)
                if (isWaitingForWifi) {
                    _isPausedForWifi.value = true
                    wifiAutoPausedIds.add(track.id)
                } else if (isWaitingForNet) {
                    networkAutoPausedIds.add(track.id)
                }
                if (!DownloadProgressStore.downloadingDetails.value.containsKey(track.id)) {
                    DownloadProgressStore.onDownloadQueued(track, folder, format)
                }
                DownloadProgressStore.markPaused(
                    trackId = track.id,
                    reasonLabel = when {
                        isWaitingForWifi -> "Waiting for Wi-Fi"
                        isWaitingForNet -> "Waiting for network"
                        else -> "Paused"
                    }
                )
                continue
            }

            if (isPausedRow) {
                wifiAutoPausedIds.remove(track.id)
                networkAutoPausedIds.remove(track.id)
                repository.resumeDownload(track.id)
                repository.clearDownloadCancelFlag(track.id, clearPause = true)
                dao.updateDownloadQueueStatus(track.id, DownloadQueueItemStatus.QUEUED.name, "")
            } else {
                repository.clearDownloadCancelFlag(track.id, clearPause = false)
            }
            DownloadProgressStore.onDownloadQueued(track, folder, format)
            launchDownloadWorkerIfNeeded(track, folder, format)
        }
    }

    private fun launchDownloadWorkerIfNeeded(
        track: TrackEntity,
        folder: FolderEntity,
        format: DownloadFormatOption
    ) {
        if (activeJobs.containsKey(track.id)) return

        val job = serviceScope.launch {
            val dao = database.musicDao()
            val heldPermit = AtomicBoolean(false)

            suspend fun acquirePermit() {
                if (heldPermit.compareAndSet(false, true)) concurrencySemaphore.acquire()
            }

            fun releasePermit() {
                if (heldPermit.compareAndSet(true, false)) concurrencySemaphore.release()
            }

            val lease = object : ConcurrencyPermitLease {
                override suspend fun releaseWhilePaused() {
                    releasePermit()
                    promoteToForegroundWithGroupedNotification(force = true)
                }

                override suspend fun reacquireOnResume() {
                    acquirePermit()
                    promoteToForegroundWithGroupedNotification(force = true)
                }
            }

            try {
                acquirePermit()
                acquireServiceWakeLockIfNeeded()

                if (repository.isDownloadCancelled(track.id)) {
                    repository.clearDownloadCancelFlag(track.id)
                    DownloadProgressStore.removeTrack(track.id)
                    dao.deleteDownloadQueueItem(track.id)
                    return@launch
                }

                if (ActiveQualityPolicyHolder.downloadOverWifiOnly && !networkMonitor.getCurrentNetworkStatus().isWifi) {
                    _isPausedForWifi.value = true
                    wifiAutoPausedIds.add(track.id)
                    repository.pauseDownload(track.id)
                    DownloadProgressStore.markPaused(track.id, "Waiting for Wi-Fi")
                    dao.updateDownloadQueueStatus(track.id, DownloadQueueItemStatus.PAUSED.name, "Waiting for Wi-Fi")
                    lease.releaseWhilePaused()
                    try {
                        while (repository.isDownloadPaused(track.id) && !repository.isDownloadCancelled(track.id)) {
                            delay(350L)
                        }
                    } finally {
                        lease.reacquireOnResume()
                    }
                    if (repository.isDownloadCancelled(track.id)) {
                        repository.clearDownloadCancelFlag(track.id, clearPause = true)
                        DownloadProgressStore.removeTrack(track.id)
                        dao.deleteDownloadQueueItem(track.id)
                        return@launch
                    }
                }

                dao.updateDownloadQueueStatus(track.id, DownloadQueueItemStatus.DOWNLOADING.name, "")
                _events.tryEmit(DownloadServiceEvent.Started(track, folder, format))
                promoteToForegroundWithGroupedNotification(force = true)

                val result = repository.downloadTrackToFolderWithFormat(
                    track = track,
                    folder = folder,
                    formatOption = format,
                    permitLease = lease,
                    postIndividualNotifications = false,
                    onPolicyNetworkPause = { pauseTrackId, waitingForWifi ->
                        pauseSingleDownloadForPolicyAwait(pauseTrackId, waitingForWifi)
                    },
                    onProgress = { info: DownloadProgressInfo ->
                        renewServiceWakeLockIfNeeded()
                        DownloadProgressStore.emitProgress(info, force = info.status != DownloadQueueItemStatus.DOWNLOADING)
                        promoteToForegroundWithGroupedNotification(force = false)
                    }
                )

                when (result) {
                    is LocalDownloadResult.Success -> {
                        completedInBatch.incrementAndGet()
                        DownloadProgressStore.removeTrack(track.id)
                        dao.updateDownloadQueueStatus(track.id, DownloadQueueItemStatus.COMPLETED.name, "")
                        repository.recordDownloadHistory(
                            track = result.updatedTrack,
                            formatBadge = format.badge,
                            fileSizeBytes = result.fileSizeBytes,
                            folderName = folder.name,
                            localFilePath = result.filePath,
                            status = "COMPLETED"
                        )
                        dismissFailedDownload(track.id)
                        cancelFailureNotification(track.id)
                        postCompletedAlertNotification(result.updatedTrack, format)
                        _events.tryEmit(
                            DownloadServiceEvent.Completed(
                                result.updatedTrack,
                                folder,
                                format,
                                result.fileSizeBytes,
                                result.fallbackNotice
                            )
                        )
                    }
                    is LocalDownloadResult.Cancelled -> {
                        repository.clearDownloadCancelFlag(track.id)
                        DownloadProgressStore.removeTrack(track.id)
                        dao.deleteDownloadQueueItem(track.id)
                    }
                    is LocalDownloadResult.Failure -> {
                        DownloadProgressStore.removeTrack(track.id)
                        dao.updateDownloadQueueStatus(track.id, DownloadQueueItemStatus.FAILED.name, result.reason)
                        repository.recordDownloadHistory(
                            track = track,
                            formatBadge = format.badge,
                            fileSizeBytes = 0L,
                            folderName = folder.name,
                            localFilePath = null,
                            status = "FAILED",
                            errorReason = result.reason
                        )
                        val item = FailedDownloadItem(track, folder, format, result.reason)
                        _failedDownloads.update { existing ->
                            (listOf(item) + existing.filterNot { it.track.id == track.id }).take(MAX_FAILED_HISTORY)
                        }
                        postFailureNotificationWithRetry(track, folder, format, result.reason)
                        _events.tryEmit(DownloadServiceEvent.Failed(track, folder, format, result.reason))
                    }
                }
            } catch (e: Exception) {
                DownloadProgressStore.removeTrack(track.id)
                repository.clearDownloadCancelFlag(track.id)
                AppDiagnosticLogger.logError("DownloadWorker", "Worker exception for ${track.title}", e)
            } finally {
                releasePermit()
                activeJobs.remove(track.id)
                promoteToForegroundWithGroupedNotification(force = true)
                checkIdleAndStopIfDone()
            }
        }
        activeJobs[track.id] = job
    }

    private suspend fun pauseSingleDownloadForPolicyAwait(trackId: String, isWifiAutoPause: Boolean) {
        repository.pauseDownload(trackId)
        if (isWifiAutoPause) {
            _isPausedForWifi.value = true
            wifiAutoPausedIds.add(trackId)
        } else {
            networkAutoPausedIds.add(trackId)
        }
        val reason = if (isWifiAutoPause) "Waiting for Wi-Fi" else "Waiting for network"
        DownloadProgressStore.markPaused(trackId, reason)
        database.musicDao().updateDownloadQueueStatus(trackId, DownloadQueueItemStatus.PAUSED.name, reason)
        promoteToForegroundWithGroupedNotification(force = true)
    }

    private fun pauseSingleDownload(
        trackId: String,
        isWifiAutoPause: Boolean,
        isNetworkWaitPause: Boolean = false
    ) {
        repository.pauseDownload(trackId)
        if (isWifiAutoPause) {
            _isPausedForWifi.value = true
            wifiAutoPausedIds.add(trackId)
        } else if (isNetworkWaitPause) {
            networkAutoPausedIds.add(trackId)
        }
        val reason = when {
            isWifiAutoPause -> "Waiting for Wi-Fi"
            isNetworkWaitPause -> "Waiting for network"
            else -> "Paused"
        }
        DownloadProgressStore.markPaused(trackId, reason)
        serviceScope.launch {
            database.musicDao().updateDownloadQueueStatus(
                trackId,
                DownloadQueueItemStatus.PAUSED.name,
                if (isWifiAutoPause || isNetworkWaitPause) reason else ""
            )
            promoteToForegroundWithGroupedNotification(force = true)
        }
    }

    private fun resumeSingleDownload(trackId: String) {
        wifiAutoPausedIds.remove(trackId)
        networkAutoPausedIds.remove(trackId)
        repository.resumeDownload(trackId)
        DownloadProgressStore.markResumed(trackId)
        runPendingOp {
            val dao = database.musicDao()
            dao.updateDownloadQueueStatus(trackId, DownloadQueueItemStatus.DOWNLOADING.name, "")
            if (!activeJobs.containsKey(trackId)) {
                val row = dao.getDownloadQueueItemById(trackId)
                val track = dao.getTrackById(trackId)
                if (row != null && track != null) {
                    launchDownloadWorkerIfNeeded(track, resolveFolder(row.folderId), DownloadFormatOption.fromId(row.formatId))
                }
            }
            promoteToForegroundWithGroupedNotification(force = true)
        }
    }

    private fun cancelSingleDownload(trackId: String) {
        wifiAutoPausedIds.remove(trackId)
        networkAutoPausedIds.remove(trackId)
        repository.cancelDownload(trackId)
        activeJobs.remove(trackId)?.cancel()
        DownloadProgressStore.removeTrack(trackId)
        runPendingOp {
            database.musicDao().deleteDownloadQueueItem(trackId)
            repository.clearDownloadCancelFlag(trackId)
            promoteToForegroundWithGroupedNotification(force = true)
        }
    }

    private fun pauseAllActiveDownloads(isWifiAutoPause: Boolean, isNetworkWaitPause: Boolean = false) {
        DownloadProgressStore.downloadingDetails.value.keys.toList().forEach { id ->
            pauseSingleDownload(id, isWifiAutoPause, isNetworkWaitPause)
        }
    }

    private fun resumeAllPausedDownloads() {
        _isPausedForWifi.value = false
        wifiAutoPausedIds.clear()
        networkAutoPausedIds.clear()
        DownloadProgressStore.downloadingDetails.value
            .filterValues { it.status == DownloadQueueItemStatus.PAUSED }
            .keys
            .toList()
            .forEach { resumeSingleDownload(it) }
        serviceScope.launch { resumeUnfinishedQueueFromDatabase(includePaused = true) }
    }

    private fun cancelAllDownloads() {
        wifiAutoPausedIds.clear()
        networkAutoPausedIds.clear()
        val allIds = (activeJobs.keys + DownloadProgressStore.downloadingDetails.value.keys).distinct()
        allIds.forEach { id ->
            repository.cancelDownload(id)
            activeJobs.remove(id)?.cancel()
            repository.clearDownloadCancelFlag(id)
        }
        DownloadProgressStore.clearAll()
        runPendingOp {
            val dao = database.musicDao()
            dao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.QUEUED.name)
            dao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.DOWNLOADING.name)
            dao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.PAUSED.name)
        }
    }

    private suspend fun retryAllFailedDownloadsInternal() {
        val failedList = _failedDownloads.value.toList()
        val dbFailed = database.musicDao().getDownloadQueueOnce().filter { it.status == DownloadQueueItemStatus.FAILED.name }
        _failedDownloads.value = emptyList()

        val combinedIds = HashSet<String>()
        failedList.forEach { if (combinedIds.add(it.track.id)) enqueueAndLaunch(it.track.id, it.folder.folderId, it.formatOption) }
        dbFailed.forEach { if (combinedIds.add(it.trackId)) enqueueAndLaunch(it.trackId, it.folderId, DownloadFormatOption.fromId(it.formatId)) }
    }

    private suspend fun resolveFolder(folderId: Long): FolderEntity {
        val dao = database.musicDao()
        if (folderId > 0L) dao.getFolderById(folderId)?.let { return it }
        return dao.getAllFoldersOnce().firstOrNull()
            ?: FolderEntity(folderId = 1L, name = "Favorites", description = "Offline Downloads", isSystemDefault = true)
    }

    private fun checkIdleAndStopIfDone() {
        if (activeJobs.isNotEmpty() || DownloadProgressStore.downloadingDetails.value.isNotEmpty() || pendingCommandOps.get() > 0) return
        val targetStartId = latestStartId
        mainHandler.post {
            if (activeJobs.isNotEmpty() || DownloadProgressStore.downloadingDetails.value.isNotEmpty() || pendingCommandOps.get() > 0) return@post
            if (targetStartId > 0 && targetStartId != latestStartId) return@post
            completedInBatch.set(0)
            releaseServiceWakeLock()
            val stopped = if (targetStartId > 0) stopSelfResult(targetStartId) else { stopSelf(); true }
            if (stopped) {
                isForegroundStarted.set(false)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
                    else @Suppress("DEPRECATION") stopForeground(true)
                }
            }
        }
    }

    private fun promoteToForegroundWithGroupedNotification(force: Boolean, requireStartForeground: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && !requireStartForeground && now - lastGroupedNotifUpdateMs.get() < NOTIFICATION_UPDATE_THROTTLE_MS) return
        lastGroupedNotifUpdateMs.set(now)

        val postAction = Runnable {
            val notification = runCatching { buildGroupedNotification() }.getOrElse {
                NotificationCompat.Builder(this, NotificationChannelManager.CHANNEL_DOWNLOAD_PROGRESS)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle("Offline Downloads")
                    .setContentText("Preparing downloads…")
                    .setOngoing(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .build()
            }
            try {
                if (requireStartForeground || !isForegroundStarted.getAndSet(true)) {
                    isForegroundStarted.set(true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(GROUPED_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else {
                        startForeground(GROUPED_NOTIFICATION_ID, notification)
                    }
                } else {
                    (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.notify(GROUPED_NOTIFICATION_ID, notification)
                }
            } catch (e: Exception) {
                AppDiagnosticLogger.logError("ForegroundNotif", "Failed updating foreground notification", e)
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) postAction.run() else mainHandler.post(postAction)
    }

    private fun buildGroupedNotification(): Notification {
        val activeItems = DownloadProgressStore.downloadingDetails.value.values.toList()
        val totalActive = activeItems.size
        val doneCount = completedInBatch.get()
        val totalBatch = (totalActive + doneCount).coerceAtLeast(1)
        val allPaused = activeItems.isNotEmpty() && activeItems.all { it.status == DownloadQueueItemStatus.PAUSED }
        val avgProgress = if (activeItems.isEmpty()) 0f else activeItems.sumOf { it.progress.toDouble() }.toFloat() / activeItems.size
        val overallPct = (((doneCount + avgProgress * totalActive) / totalBatch.toFloat()).coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100)
        val primary = activeItems.firstOrNull { it.status == DownloadQueueItemStatus.DOWNLOADING || it.status == DownloadQueueItemStatus.MUXING }
            ?: activeItems.firstOrNull()

        val title = when {
            activeItems.isEmpty() -> "Preparing offline downloads…"
            _isPausedForWifi.value -> "Paused — Waiting for Wi-Fi ($totalActive queued)"
            allPaused -> "Downloads paused ($totalActive items)"
            totalActive == 1 && primary != null -> "Downloading ${primary.formatBadge} • ${primary.trackTitle}"
            else -> "Downloading $totalActive items • $overallPct%"
        }

        val subtitle = when {
            primary == null -> "Saving to offline storage"
            totalActive == 1 -> buildString {
                append("${primary.percentageInt}%")
                if (primary.sizeProgressLabel.isNotBlank()) append(" • ${primary.sizeProgressLabel}")
                if (primary.speedLabel.isNotBlank()) append(" • ${primary.speedLabel}")
                if (primary.etaLabel.isNotBlank()) append(" • ${primary.etaLabel}")
            }
            else -> buildString {
                append(primary.trackTitle)
                if (totalActive > 1) append(" + ${totalActive - 1} more")
                if (primary.speedLabel.isNotBlank()) append(" • ${primary.speedLabel}")
            }
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openIntent = PendingIntent.getActivity(
            this,
            7301,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags
        )
        val pauseResumePending = PendingIntent.getService(
            this,
            7302,
            Intent(this, DownloadForegroundService::class.java).apply {
                action = if (allPaused) ACTION_RESUME_ALL else ACTION_PAUSE_ALL
            },
            flags
        )
        val cancelAllPending = PendingIntent.getService(
            this,
            7303,
            Intent(this, DownloadForegroundService::class.java).apply { action = ACTION_CANCEL_ALL },
            flags
        )

        return NotificationCompat.Builder(this, NotificationChannelManager.CHANNEL_DOWNLOAD_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setLargeIcon(getLargeIcon())
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, overallPct, activeItems.isEmpty())
            .addAction(
                if (allPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (allPaused) "Resume All" else "Pause All",
                pauseResumePending
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel All", cancelAllPending)
            .build()
    }

    private fun postCompletedAlertNotification(track: TrackEntity, format: DownloadFormatOption) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val notifId = 8100 + (track.id.hashCode() and 0x0FFF)
            val openPending = PendingIntent.getActivity(
                this,
                notifId,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                flags
            )
            val notif = NotificationCompat.Builder(this, NotificationChannelManager.CHANNEL_GENERAL_ALERTS)
                .setSmallIcon(R.drawable.ic_notif_play)
                .setLargeIcon(getLargeIcon())
                .setColor(0xFFE53935.toInt())
                .setContentTitle("Download Complete")
                .setContentText("${track.title} (${format.badge}) saved offline")
                .setContentIntent(openPending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            nm.notify(notifId, notif)
        } catch (_: Exception) {
        }
    }

    private fun postFailureNotificationWithRetry(
        track: TrackEntity,
        folder: FolderEntity,
        format: DownloadFormatOption,
        reason: String
    ) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val notifId = 8400 + (track.id.hashCode() and 0x0FFF)
            val retryIntent = Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_ENQUEUE
                putExtra(LocalMediaDownloadEngine.EXTRA_TRACK_ID, track.id)
                putExtra(LocalMediaDownloadEngine.EXTRA_FOLDER_ID, folder.folderId)
                putExtra(LocalMediaDownloadEngine.EXTRA_FORMAT_ID, format.id)
            }
            val retryPending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(this, notifId + 10000, retryIntent, flags)
            } else {
                PendingIntent.getService(this, notifId + 10000, retryIntent, flags)
            }
            val notif = NotificationCompat.Builder(this, NotificationChannelManager.CHANNEL_ERRORS)
                .setSmallIcon(R.drawable.ic_notif_play)
                .setLargeIcon(getLargeIcon())
                .setColor(0xFFE53935.toInt())
                .setContentTitle("Download Failed • Tap to Retry")
                .setContentText("${track.title}: $reason")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Could not save ${track.title}: $reason"))
                .setContentIntent(retryPending)
                .setAutoCancel(true)
                .setOngoing(false)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addAction(android.R.drawable.ic_popup_sync, "Retry", retryPending)
                .build()
            nm.notify(notifId, notif)
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("FailureNotif", "Could not post failure notification", e)
        }
    }

    private fun cancelFailureNotification(trackId: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(8400 + (trackId.hashCode() and 0x0FFF))
        }
    }

    private fun getLargeIcon(): Bitmap? {
        val existing = cachedLargeIcon
        if (existing != null && !existing.isRecycled) return existing
        return runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.royal_yt_logo)?.also { cachedLargeIcon = it }
        }.getOrNull()
    }

    private fun acquireServiceWakeLockIfNeeded() {
        runCatching {
            if (serviceWakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            lastWakeLockAcquireMs.set(System.currentTimeMillis())
            serviceWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RoyalYTMusic::DownloadQueueService").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        }
    }

    private fun renewServiceWakeLockIfNeeded() {
        val now = System.currentTimeMillis()
        if (serviceWakeLock?.isHeld != true || now - lastWakeLockAcquireMs.get() > 15 * 60 * 1000L) {
            runCatching {
                lastWakeLockAcquireMs.set(now)
                if (serviceWakeLock == null) {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                    serviceWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RoyalYTMusic::DownloadQueueService").apply {
                        setReferenceCounted(false)
                    }
                }
                serviceWakeLock?.acquire(30 * 60 * 1000L)
            }
        }
    }

    private fun releaseServiceWakeLock() {
        runCatching {
            if (serviceWakeLock?.isHeld == true) serviceWakeLock?.release()
        }
    }

    override fun onDestroy() {
        releaseServiceWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
