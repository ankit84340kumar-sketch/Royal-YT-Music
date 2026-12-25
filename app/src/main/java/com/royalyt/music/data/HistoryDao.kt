package com.royalyt.music.data

import com.royalyt.music.data.local.MusicDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Single-item history deletion facade executed exclusively on [Dispatchers.IO].
 * Intentionally provides NO bulk / "Clear All" deletion operations.
 */
class HistoryDao(
    private val musicDao: MusicDao
) {
    suspend fun deletePlayEntry(historyId: Long) = withContext(Dispatchers.IO) {
        musicDao.deletePlayHistoryEntry(historyId)
    }

    suspend fun deleteSearchEntry(query: String, accountKey: String? = null) =
        withContext(Dispatchers.IO) {
            if (!accountKey.isNullOrBlank()) {
                musicDao.deleteSearchQueryForAccount(accountKey, query)
            } else {
                musicDao.deleteSearchQuery(query)
            }
        }

    suspend fun deleteLikeEntry(targetId: String) = withContext(Dispatchers.IO) {
        musicDao.deleteLikeHistoryByTargetId(targetId)
    }

    suspend fun deleteShareEntry(shareId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteShareHistoryEntry(shareId)
    }

    suspend fun deleteCommentEntry(commentId: String) = withContext(Dispatchers.IO) {
        musicDao.deleteCommentHistoryEntry(commentId)
    }

    suspend fun deleteDownloadEntry(downloadId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteDownloadHistoryEntry(downloadId)
    }
}
