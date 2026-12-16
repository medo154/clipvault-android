package com.clipvault.app.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.concurrent.atomic.AtomicLong

sealed interface SyncConfigState {
    data object Loading : SyncConfigState
    data object Unconfigured : SyncConfigState
    data class Ready(val url: String, val token: String) : SyncConfigState
    data class CorruptedNeedsReauth(val reason: String) : SyncConfigState
}

sealed interface SaveConfigResult {
    data object Saved : SaveConfigResult
    data class InvalidInput(val reason: String) : SaveConfigResult
}

class SecureConfigStore(
    context: Context,
    private val secretAead: SecretAead,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val epoch = AtomicLong(0L)

    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _state = MutableStateFlow<SyncConfigState>(SyncConfigState.Loading)
    val state: StateFlow<SyncConfigState> = _state.asStateFlow()

    suspend fun awaitResolvedState(): SyncConfigState {
        if (_state.value is SyncConfigState.Loading) {
            initLoad()
        }
        return state.first { it !is SyncConfigState.Loading }
    }

    private suspend fun initLoad() {
        val capturedEpoch = epoch.get()
        val resolved = withContext(ioDispatcher) {
            mutex.withLock {
                if (epoch.get() != capturedEpoch) return@withLock _state.value
                readStateInternal()
            }
        }
        if (epoch.get() == capturedEpoch) {
            _state.value = resolved
        }
    }

    suspend fun refresh(): SyncConfigState = withContext(ioDispatcher) {
        mutex.withLock {
            epoch.incrementAndGet()
            val next = readStateInternal()
            _state.value = next
            next
        }
    }

    suspend fun saveConfig(rawUrl: String, rawToken: String): SaveConfigResult =
        withContext(ioDispatcher + NonCancellable) {
            val url = rawUrl.trim()
            val token = rawToken.trim()

            val validationError = validateHttpsUrl(url)
            if (validationError != null) {
                return@withContext SaveConfigResult.InvalidInput(validationError)
            }
            if (token.isEmpty()) {
                return@withContext SaveConfigResult.InvalidInput("Token must not be blank.")
            }

            mutex.withLock {
                epoch.incrementAndGet()
                try {
                    writeEncryptedInternal(url, token)
                    _state.value = SyncConfigState.Ready(url, token)
                    SaveConfigResult.Saved
                } catch (e: Exception) {
                    _state.value = SyncConfigState.CorruptedNeedsReauth(
                        e.message ?: "Failed to encrypt sync credentials."
                    )
                    SaveConfigResult.InvalidInput(e.message ?: "Encryption error")
                }
            }
        }

    suspend fun resetKeysetAndSave(rawUrl: String, rawToken: String): SaveConfigResult =
        withContext(ioDispatcher + NonCancellable) {
            val url = rawUrl.trim()
            val token = rawToken.trim()

            val validationError = validateHttpsUrl(url)
            if (validationError != null) {
                return@withContext SaveConfigResult.InvalidInput(validationError)
            }
            if (token.isEmpty()) {
                return@withContext SaveConfigResult.InvalidInput("Token must not be blank.")
            }

            mutex.withLock {
                epoch.incrementAndGet()
                try {
                    clearConfigPrefsInternal()
                    secretAead.resetKeyset()
                    writeEncryptedInternal(url, token)
                    _state.value = SyncConfigState.Ready(url, token)
                    SaveConfigResult.Saved
                } catch (e: Exception) {
                    _state.value = SyncConfigState.CorruptedNeedsReauth(
                        e.message ?: "Keyset reset failed."
                    )
                    SaveConfigResult.InvalidInput(e.message ?: "Keyset reset error")
                }
            }
        }

    suspend fun resetCorruptedConfig() {
        withContext(ioDispatcher + NonCancellable) {
            mutex.withLock {
                epoch.incrementAndGet()
                clearConfigPrefsInternal()
                runCatching { secretAead.resetKeyset() }
                _state.value = SyncConfigState.Unconfigured
            }
        }
    }

    suspend fun clearConfig() {
        withContext(ioDispatcher + NonCancellable) {
            mutex.withLock {
                epoch.incrementAndGet()
                clearConfigPrefsInternal()
                _state.value = SyncConfigState.Unconfigured
            }
        }
    }

    private fun writeEncryptedInternal(url: String, token: String) {
        val encryptedUrl = Base64.encodeToString(
            secretAead.encrypt(url.toByteArray(Charsets.UTF_8), AAD),
            Base64.NO_WRAP
        )
        val encryptedToken = Base64.encodeToString(
            secretAead.encrypt(token.toByteArray(Charsets.UTF_8), AAD),
            Base64.NO_WRAP
        )
        prefs.edit()
            .putString(KEY_ENC_URL, encryptedUrl)
            .putString(KEY_ENC_TOKEN, encryptedToken)
            .commit()
    }

    private fun clearConfigPrefsInternal() {
        prefs.edit().clear().commit()
    }

    private fun readStateInternal(): SyncConfigState {
        val encUrl = prefs.getString(KEY_ENC_URL, null)
        val encToken = prefs.getString(KEY_ENC_TOKEN, null)

        if (encUrl == null && encToken == null) {
            return SyncConfigState.Unconfigured
        }
        if (encUrl.isNullOrBlank() || encToken.isNullOrBlank()) {
            return SyncConfigState.CorruptedNeedsReauth("Incomplete encrypted sync configuration.")
        }

        return try {
            val url = String(
                secretAead.decrypt(Base64.decode(encUrl, Base64.DEFAULT), AAD),
                Charsets.UTF_8
            )
            val token = String(
                secretAead.decrypt(Base64.decode(encToken, Base64.DEFAULT), AAD),
                Charsets.UTF_8
            )
            if (validateHttpsUrl(url) != null || token.isBlank()) {
                SyncConfigState.CorruptedNeedsReauth("Decrypted sync configuration is invalid.")
            } else {
                SyncConfigState.Ready(url, token)
            }
        } catch (e: Exception) {
            SyncConfigState.CorruptedNeedsReauth(
                e.message ?: "Unable to decrypt sync configuration."
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "clipvault_secure_config"
        private const val KEY_ENC_URL = "enc_apps_script_url"
        private const val KEY_ENC_TOKEN = "enc_apps_script_token"
        private val AAD = "clipvault.sync.config.v1".toByteArray(Charsets.UTF_8)

        fun validateHttpsUrl(url: String): String? {
            if (url.isBlank()) return "Apps Script URL must not be blank."
            val uri = runCatching { URI(url) }.getOrNull()
                ?: return "Invalid Apps Script URL format."
            if (!"https".equals(uri.scheme, ignoreCase = true)) {
                return "Apps Script URL must use https://."
            }
            if (uri.host.isNullOrBlank()) {
                return "Apps Script URL must contain a valid host."
            }
            return null
        }
    }
}
