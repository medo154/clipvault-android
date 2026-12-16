package com.clipvault.app.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class InMemoryJvmSecretAead : SecretAead {
    private var aead: Aead = newAead()
    var resetCount = 0

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.encrypt(plaintext, associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.decrypt(ciphertext, associatedData)

    override fun resetKeyset() {
        resetCount++
        aead = newAead()
    }

    private fun newAead(): Aead {
        AeadConfig.register()
        val handle = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM)
        return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecureConfigStoreTest {

    private lateinit var context: Context
    private lateinit var secretAead: InMemoryJvmSecretAead
    private lateinit var store: SecureConfigStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("clipvault_secure_config", Context.MODE_PRIVATE)
            .edit().clear().commit()
        secretAead = InMemoryJvmSecretAead()
        store = SecureConfigStore(context, secretAead, Dispatchers.Unconfined)
    }

    @Test
    fun startsLoadingAndResolvesToUnconfigured() = runTest {
        assertEquals(SyncConfigState.Loading, store.state.value)
        val resolved = store.awaitResolvedState()
        assertEquals(SyncConfigState.Unconfigured, resolved)
    }

    @Test
    fun rejectsCleartextHttpAndEncryptsValidHttpsCredentials() = runTest {
        val httpResult = store.saveConfig("http://script.google.com/macros/s/abc/exec", "tok123")
        assertTrue(httpResult is SaveConfigResult.InvalidInput)

        val okResult = store.saveConfig("https://script.google.com/macros/s/abc/exec", "tok123")
        assertEquals(SaveConfigResult.Saved, okResult)

        val state = store.refresh()
        assertEquals(
            SyncConfigState.Ready("https://script.google.com/macros/s/abc/exec", "tok123"),
            state
        )
    }

    @Test
    fun corruptedKeysetRecoversViaResetCorruptedConfigAndResetKeysetAndSave() = runTest {
        store.saveConfig("https://script.google.com/macros/s/abc/exec", "tok123")

        secretAead.resetKeyset()
        val corruptedState = store.refresh()
        assertTrue(corruptedState is SyncConfigState.CorruptedNeedsReauth)

        store.resetCorruptedConfig()
        assertEquals(SyncConfigState.Unconfigured, store.state.value)

        val recovered = store.resetKeysetAndSave(
            "https://script.google.com/macros/s/new/exec",
            "newToken456"
        )
        assertEquals(SaveConfigResult.Saved, recovered)
        assertEquals(
            SyncConfigState.Ready("https://script.google.com/macros/s/new/exec", "newToken456"),
            store.state.value
        )
    }
}
