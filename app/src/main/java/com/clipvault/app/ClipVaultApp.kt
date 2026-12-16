package com.clipvault.app

import android.app.Application
import android.content.ComponentCallbacks2
import com.clipvault.app.data.local.ClipDatabase
import com.clipvault.app.data.preferences.UserPreferences
import com.clipvault.app.data.repository.ClipRepository
import com.clipvault.app.domain.NoOpImagePrivacyScanner
import com.clipvault.app.security.SecureConfigStore
import com.clipvault.app.security.TinkAndroidSecretAead
import com.clipvault.app.sync.DriveAppsScriptClient
import com.clipvault.app.sync.SyncScheduler
import com.clipvault.app.sync.SyncUploader
import com.clipvault.app.ui.home.ThumbnailCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock

class ClipVaultApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: ClipDatabase by lazy { ClipDatabase.getInstance(this) }
    val userPreferences: UserPreferences by lazy { UserPreferences(this) }
    val secretAead: TinkAndroidSecretAead by lazy { TinkAndroidSecretAead(this) }
    val thumbnailCache: ThumbnailCache by lazy { ThumbnailCache() }
    val syncUploader: SyncUploader by lazy { DriveAppsScriptClient(ioDispatcher = Dispatchers.IO) }
    val secureConfigStore: SecureConfigStore by lazy {
        SecureConfigStore(
            context = this,
            secretAead = secretAead,
            ioDispatcher = Dispatchers.IO
        )
    }
    val clipRepository: ClipRepository by lazy {
        ClipRepository(
            database = database,
            clipDao = database.clipDao(),
            userPreferences = userPreferences,
            webpDir = File(filesDir, "clips_webp"),
            stagingDir = File(cacheDir, "webp_staging"),
            thumbnailCache = thumbnailCache,
            imagePrivacyScanner = NoOpImagePrivacyScanner,
            clock = Clock.systemDefaultZone(),
            ioDispatcher = Dispatchers.IO
        )
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            runCatching { userPreferences.purgeLegacyKeys() }
            runCatching { secureConfigStore.awaitResolvedState() }
            runCatching { clipRepository.sweepOrphanedWebpFiles() }
            runCatching {
                val wifiOnly = userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
                SyncScheduler.ensurePeriodicSync(this@ClipVaultApp, wifiOnly)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            thumbnailCache.clear()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            thumbnailCache.trimToSize(ThumbnailCache.DEFAULT_MAX_BYTES / 2)
        }
    }
}
