package com.clipvault.app.capture

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.data.local.ClipCategory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptureEntryPointsTest {

    @Test
    fun quickCaptureFinishesImmediatelyWhenKeyguardLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        shadowOf(keyguard).setKeyguardLocked(true)

        val controller = Robolectric.buildActivity(QuickCaptureActivity::class.java).create()
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun shareReceiverIgnoresUntrustedReferrerAndSavesFallbackTextWhenImageFails() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as ClipVaultApp
        app.userPreferences.setFilterSensitivePatterns(true)

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///nonexistent/missing.png"))
            putExtra(Intent.EXTRA_TEXT, "https://example.com/shared-article")
            putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://com.cib.cibmobile"))
        }

        val controller = Robolectric.buildActivity(ShareReceiverActivity::class.java, intent).create()

        val clips = withTimeout(5_000L) {
            app.clipRepository.observeClipSummaries(null, "").first { it.isNotEmpty() }
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(1, clips.size)
        assertEquals(ClipCategory.LINK, clips.first().category)
        // Spoofed EXTRA_REFERRER must never be accepted as verified sourceApp
        assertNull(clips.first().sourceApp)
        assertTrue(clips.first().requiresUserConfirmBeforeSync)
        assertTrue(controller.get().isFinishing)
    }
}
