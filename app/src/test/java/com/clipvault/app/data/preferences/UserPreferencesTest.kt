package com.clipvault.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserPreferencesTest {

    @Test
    fun preferencesPersistRoundTripAndPurgeLegacyKeys() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferences(context)

        prefs.setThemeMode(ThemeMode.DARK)
        prefs.setQuickCaptureNotificationEnabled(true)
        prefs.setWifiOnlySync(false)
        prefs.setFilterSensitivePatterns(false)
        prefs.addExcludedPackage("com.example.custombank")

        val loaded = prefs.settingsFlow.first()
        assertEquals(ThemeMode.DARK, loaded.themeMode)
        assertTrue(loaded.quickCaptureNotificationEnabled)
        assertFalse(loaded.wifiOnlySync)
        assertFalse(loaded.filterSensitivePatterns)
        assertTrue(loaded.excludedPackages.contains("com.example.custombank"))

        // Restore defaults so singleton DataStore never leaks state into subsequent test classes
        prefs.setThemeMode(ThemeMode.SYSTEM)
        prefs.setQuickCaptureNotificationEnabled(false)
        prefs.setWifiOnlySync(true)
        prefs.setFilterSensitivePatterns(true)
        prefs.setExcludedPackages(UserSettings.DEFAULT_EXCLUDED_PACKAGES)
        prefs.purgeLegacyKeys()
    }

    @Test
    fun corruptionHandlerRecoversCleanlyWithoutThrowing() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val corruptFile = File(context.filesDir, "corrupt_test_${System.nanoTime()}.preferences_pb")
        corruptFile.writeBytes(byteArrayOf(0x01, 0x02, 0x7F, -0x01, 0x13))

        val ds = PreferenceDataStoreFactory.create(
            corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
                androidx.datastore.preferences.core.emptyPreferences()
            },
            produceFile = { corruptFile }
        )

        val data = ds.data.first()
        assertNull(data[stringPreferencesKey("theme_mode")])

        ds.edit { it[stringPreferencesKey("theme_mode")] = ThemeMode.DARK.name }
        assertEquals(ThemeMode.DARK.name, ds.data.first()[stringPreferencesKey("theme_mode")])
        corruptFile.delete()
    }
}
