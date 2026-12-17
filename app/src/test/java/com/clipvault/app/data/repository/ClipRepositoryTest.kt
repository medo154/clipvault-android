package com.clipvault.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.clipvault.app.data.local.ClipDao
import com.clipvault.app.data.local.ClipDatabase
import com.clipvault.app.data.local.SyncStatus
import com.clipvault.app.data.preferences.UserPreferences
import com.clipvault.app.domain.ImagePrivacyScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

private class MutableClock(
    private var currentInstant: Instant,
    private val zoneId: ZoneId = ZoneId.of("UTC")
) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = MutableClock(currentInstant, zone)
    override fun instant(): Instant = currentInstant
    fun advanceTo(instant: Instant) {
        currentInstant = instant
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipRepositoryTest {

    private lateinit var context: Context
    private lateinit var database: ClipDatabase
    private lateinit var dao: ClipDao
    private lateinit var prefs: UserPreferences
    private lateinit var webpDir: File
    private lateinit var stagingDir: File
    private lateinit var clock: MutableClock
    private lateinit var repository: ClipRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ClipDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.clipDao()
        prefs = UserPreferences(context)
        kotlinx.coroutines.runBlocking {
            prefs.setFilterSensitivePatterns(true)
            prefs.setAutoSyncUnattributedText(false)
            prefs.setRequireApprovalForUnattributedImages(true)
            prefs.setExcludedPackages(com.clipvault.app.data.preferences.UserSettings.DEFAULT_EXCLUDED_PACKAGES)
        }
        webpDir = File(context.cacheDir, "test_clips_webp_${System.nanoTime()}").apply { mkdirs() }
        stagingDir = File(context.cacheDir, "test_staging_${System.nanoTime()}").apply { mkdirs() }
        clock = MutableClock(Instant.parse("2026-12-16T10:00:00Z"))
        repository = ClipRepository(
            database = database,
            clipDao = dao,
            userPreferences = prefs,
            webpDir = webpDir,
            stagingDir = stagingDir,
            clock = clock,
            ioDispatcher = Dispatchers.Unconfined
        )
    }

    @After
    fun teardown() {
        database.close()
        webpDir.deleteRecursively()
        stagingDir.deleteRecursively()
    }

    @Test
    fun rejectsClipsLargerThan256Kb() = runTest {
        val hugeText = "x".repeat(ClipRepository.MAX_TEXT_BYTES + 1)
        val result = repository.saveText(hugeText)
        assertTrue(result is CaptureResult.TooLarge)
    }

    @Test
    fun deduplicatesWithinSameMonthAndAllowsNewRowNextMonth() = runTest {
        val first = repository.saveText("Monthly recurring note")
        assertTrue(first is CaptureResult.Saved)

        val sameMonth = repository.saveText("Monthly recurring note")
        assertEquals(CaptureResult.SkippedDuplicate, sameMonth)

        clock.advanceTo(Instant.parse("2027-01-02T10:00:00Z"))
        val nextMonth = repository.saveText("Monthly recurring note")
        assertTrue(nextMonth is CaptureResult.Saved)
        assertEquals(2, repository.observeTotalCount().first())
    }

    @Test
    fun escapesLikeWildcardsInSearchQueries() = runTest {
        repository.saveText("100% discount_code")
        repository.saveText("regular note without symbols")

        val percentResults = repository.observeClipSummaries(null, "%").first()
        assertEquals(1, percentResults.size)

        val underscoreResults = repository.observeClipSummaries(null, "_").first()
        assertEquals(1, underscoreResults.size)
    }

    @Test
    fun saveImageCleansUpStagedWebpOnDuplicateOrBlockAndFlagsUnattributedImage() = runTest {
        val staged1 = File(stagingDir, "img1.webp").apply { writeText("webp-bytes-1") }
        val r1 = repository.saveImage(staged1, imageSha256 = "abc123", sourceApp = null)
        assertTrue(r1 is CaptureResult.Saved)
        val savedId = (r1 as CaptureResult.Saved).id
        val savedEntity = repository.getById(savedId)!!
        assertTrue(savedEntity.requiresUserConfirmBeforeSync)
        assertTrue(File(savedEntity.imageLocalPath!!).exists())
        assertFalse(staged1.exists())

        // Duplicate must remove staged file and leave no extra file
        val stagedDup = File(stagingDir, "img_dup.webp").apply { writeText("webp-bytes-1") }
        val rDup = repository.saveImage(stagedDup, imageSha256 = "abc123", sourceApp = null)
        assertEquals(CaptureResult.SkippedDuplicate, rDup)
        assertFalse(stagedDup.exists())

        // Blocked by caption/OCR removes staged file
        val ocrScanner = object : ImagePrivacyScanner {
            override val isAvailable: Boolean = true
            override suspend fun extractText(webpFile: File): String = "Your OTP code is 492817"
        }
        val repoWithOcr = ClipRepository(
            database = database,
            clipDao = dao,
            userPreferences = prefs,
            webpDir = webpDir,
            imagePrivacyScanner = ocrScanner,
            clock = clock,
            ioDispatcher = Dispatchers.Unconfined
        )
        val stagedBlocked = File(stagingDir, "img_otp.webp").apply { writeText("webp-otp") }
        val rBlocked = repoWithOcr.saveImage(stagedBlocked, imageSha256 = "otp999")
        assertTrue(rBlocked is CaptureResult.BlockedSensitive)
        assertFalse(stagedBlocked.exists())
    }

    @Test
    fun atomicSyncDeleteAndStaleRecoveryLeaveNoDeadRowsOrOrphanFiles() = runTest {
        val staged = File(stagingDir, "sync_img.webp").apply { writeText("img-sync") }
        val saved = repository.saveImage(staged, imageSha256 = "sync1", sourceApp = "com.whatsapp") as CaptureResult.Saved
        val entity = repository.getById(saved.id)!!
        val storedFile = File(entity.imageLocalPath!!)
        assertTrue(storedFile.exists())

        assertTrue(repository.markSyncing(saved.id))
        // Delete while syncing soft-deletes without removing file yet
        assertTrue(repository.deleteById(saved.id))
        assertNotNull(repository.getById(saved.id)?.deletedAt)
        assertTrue(storedFile.exists())

        // Completing sync finalizes deletion and deletes WebP
        repository.completeSyncSuccess(saved.id, driveFileId = "d1", driveUrl = "https://drive.google.com/d1")
        assertNull(repository.getById(saved.id))
        assertFalse(storedFile.exists())
    }

    @Test
    fun sweepOrphanedWebpRespects24HourGracePeriodAndSweepsStaging() = runTest {
        val freshOrphan = File(webpDir, "fresh.webp").apply {
            writeText("fresh")
            setLastModified(clock.millis() - 1000L)
        }
        val oldOrphan = File(webpDir, "old.webp").apply {
            writeText("old")
            setLastModified(clock.millis() - (25L * 60L * 60L * 1000L))
        }
        val oldStaged = File(stagingDir, "raw_stale.tmp").apply {
            writeText("stale")
            setLastModified(clock.millis() - (2L * 60L * 60L * 1000L))
        }

        val removed = repository.sweepOrphanedWebpFiles()
        assertEquals(2, removed)
        assertTrue(freshOrphan.exists())
        assertFalse(oldOrphan.exists())
        assertFalse(oldStaged.exists())
    }

    @Test
    fun unattributedTextRequiresApprovalByDefaultAndConfirmClearsIt() = runTest {
        val saved = repository.saveText("Manual clipboard note", sourceApp = null) as CaptureResult.Saved
        val entity = repository.getById(saved.id)!!
        assertTrue(entity.requiresUserConfirmBeforeSync)
        assertEquals(1, repository.observePendingApprovalCount().first())
        assertEquals(0, repository.observePendingCount().first())

        repository.confirmClipForSync(saved.id)
        assertFalse(repository.getById(saved.id)!!.requiresUserConfirmBeforeSync)
        assertEquals(0, repository.observePendingApprovalCount().first())
        assertEquals(1, repository.observePendingCount().first())
    }
}
