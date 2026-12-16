package com.clipvault.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ApplicationProvider
import com.clipvault.app.data.preferences.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityStartupTest {

    @Test
    fun manifestRegistersAppLocalesMetadataHolderService() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val serviceName = ComponentName(
            context,
            "androidx.appcompat.app.AppLocalesMetadataHolderService"
        )
        val info = context.packageManager.getServiceInfo(
            serviceName,
            PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS
        )
        assertNotNull(info)
        assertEquals(true, info.metaData?.getBoolean("autoStoreLocales"))
    }

    @Test
    fun resolvesRegionalArabicAndEnglishTagsCorrectly() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar-EG"))
        assertEquals(AppLanguage.ARABIC, MainActivity.resolveAppLanguage())

        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en-US"))
        assertEquals(AppLanguage.ENGLISH, MainActivity.resolveAppLanguage())

        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        assertEquals(AppLanguage.SYSTEM, MainActivity.resolveAppLanguage())
    }
}
