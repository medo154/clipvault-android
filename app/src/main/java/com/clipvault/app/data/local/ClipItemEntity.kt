package com.clipvault.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "clip_items",
    indices = [
        Index(value = ["contentHash"]),
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["createdAt"]),
        Index(value = ["syncStatus"]),
        Index(value = ["category"]),
        Index(value = ["deletedAt"])
    ]
)
data class ClipItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val idempotencyKey: String,
    val partitionMonth: String,
    val type: ClipItemType,
    val category: ClipCategory,
    val textContent: String? = null,
    val imageLocalPath: String? = null,
    val contentHash: String,
    val sourceApp: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val syncStatus: SyncStatus = SyncStatus.PENDING,
    val syncStartedAt: Long? = null,
    val retryCount: Int = 0,
    val nextRetryAt: Long = 0L,
    val syncError: String? = null,
    val syncedAt: Long? = null,
    val driveFileId: String? = null,
    val driveUrl: String? = null,
    val isPinned: Boolean = false,
    val deletedAt: Long? = null,
    val requiresUserConfirmBeforeSync: Boolean = false
)
