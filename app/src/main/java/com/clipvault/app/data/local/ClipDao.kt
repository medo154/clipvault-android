package com.clipvault.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class ClipSummaryProjection(
    val id: Long,
    val type: ClipItemType,
    val category: ClipCategory,
    val textPreview: String?,
    val textLength: Int,
    val imageLocalPath: String?,
    val sourceApp: String?,
    val createdAt: Long,
    val syncStatus: SyncStatus,
    val syncError: String?,
    val syncedAt: Long?,
    val driveUrl: String?,
    val isPinned: Boolean,
    val requiresUserConfirmBeforeSync: Boolean
)

@Dao
interface ClipDao {

    @Query(
        """
        SELECT id, type, category,
               SUBSTR(textContent, 1, 500) AS textPreview,
               COALESCE(LENGTH(textContent), 0) AS textLength,
               imageLocalPath, sourceApp, createdAt, syncStatus,
               syncError, syncedAt, driveUrl, isPinned, requiresUserConfirmBeforeSync
        FROM clip_items
        WHERE deletedAt IS NULL
          AND (:category IS NULL OR category = :category)
          AND (:escapedQuery = ''
               OR textContent LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR sourceApp LIKE '%' || :escapedQuery || '%' ESCAPE '\')
        ORDER BY isPinned DESC, createdAt DESC
        LIMIT :limit
        """
    )
    fun observeClipSummaries(
        category: ClipCategory?,
        escapedQuery: String,
        limit: Int = 200
    ): Flow<List<ClipSummaryProjection>>

