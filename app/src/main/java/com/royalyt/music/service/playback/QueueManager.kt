package com.royalyt.music.service.playback

import com.royalyt.music.data.local.FolderTrackCrossRef
import com.royalyt.music.data.local.MusicDao
import com.royalyt.music.data.local.TrackEntity

/**
 * Interactive QueueManager supporting drag reorder, swipe removal, and Room folder track ordering.
 */
object QueueManager {

    fun reorderQueueItems(
        currentQueue: List<TrackEntity>,
        currentTrackId: String?,
        fromIndex: Int,
        toIndex: Int
    ): Pair<List<TrackEntity>, Int> {
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) {
            val existingIdx = currentQueue.indexOfFirst { it.id == currentTrackId }.coerceAtLeast(0)
            return currentQueue to existingIdx
        }
        val mutable = currentQueue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val updatedIdx = mutable.indexOfFirst { it.id == currentTrackId }.coerceAtLeast(0)
        return mutable.toList() to updatedIdx
    }

    fun moveItem(
        currentQueue: List<TrackEntity>,
        fromIndex: Int,
        toIndex: Int
    ): List<TrackEntity> {
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) {
            return currentQueue
        }
        val mutable = currentQueue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable.toList()
    }

    fun removeAt(
        currentQueue: List<TrackEntity>,
        currentTrackId: String?,
        index: Int
    ): List<TrackEntity> {
        if (index !in currentQueue.indices) return currentQueue
        val target = currentQueue[index]
        if (target.id == currentTrackId) return currentQueue
        return currentQueue.toMutableList().apply { removeAt(index) }.toList()
    }

    suspend fun persistFolderTrackOrder(
        musicDao: MusicDao,
        folderId: Long,
        orderedTrackIds: List<String>
    ) {
        if (orderedTrackIds.isEmpty()) return
        val existingRefs = musicDao.getCrossRefsForFolderOnce(folderId).associateBy { it.trackId }
        val baseTimestamp = System.currentTimeMillis() - (orderedTrackIds.size * 10L)
        val updatedRefs = orderedTrackIds.mapIndexed { index, trackId ->
            val prev = existingRefs[trackId]
            FolderTrackCrossRef(
                folderId = folderId,
                trackId = trackId,
                localFolderFilePath = prev?.localFolderFilePath,
                addedAt = baseTimestamp + (index * 10L)
            )
        }
        musicDao.upsertFolderCrossRefs(updatedRefs)
    }
}
