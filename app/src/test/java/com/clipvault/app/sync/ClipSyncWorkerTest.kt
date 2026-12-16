package com.clipvault.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.data.local.ClipItemEntity
import com.clipvault.app.data.local.SyncStatus
import com.clipvault.app.data.repository.CaptureResult
import com.clipvault.app.security.SecretAead
import com.clipvault.app.security.SecureConfigStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class WorkerTestSecretAead : SecretAead {
    private val aead: Aead = run {
        AeadConfig.register()
        KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM)
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.encrypt(plaintext, associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.decrypt(ciphertext, associatedData)

    override fun resetKeyset() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipSyncWorkerTest {

    @Test
    fun backoffScalesExponentiallyWithCeiling() {
        assertEquals(60_000L, ClipSyncWorker.computeBackoffMs(0))
        assertEquals(120_000L, ClipSyncWorker.computeBackoffMs(1))
        assertEquals(240_000L, ClipSyncWorker.computeBackoffMs(2))
        assertEquals(3_600_000L, ClipSyncWorker.computeBackoffMs(10))
    }

    @Test
    fun workerSkipsUnconfiguredStateAndUploadsConfirmedClipsWhenConfigured() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as ClipVaultApp
        context.getSharedPreferences("clipvault_secure_config", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val testConfigStore = SecureConfigStore(context, WorkerTestSecretAead(), Dispatchers.Unconfined)

        val saved = app.clipRepository.saveText(
            rawText = "https://developer.android.com/work",
            sourceApp = "com.android.chrome"
        ) as CaptureResult.Saved

        val noConfigResult = ClipSyncWorker.executeSync(
            context = context,
            app = app,
            uploader = object : SyncUploader {
                override suspend fun uploadClip(endpointUrl: String, token: String, item: ClipItemEntity): UploadResult =
                    UploadResult.Success("id", "url")
            },
            secureConfigStore = testConfigStore
        )
        assertEquals(ListenableWorker.Result.success(), noConfigResult)
        assertEquals(SyncStatus.PENDING, app.clipRepository.getById(saved.id)?.syncStatus)

        testConfigStore.saveConfig("https://script.google.com/macros/s/test/exec", "tok123")
        val syncedResult = ClipSyncWorker.executeSync(
            context = context,
            app = app,
            uploader = object : SyncUploader {
                override suspend fun uploadClip(endpointUrl: String, token: String, item: ClipItemEntity): UploadResult =
                    UploadResult.Success("drive-id-1", "https://drive.google.com/file/d/drive-id-1")
            },
            secureConfigStore = testConfigStore
        )
        assertEquals(ListenableWorker.Result.success(), syncedResult)
        val updated = app.clipRepository.getById(saved.id)!!
        assertEquals(SyncStatus.SYNCED, updated.syncStatus)
        assertEquals("drive-id-1", updated.driveFileId)
        assertTrue(updated.syncedAt != null)
    }
}
