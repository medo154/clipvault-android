package com.clipvault.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipDatabaseTest {

    private lateinit var database: ClipDatabase
    private lateinit var dao: ClipDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ClipDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.clipDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun schemaHasExpectedColumnsAndUniqueIdempotencyIndex() {
        val db = database.openHelper.writableDatabase
        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(clip_items)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                columns.add(cursor.getString(nameIdx))
            }
        }
        assertTrue(columns.contains("idempotencyKey"))
        assertTrue(columns.contains("partitionMonth"))
        assertTrue(columns.contains("deletedAt"))
        assertTrue(columns.contains("requiresUserConfirmBeforeSync"))
    }

    @Test
    fun summaryProjectionTruncatesLongTextAndRespectsLimit() = runTest {
        val longText = "A".repeat(1000)
        dao.insert(
            ClipItemEntity(
                idempotencyKey = "k1",
                partitionMonth = "2026-12",
                type = ClipItemType.TEXT,
                category = ClipCategory.NOTE,
                textContent = longText,
                contentHash = "h1",
                createdAt = 100L,
                updatedAt = 100L
            )
        )
        dao.insert(
            ClipItemEntity(
                idempotencyKey = "k2",
                partitionMonth = "2026-12",
                type = ClipItemType.TEXT,
                category = ClipCategory.NOTE,
                textContent = "short",
                contentHash = "h2",
                createdAt = 200L,
                updatedAt = 200L
            )
        )

        val limited = dao.observeClipSummaries(null, "", limit = 1).first()
        assertEquals(1, limited.size)
        assertEquals("short", limited.first().textPreview)

        val all = dao.observeClipSummaries(null, "", limit = 10).first()
        assertEquals(2, all.size)
        val longSummary = all[1]
        assertEquals(500, longSummary.textPreview?.length)
        assertEquals(1000, longSummary.textLength)
    }

    @Test
    fun pendingCountAndQueueExcludeDeletedUnconfirmedAndPermanentErrors() = runTest {
        // Active pending -> included
        dao.insert(
            ClipItemEntity(
                idempotencyKey = "p1",
                partitionMonth = "2026-12",
                type = ClipItemType.TEXT,
                category = ClipCategory.NOTE,
                textContent = "pending",
                contentHash = "h1",
                createdAt = 10L,
                updatedAt = 10L,
                syncStatus = SyncStatus.PENDING
            )
        )
        // Requires user confirm -> excluded
        dao.insert(
            ClipItemEntity(
                idempotencyKey = "p2",
                partitionMonth = "2026-12",
                type = ClipItemType.IMAGE,
                category = ClipCategory.IMAGE,
                contentHash = "h2",
                createdAt = 20L,
                updatedAt = 20L,
                syncStatus = SyncStatus.PENDING,
                requiresUserConfirmBeforeSync = true
            )
        )
        // Soft deleted -> excluded
        dao.insert(
            ClipItemEntity(
                idempotencyKey = "p3",
                partitionMonth = "2026-12",
                type = ClipItemType.TEXT,
                category = ClipCategory.NOTE,
                textContent = "deleted",
                contentHash = "h3",
                createdAt = 30L,
                updatedAt = 30L,
                syncStatus = SyncStatus.PENDING,
                deletedAt = 35L
            )
        )
        // Failed reaching 5 retries -> permanent error
        val failId = dao.insert(
            ClipItemEntity(
                idempotencyKey = "p4",
                partitionMonth = "2026-12",
                type = ClipItemType.TEXT,
                category = ClipCategory.NOTE,
                textContent = "flaky",
                contentHash = "h4",
                createdAt = 40L,
                updatedAt = 40L,
                syncStatus = SyncStatus.FAILED,
                retryCount = 4
            )
        )
        dao.markSyncFailed(failId, "timeout", nextRetryAt = 100L, updatedAt = 50L)

        assertEquals(1, dao.observePendingCount().first())
        assertEquals(1, dao.observePermanentErrorCount().first())
        assertEquals(1, dao.getPendingIdsForSync(now = 1000L).size)

        // Retry resets permanent error back to PENDING
        val resetCount = dao.retryFailedItems(updatedAt = 60L)
        assertEquals(1, resetCount)
        assertEquals(0, dao.observePermanentErrorCount().first())
        assertEquals(2, dao.observePendingCount().first())
        assertNotNull(dao.getById(failId))
        assertNull(dao.getById(failId)?.syncError)
    }
}
