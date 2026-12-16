package com.clipvault.app.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.security.KeyStore

interface SecretAead {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
    fun resetKeyset()
}

class TinkAndroidSecretAead(
    private val context: Context
) : SecretAead {

    companion object {
        private const val KEYSET_NAME = "clipvault_master_keyset"
        private const val KEYSET_PREFS = "clipvault_tink_keyset"
        private const val MASTER_KEY_ALIAS = "clipvault_master_key"
        private const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"

        @Volatile
        private var tinkRegistered = false

        private fun ensureTinkRegistered() {
            if (!tinkRegistered) {
                synchronized(this) {
                    if (!tinkRegistered) {
                        AeadConfig.register()
                        tinkRegistered = true
                    }
                }
            }
        }
    }

    private val lock = Any()
    @Volatile
    private var cachedAead: Aead? = null

    private fun getOrCreateAead(): Aead {
        cachedAead?.let { return it }
        return synchronized(lock) {
            cachedAead?.let { return it }
            ensureTinkRegistered()
            val handle = AndroidKeysetManager.Builder()
                .withSharedPref(context.applicationContext, KEYSET_NAME, KEYSET_PREFS)
                .withKeyTemplate(PredefinedAeadParameters.AES256_GCM)
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
            handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java).also {
                cachedAead = it
            }
        }
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        getOrCreateAead().encrypt(plaintext, associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        getOrCreateAead().decrypt(ciphertext, associatedData)

    override fun resetKeyset() {
        synchronized(lock) {
            cachedAead = null
            context.applicationContext
                .getSharedPreferences(KEYSET_PREFS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()

            runCatching {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
                keyStore.load(null)
                if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
                    keyStore.deleteEntry(MASTER_KEY_ALIAS)
                }
            }
        }
    }
}