    @Query("SELECT COUNT(*) FROM clip_items WHERE deletedAt IS NULL")
    fun observeTotalCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM clip_items
        WHERE deletedAt IS NULL
          AND requiresUserConfirmBeforeSync = 0
          AND (syncStatus IN ('PENDING', 'SYNCING')
               OR (syncStatus = 'FAILED' AND retryCount < 5))
        """
    )
    fun observePendingCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM clip_items
        WHERE deletedAt IS NULL AND requiresUserConfirmBeforeSync = 1
        """
    )
    fun observePendingApprovalCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM clip_items
        WHERE deletedAt IS NULL
          AND (syncStatus = 'PERMANENT_ERROR'
               OR (syncStatus = 'FAILED' AND retryCount >= 5))
        """
    )
    fun observePermanentErrorCount(): Flow<Int>

    @Query("SELECT * FROM clip_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ClipItemEntity?

    @Query(
        """
        SELECT * FROM clip_items
        WHERE contentHash = :hash AND deletedAt IS NULL
        ORDER BY createdAt DESC
        LIMIT 1
        """
    )
    suspend fun findLatestActiveByHash(hash: String): ClipItemEntity?

    @Query(
        """
        SELECT id FROM clip_items
        WHERE deletedAt IS NULL
          AND requiresUserConfirmBeforeSync = 0
          AND (syncStatus = 'PENDING'
               OR (syncStatus = 'FAILED' AND retryCount < 5 AND nextRetryAt <= :now))
        ORDER BY createdAt ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingIdsForSync(now: Long, limit: Int = 20): List<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ClipItemEntity): Long

    @Transaction
    suspend fun insertIfNotDuplicateInMonth(item: ClipItemEntity): Long? {
        val existing = findLatestActiveByHash(item.contentHash)
        if (existing != null && existing.partitionMonth == item.partitionMonth) {
            return null
        }
        return insert(item)
    }

    @Query("UPDATE clip_items SET isPinned = :pinned, updatedAt = :updatedAt WHERE id = :id AND deletedAt IS NULL")
    suspend fun setPinned(id: Long, pinned: Boolean, updatedAt: Long)

    @Query(
        """
        UPDATE clip_items
        SET syncStatus = 'SYNCING', syncStartedAt = :startedAt, updatedAt = :startedAt
        WHERE id = :id
          AND deletedAt IS NULL
          AND syncStatus IN ('PENDING', 'FAILED')
        """
    )
    suspend fun markSyncing(id: Long, startedAt: Long): Int

    @Query(
        """
        UPDATE clip_items
        SET syncStatus = 'SYNCED',
            syncError = NULL,
            syncStartedAt = NULL,
            syncedAt = :syncedAt,
            updatedAt = :syncedAt,
            driveFileId = COALESCE(:driveFileId, driveFileId),
            driveUrl = COALESCE(:driveUrl, driveUrl)
        WHERE id = :id AND deletedAt IS NULL
        """
    )
    suspend fun markSyncSucceeded(
        id: Long,
        syncedAt: Long,
        driveFileId: String?,
        driveUrl: String?
    ): Int

    @Query(
        """
        UPDATE clip_items
        SET syncStatus = CASE WHEN retryCount + 1 >= 5 THEN 'PERMANENT_ERROR' ELSE 'FAILED' END,
            retryCount = retryCount + 1,
            nextRetryAt = :nextRetryAt,
            syncError = :error,
            syncStartedAt = NULL,
            updatedAt = :updatedAt
        WHERE id = :id AND deletedAt IS NULL
        """
    )
    suspend fun markSyncFailed(
        id: Long,
        error: String?,
        nextRetryAt: Long,
        updatedAt: Long
    ): Int

    @Query(
        """
        UPDATE clip_items
        SET syncStatus = 'PENDING',
            retryCount = 0,
            nextRetryAt = 0,
            syncError = NULL,
            syncStartedAt = NULL,
            updatedAt = :updatedAt
        WHERE deletedAt IS NULL
          AND (syncStatus = 'PERMANENT_ERROR' OR (syncStatus = 'FAILED' AND retryCount >= 5))
        """
    )
    suspend fun retryFailedItems(updatedAt: Long): Int

    @Query(
        """
        UPDATE clip_items
        SET requiresUserConfirmBeforeSync = 0, updatedAt = :updatedAt
        WHERE id = :id AND deletedAt IS NULL
        """
    )
    suspend fun confirmClipForSync(id: Long, updatedAt: Long): Int

    @Query("UPDATE clip_items SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id AND deletedAt IS NULL")
    suspend fun markSoftDeleted(id: Long, deletedAt: Long): Int

    @Query("DELETE FROM clip_items WHERE id = :id AND syncStatus != 'SYNCING'")
    suspend fun deleteIfNotSyncing(id: Long): Int

    @Query("DELETE FROM clip_items WHERE id = :id")
    suspend fun hardDeleteById(id: Long): Int

    @Query("SELECT COUNT(*) FROM clip_items WHERE imageLocalPath = :imagePath")
    suspend fun countAllByImagePath(imagePath: String): Int

    @Query(
        """
        UPDATE clip_items
        SET syncStatus = 'FAILED', syncStartedAt = NULL, updatedAt = :updatedAt
        WHERE syncStatus = 'SYNCING'
          AND deletedAt IS NULL
          AND (syncStartedAt IS NULL OR syncStartedAt < :staleBeforeMillis)
        """
    )
    suspend fun recoverStaleSyncing(staleBeforeMillis: Long, updatedAt: Long): Int

    @Query(
        """
        SELECT * FROM clip_items
        WHERE deletedAt IS NOT NULL
          AND (syncStatus != 'SYNCING' OR syncStartedAt IS NULL OR syncStartedAt < :staleBeforeMillis)
        """
    )
    suspend fun getStaleSoftDeleted(staleBeforeMillis: Long): List<ClipItemEntity>

    @Query("SELECT imageLocalPath FROM clip_items WHERE imageLocalPath IS NOT NULL")
    suspend fun getAllReferencedImagePaths(): List<String>

    @Transaction
    suspend fun deleteSafely(id: Long, now: Long): Pair<Boolean, String?> {
        val item = getById(id) ?: return false to null
        markSoftDeleted(id, now)
        if (item.syncStatus != SyncStatus.SYNCING) {
            val deleted = deleteIfNotSyncing(id)
            if (deleted > 0) {
                val path = item.imageLocalPath
                val shouldDeleteFile = path != null && countAllByImagePath(path) == 0
                return true to if (shouldDeleteFile) path else null
            }
        }
        return true to null
    }
}
