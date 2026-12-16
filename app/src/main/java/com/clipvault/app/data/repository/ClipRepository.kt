package com.clipvault.app.data.repository

import androidx.room.withTransaction
import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipDao
import com.clipvault.app.data.local.ClipDatabase
import com.clipvault.app.data.local.ClipItemEntity
import com.clipvault.app.data.local.ClipItemType
import com.clipvault.app.data.local.ClipSummaryProjection
import com.clipvault.app.data.local.SyncStatus
import com.clipvault.app.data.preferences.UserPreferences
import com.clipvault.app.domain.ClipCategorizer
import com.clipvault.app.domain.ImagePrivacyScanner
import com.clipvault.app.domain.NoOpImagePrivacyScanner
import com.clipvault.app.domain.PrivacyBlockReason
import com.clipvault.app.domain.PrivacyCheckResult
import com.clipvault.app.domain.PrivacyFilter
import com.clipvault.app.ui.home.ThumbnailCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.Clock
import java.time.YearMonth
import java.util.UUID

sealed interface CaptureResult {
    data class Saved(val id: Long, val category: ClipCategory) : CaptureResult
    data object SkippedDuplicate : CaptureResult
    data object Empty : CaptureResult
    data object ImageProcessingFailed : CaptureResult
    data class TooLarge(val byteCount: Int, val maxBytes: Int) : CaptureResult
    data class BlockedSensitive(val reason: PrivacyBlockReason) : CaptureResult
}

