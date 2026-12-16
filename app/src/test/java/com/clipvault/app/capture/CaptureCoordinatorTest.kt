package com.clipvault.app.capture

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipDatabase
import com.clipvault.app.data.preferences.UserPreferences
import com.clipvault.app.data.repository.CaptureResult
import com.clipvault.app.data.repository.ClipRepository
import com.clipvault.app.domain.PrivacyBlockReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptureCoordinatorTest {

    private lateinit var context: Context
    private lateinit var database: ClipDatabase
    private lateinit var repository: ClipRepository
    private lateinit var clipboard: ClipboardManager
    private lateinit var webpDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ClipDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        webpDir = File(context.cacheDir, "capture_test_webp_${System.nanoTime()}").apply { mkdirs() }
        repository = ClipRepository(
            database = database,
            clipDao = database.clipDao(),
            userPreferences = UserPreferences(context),
            webpDir = webpDir,
            ioDispatcher = Dispatchers.Unconfined
        )
        clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.clearPrimaryClip()
    }

    @After
    fun teardown() {
        database.close()
        webpDir.deleteRecursively()
    }

    @Test
    fun capturesNormalLinkFromClipboard() = runTest {
        clipboard.setPrimaryClip(ClipData.newPlainText("url", "https://developer.android.com"))
        val result = CaptureCoordinator.captureFromClipboard(context, repository)
        assertTrue(result is CaptureResult.Saved)
        assertEquals(ClipCategory.LINK, (result as CaptureResult.Saved).category)
    }

    @Test
    fun blocksSensitiveFlaggedClipboardItem() = runTest {
        val clip = ClipData.newPlainText("secret", "my-password-123")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setPrimaryClip(clip)
        val result = CaptureCoordinator.captureFromClipboard(context, repository)
        assertEquals(
            CaptureResult.BlockedSensitive(PrivacyBlockReason.SYSTEM_SENSITIVE_FLAG),
            result
        )
    }

    @Test
    fun returnsEmptyWhenClipboardHasNoClip() = runTest {
        val result = CaptureCoordinator.captureFromClipboard(context, repository)
        assertEquals(CaptureResult.Empty, result)
    }
}
