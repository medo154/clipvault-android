package com.clipvault.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clipvault_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ARABIC("ar"),
    ENGLISH("en")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val quickCaptureNotificationEnabled: Boolean = false,
    val wifiOnlySync: Boolean = true,
    val filterSensitivePatterns: Boolean = true,
    val autoSyncUnattributedText: Boolean = false,
    val requireApprovalForUnattributedImages: Boolean = true,
    val excludedPackages: Set<String> = DEFAULT_EXCLUDED_PACKAGES
) {
    companion object {
        val DEFAULT_EXCLUDED_PACKAGES: Set<String> = setOf(
            "com.bitwarden.authenticator",
            "com.x8bit.bitwarden",
            "com.onepassword.android",
            "com.agilebits.onepassword",
            "com.lastpass.lpandroid",
            "com.dashlane",
            "keepass2android.keepass2android",
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.google.android.apps.walletnfcrel",
            "com.paypal.android.p2pmobile",
            "com.revolut.revolut",
            "com.eg.android.AlAhly",
            "com.nbe.alahly",
            "com.cib.cibmobile",
            "com.banquemisr.bm",
            "com.qnb.qnbalahli",
            "com.fawry.myfawry",
            "com.instapay.app",
            "com.vodafone.vodafonecash",
            "com.alahli.mobile",
            "com.alrajhibank.mobile",
            "com.snb.mobile"
        )
    }
}

class UserPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val QUICK_CAPTURE_NOTIF = booleanPreferencesKey("quick_capture_notif_enabled")
        val WIFI_ONLY_SYNC = booleanPreferencesKey("wifi_only_sync")
        val FILTER_SENSITIVE = booleanPreferencesKey("filter_sensitive_patterns")
        val AUTO_SYNC_UNATTRIBUTED_TEXT = booleanPreferencesKey("auto_sync_unattributed_text")
        val REQUIRE_APPROVAL_IMAGES = booleanPreferencesKey("require_approval_unattributed_images")
        val EXCLUDED_PACKAGES = stringSetPreferencesKey("excluded_packages")

        val LEGACY_APPS_SCRIPT_URL = stringPreferencesKey("apps_script_url")
        val LEGACY_APPS_SCRIPT_TOKEN = stringPreferencesKey("apps_script_token")
        val LEGACY_LANGUAGE = stringPreferencesKey("app_language")
        val LEGACY_AUTO_CAPTURE = booleanPreferencesKey("auto_capture_enabled")
        val LEGACY_PERSISTENT_NOTIF = booleanPreferencesKey("persistent_notif_enabled")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            quickCaptureNotificationEnabled = prefs[Keys.QUICK_CAPTURE_NOTIF] ?: false,
            wifiOnlySync = prefs[Keys.WIFI_ONLY_SYNC] ?: true,
            filterSensitivePatterns = prefs[Keys.FILTER_SENSITIVE] ?: true,
            autoSyncUnattributedText = prefs[Keys.AUTO_SYNC_UNATTRIBUTED_TEXT] ?: false,
            requireApprovalForUnattributedImages = prefs[Keys.REQUIRE_APPROVAL_IMAGES] ?: true,
            excludedPackages = prefs[Keys.EXCLUDED_PACKAGES] ?: UserSettings.DEFAULT_EXCLUDED_PACKAGES
        )
    }

    suspend fun purgeLegacyKeys() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_APPS_SCRIPT_URL)
            prefs.remove(Keys.LEGACY_APPS_SCRIPT_TOKEN)
            prefs.remove(Keys.LEGACY_LANGUAGE)
            prefs.remove(Keys.LEGACY_AUTO_CAPTURE)
            prefs.remove(Keys.LEGACY_PERSISTENT_NOTIF)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setQuickCaptureNotificationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.QUICK_CAPTURE_NOTIF] = enabled }
    }

    suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_SYNC] = wifiOnly }
    }

    suspend fun setFilterSensitivePatterns(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FILTER_SENSITIVE] = enabled }
    }

    suspend fun setAutoSyncUnattributedText(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC_UNATTRIBUTED_TEXT] = enabled }
    }

    suspend fun setRequireApprovalForUnattributedImages(required: Boolean) {
        context.dataStore.edit { it[Keys.REQUIRE_APPROVAL_IMAGES] = required }
    }

    suspend fun setExcludedPackages(packages: Set<String>) {
        context.dataStore.edit { it[Keys.EXCLUDED_PACKAGES] = packages }
    }

    suspend fun addExcludedPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_PACKAGES] ?: UserSettings.DEFAULT_EXCLUDED_PACKAGES
            prefs[Keys.EXCLUDED_PACKAGES] = current + clean
        }
    }

    suspend fun removeExcludedPackage(packageName: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_PACKAGES] ?: UserSettings.DEFAULT_EXCLUDED_PACKAGES
            prefs[Keys.EXCLUDED_PACKAGES] = current - packageName
        }
    }
}