class ClipRepository(
    private val database: ClipDatabase,
    private val clipDao: ClipDao,
    private val userPreferences: UserPreferences,
    private val webpDir: File,
    private val stagingDir: File? = null,
    private val thumbnailCache: ThumbnailCache? = null,
    private val imagePrivacyScanner: ImagePrivacyScanner = NoOpImagePrivacyScanner,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val syncMutex = Mutex()
    private val storageMaintenanceMutex = Mutex()

    fun observeClipSummaries(
        category: ClipCategory?,
        query: String,
        limit: Int = 200
    ): Flow<List<ClipSummaryProjection>> =
        clipDao.observeClipSummaries(category, escapeLikeQuery(query.trim()), limit)

    fun observeTotalCount(): Flow<Int> = clipDao.observeTotalCount()

    fun observePendingCount(): Flow<Int> = clipDao.observePendingCount()

    fun observePendingApprovalCount(): Flow<Int> = clipDao.observePendingApprovalCount()

    fun observePermanentErrorCount(): Flow<Int> = clipDao.observePermanentErrorCount()

    suspend fun getById(id: Long): ClipItemEntity? = withContext(ioDispatcher) {
        clipDao.getById(id)
    }

    suspend fun saveText(
        rawText: String,
        sourceApp: String? = null,
        isSystemSensitive: Boolean = false
    ): CaptureResult = withContext(ioDispatcher) {
        val text = rawText.trim()
        if (text.isEmpty()) return@withContext CaptureResult.Empty

        val byteCount = text.toByteArray(Charsets.UTF_8).size
        if (byteCount > MAX_TEXT_BYTES) {
            return@withContext CaptureResult.TooLarge(byteCount = byteCount, maxBytes = MAX_TEXT_BYTES)
        }

        val settings = userPreferences.settingsFlow.first()
        val privacyResult = PrivacyFilter.checkText(
            text = text,
            sourcePackage = sourceApp,
            isSystemSensitive = isSystemSensitive,
            settings = settings
        )
        if (privacyResult is PrivacyCheckResult.Blocked) {
            return@withContext CaptureResult.BlockedSensitive(privacyResult.reason)
        }

        val now = clock.millis()
        val partitionMonth = YearMonth.from(clock.instant().atZone(clock.zone)).toString()
        val hash = sha256("TEXT:$text")
        val category = ClipCategorizer.categorizeText(text)
        val requiresConfirm = sourceApp == null && !settings.autoSyncUnattributedText

        val insertedId = clipDao.insertIfNotDuplicateInMonth(
            ClipItemEntity(
                idempotencyKey = UUID.randomUUID().toString(),
                partitionMonth = partitionMonth,
                type = ClipItemType.TEXT,
                category = category,
                textContent = text,
                contentHash = hash,
                sourceApp = sourceApp,
                createdAt = now,
                updatedAt = now,
                syncStatus = SyncStatus.PENDING,
                requiresUserConfirmBeforeSync = requiresConfirm
            )
        ) ?: return@withContext CaptureResult.SkippedDuplicate

        CaptureResult.Saved(id = insertedId, category = category)
    }

    suspend fun saveImage(
        stagedWebpFile: File,
        imageSha256: String,
        caption: String? = null,
        sourceApp: String? = null,
        isSystemSensitive: Boolean = false
    ): CaptureResult = withContext(ioDispatcher) {
        val settings = userPreferences.settingsFlow.first()
        val cleanCaption = caption?.trim()?.takeIf { it.isNotEmpty() }
        val ocrText = runCatching {
            if (imagePrivacyScanner.isAvailable) imagePrivacyScanner.extractText(stagedWebpFile) else null
        }.getOrNull()

        val textToInspect = listOfNotNull(cleanCaption, ocrText).joinToString("\n")
        val privacyResult = PrivacyFilter.checkText(
            text = textToInspect,
            sourcePackage = sourceApp,
            isSystemSensitive = isSystemSensitive,
            settings = settings
        )
        if (privacyResult is PrivacyCheckResult.Blocked) {
            stagedWebpFile.delete()
            return@withContext CaptureResult.BlockedSensitive(privacyResult.reason)
        }

        val now = clock.millis()
        val partitionMonth = YearMonth.from(clock.instant().atZone(clock.zone)).toString()
        val hash = sha256("IMAGE:$imageSha256")
        if (!webpDir.exists()) webpDir.mkdirs()

        val targetFileName = "clip_${now}_${UUID.randomUUID().toString().take(8)}.webp"
        val targetFile = File(webpDir, targetFileName)

        if (!stagedWebpFile.exists()) {
            return@withContext CaptureResult.ImageProcessingFailed
        }

        val requiresConfirm = !imagePrivacyScanner.isAvailable &&
            sourceApp == null &&
            settings.requireApprovalForUnattributedImages

        val insertedId = try {
            database.withTransaction {
                val id = clipDao.insertIfNotDuplicateInMonth(
                    ClipItemEntity(
                        idempotencyKey = UUID.randomUUID().toString(),
                        partitionMonth = partitionMonth,
                        type = ClipItemType.IMAGE,
                        category = ClipCategory.IMAGE,
                        textContent = cleanCaption,
                        imageLocalPath = targetFile.absolutePath,
                        contentHash = hash,
                        sourceApp = sourceApp,
                        createdAt = now,
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING,
                        requiresUserConfirmBeforeSync = requiresConfirm
                    )
                ) ?: return@withTransaction null

                if (!stagedWebpFile.renameTo(targetFile)) {
                    stagedWebpFile.copyTo(targetFile, overwrite = true)
                    stagedWebpFile.delete()
                }
                id
            }
        } catch (t: Throwable) {
            stagedWebpFile.delete()
            if (targetFile.exists()) targetFile.delete()
            throw t
        }

        if (insertedId == null) {
            stagedWebpFile.delete()
            return@withContext CaptureResult.SkippedDuplicate
        }

        CaptureResult.Saved(id = insertedId, category = ClipCategory.IMAGE)
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = withContext(ioDispatcher) {
        clipDao.setPinned(id, pinned, clock.millis())
    }

    suspend fun confirmClipForSync(id: Long) = withContext(ioDispatcher) {
        clipDao.confirmClipForSync(id, clock.millis())
    }

    suspend fun retryFailedItems(): Int = withContext(ioDispatcher) {
        clipDao.retryFailedItems(clock.millis())
    }

    suspend fun deleteById(id: Long): Boolean = withContext(ioDispatcher) {
        val existingPath = clipDao.getById(id)?.imageLocalPath
        val (deleted, pathToRemove) = clipDao.deleteSafely(id, clock.millis())
        if (existingPath != null) {
            thumbnailCache?.evictByPath(existingPath)
        }
        if (pathToRemove != null) {
            deleteManagedWebpFile(pathToRemove)
        }
        deleted
    }

    suspend fun getPendingIdsForSync(limit: Int = 20): List<Long> = withContext(ioDispatcher) {
        clipDao.getPendingIdsForSync(clock.millis(), limit)
    }

    suspend fun markSyncing(id: Long): Boolean = withContext(ioDispatcher) {
        clipDao.markSyncing(id, clock.millis()) > 0
    }

    suspend fun completeSyncSuccess(
        id: Long,
        driveFileId: String?,
        driveUrl: String?
    ) = withContext(ioDispatcher) {
        val item = clipDao.getById(id) ?: return@withContext
        if (item.deletedAt != null) {
            finalizeDeletedSyncItem(id, item.imageLocalPath)
        } else {
            clipDao.markSyncSucceeded(
                id = id,
                syncedAt = clock.millis(),
                driveFileId = driveFileId,
                driveUrl = driveUrl
            )
        }
    }

    suspend fun completeSyncFailure(
        id: Long,
        error: String?,
        nextRetryDelayMillis: Long
    ) = withContext(ioDispatcher) {
        val item = clipDao.getById(id) ?: return@withContext
        if (item.deletedAt != null) {
            finalizeDeletedSyncItem(id, item.imageLocalPath)
        } else {
            val now = clock.millis()
            clipDao.markSyncFailed(
                id = id,
                error = error,
                nextRetryAt = now + nextRetryDelayMillis,
                updatedAt = now
            )
        }
    }

    private suspend fun finalizeDeletedSyncItem(id: Long, imagePath: String?) {
        val pathToDelete = database.withTransaction {
            val rows = clipDao.hardDeleteById(id)
            if (rows > 0 && imagePath != null && clipDao.countAllByImagePath(imagePath) == 0) {
                imagePath
            } else {
                null
            }
        }
        if (pathToDelete != null) {
            thumbnailCache?.evictByPath(pathToDelete)
            deleteManagedWebpFile(pathToDelete)
        }
    }

    suspend fun runSyncMaintenance(staleThresholdMillis: Long = DEFAULT_STALE_SYNC_MS) =
        withContext(ioDispatcher) {
            val now = clock.millis()
            val staleBefore = now - staleThresholdMillis
            clipDao.recoverStaleSyncing(staleBeforeMillis = staleBefore, updatedAt = now)

            val staleDeleted = clipDao.getStaleSoftDeleted(staleBefore)
            for (row in staleDeleted) {
                finalizeDeletedSyncItem(row.id, row.imageLocalPath)
            }
        }

    suspend fun sweepOrphanedWebpFiles(
        graceMillis: Long = ORPHAN_WEBP_GRACE_MS,
        stagingGraceMillis: Long = STAGING_ORPHAN_GRACE_MS
    ): Int = withContext(ioDispatcher) {
        storageMaintenanceMutex.withLock {
            var removed = 0
            if (webpDir.exists()) {
                val referenced = clipDao.getAllReferencedImagePaths()
                    .mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
                    .toSet()
                val cutoff = clock.millis() - graceMillis
                webpDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoff) {
                        val canonical = runCatching { file.canonicalPath }.getOrNull()
                        if (canonical != null && canonical !in referenced && file.delete()) {
                            removed++
                        }
                    }
                }
            }
            removed += sweepStagingDirInternal(stagingDir, stagingGraceMillis)
            removed
        }
    }

    private fun sweepStagingDirInternal(dir: File?, graceMillis: Long): Int {
        if (dir == null || !dir.exists()) return 0
        val cutoff = clock.millis() - graceMillis
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff && file.delete()) {
                removed++
            }
        }
        return removed
    }

    private fun deleteManagedWebpFile(path: String) {
        runCatching {
            val dirCanonical = webpDir.canonicalPath
            val target = File(path)
            val targetCanonical = target.canonicalPath
            if (targetCanonical.startsWith(dirCanonical + File.separator) && target.exists()) {
                target.delete()
            }
        }
    }

    companion object {
        const val MAX_TEXT_BYTES = 256 * 1024
        const val DEFAULT_STALE_SYNC_MS = 10 * 60 * 1000L
        const val ORPHAN_WEBP_GRACE_MS = 24 * 60 * 60 * 1000L
        const val STAGING_ORPHAN_GRACE_MS = 60 * 60 * 1000L // 1 hour

        fun escapeLikeQuery(query: String): String {
            if (query.isEmpty()) return ""
            return query
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
        }

        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
