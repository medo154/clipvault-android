package com.clipvault.app.sync

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.security.SecureConfigStore
import com.clipvault.app.security.SyncConfigState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlin.math.min

class ClipSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as ClipVaultApp
        return executeSync(
            context = applicationContext,
            app = app,
            uploader = app.syncUploader
        )
    }

    companion object {
        private const val BATCH_LIMIT = 20
        private const val BASE_RETRY_DELAY_MS = 60_000L
        private const val MAX_RETRY_DELAY_MS = 60 * 60_000L

        suspend fun executeSync(
            context: Context,
            app: ClipVaultApp,
            uploader: SyncUploader,
            secureConfigStore: SecureConfigStore = app.secureConfigStore
        ): Result {
            return app.clipRepository.syncMutex.withLock {
                app.clipRepository.runSyncMaintenance()

                val configState = secureConfigStore.awaitResolvedState()
                if (configState !is SyncConfigState.Ready) {
                    return@withLock Result.success()
                }

                val settings = app.userPreferences.settingsFlow.first()
                if (settings.wifiOnlySync && isActiveNetworkMetered(context)) {
                    return@withLock Result.retry()
                }

                val pendingIds = app.clipRepository.getPendingIdsForSync(limit = BATCH_LIMIT)
                if (pendingIds.isEmpty()) {
                    return@withLock Result.success()
                }

                var hadTransientFailure = false
                for (id in pendingIds) {
                    if (!app.clipRepository.markSyncing(id)) continue
                    val item = app.clipRepository.getById(id) ?: continue
                    if (item.deletedAt != null) {
                        app.clipRepository.completeSyncSuccess(id, null, null)
                        continue
                    }

                    when (val result = uploader.uploadClip(configState.url, configState.token, item)) {
                        is UploadResult.Success -> {
                            app.clipRepository.completeSyncSuccess(
                                id = id,
                                driveFileId = result.fileId,
                                driveUrl = result.fileUrl
                            )
                        }
                        is UploadResult.TransientError -> {
                            hadTransientFailure = true
                            app.clipRepository.completeSyncFailure(
                                id = id,
                                error = result.message,
                                nextRetryDelayMillis = computeBackoffMs(item.retryCount)
                            )
                        }
                        is UploadResult.FatalError -> {
                            app.clipRepository.completeSyncFailure(
                                id = id,
                                error = result.message,
                                nextRetryDelayMillis = MAX_RETRY_DELAY_MS
                            )
                        }
                    }
                }

                if (hadTransientFailure) Result.retry() else Result.success()
            }
        }

        private fun isActiveNetworkMetered(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            return cm.isActiveNetworkMetered
        }

        internal fun computeBackoffMs(retryCount: Int): Long {
            val shift = retryCount.coerceIn(0, 6)
            return min(BASE_RETRY_DELAY_MS shl shift, MAX_RETRY_DELAY_MS)
        }
    }
}
