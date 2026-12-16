package com.clipvault.app.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipSummaryProjection
import com.clipvault.app.data.preferences.ThemeMode
import com.clipvault.app.data.preferences.UserPreferences
import com.clipvault.app.data.preferences.UserSettings
import com.clipvault.app.data.repository.ClipRepository
import com.clipvault.app.security.SaveConfigResult
import com.clipvault.app.security.SecureConfigStore
import com.clipvault.app.security.SyncConfigState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val clipRepository: ClipRepository,
    private val userPreferences: UserPreferences,
    private val secureConfigStore: SecureConfigStore
) : ViewModel() {

    val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    val selectedCategory: StateFlow<ClipCategory?> = savedStateHandle
        .getStateFlow<String?>(KEY_SELECTED_CATEGORY, null)
        .map { name -> name?.let { runCatching { ClipCategory.valueOf(it) }.getOrNull() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val showSettingsSheet: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_SHOW_SETTINGS, false)
    val pendingDeleteClipId: StateFlow<Long?> = savedStateHandle.getStateFlow(KEY_PENDING_DELETE_ID, null)
    val fullTextClipId: StateFlow<Long?> = savedStateHandle.getStateFlow(KEY_FULL_TEXT_ID, null)
    val showResetConfigDialog: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_SHOW_RESET_DIALOG, false)
    val showNotifSettingsDialog: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_SHOW_NOTIF_DIALOG, false)

    val settings: StateFlow<UserSettings?> = userPreferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val totalCount: StateFlow<Int> = clipRepository.observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pendingCount: StateFlow<Int> = clipRepository.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pendingApprovalCount: StateFlow<Int> = clipRepository.observePendingApprovalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val permanentErrorCount: StateFlow<Int> = clipRepository.observePermanentErrorCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val syncConfigState: StateFlow<SyncConfigState> = secureConfigStore.state

    private val debouncedQuery = searchQuery
        .map { it.trim() }
        .debounce(SEARCH_DEBOUNCE_MS)
        .distinctUntilChanged()

    val clips: StateFlow<List<ClipSummaryProjection>> = combine(selectedCategory, debouncedQuery) { cat, q ->
        cat to q
    }.flatMapLatest { (cat, q) ->
        clipRepository.observeClipSummaries(cat, q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val fullTextContent: StateFlow<String?> = fullTextClipId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else flowOf(clipRepository.getById(id)?.textContent)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun selectCategory(category: ClipCategory?) {
        val current = selectedCategory.value
        savedStateHandle[KEY_SELECTED_CATEGORY] = if (current == category) null else category?.name
    }

    fun setShowSettingsSheet(show: Boolean) {
        savedStateHandle[KEY_SHOW_SETTINGS] = show
    }

    fun requestDeleteClip(id: Long) {
        savedStateHandle[KEY_PENDING_DELETE_ID] = id
    }

    fun dismissDeleteClip() {
        savedStateHandle[KEY_PENDING_DELETE_ID] = null
    }

    fun confirmDeleteClip() {
        val id = pendingDeleteClipId.value ?: return
        savedStateHandle[KEY_PENDING_DELETE_ID] = null
        viewModelScope.launch {
            withContext(NonCancellable) {
                clipRepository.deleteById(id)
            }
        }
    }

    fun openFullText(id: Long) {
        savedStateHandle[KEY_FULL_TEXT_ID] = id
    }

    fun closeFullText() {
        savedStateHandle[KEY_FULL_TEXT_ID] = null
    }

    fun setShowResetConfigDialog(show: Boolean) {
        savedStateHandle[KEY_SHOW_RESET_DIALOG] = show
    }

    fun setShowNotifSettingsDialog(show: Boolean) {
        savedStateHandle[KEY_SHOW_NOTIF_DIALOG] = show
    }

    fun togglePin(id: Long, pinned: Boolean) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                clipRepository.setPinned(id, pinned)
            }
        }
    }

    fun approveClipForSync(id: Long) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                clipRepository.confirmClipForSync(id)
            }
        }
    }

    fun retryFailedSync() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                clipRepository.retryFailedItems()
            }
        }
    }

    fun confirmResetCorruptedConfig() {
        savedStateHandle[KEY_SHOW_RESET_DIALOG] = false
        viewModelScope.launch {
            secureConfigStore.resetCorruptedConfig()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            userPreferences.setThemeMode(mode)
        }
    }

    fun setQuickCaptureNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setQuickCaptureNotificationEnabled(enabled)
        }
    }

    fun setWifiOnlySync(wifiOnly: Boolean) {
        viewModelScope.launch {
            userPreferences.setWifiOnlySync(wifiOnly)
        }
    }

    fun setFilterSensitivePatterns(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setFilterSensitivePatterns(enabled)
        }
    }

    fun addExcludedPackage(packageName: String) {
        viewModelScope.launch {
            userPreferences.addExcludedPackage(packageName)
        }
    }

    fun removeExcludedPackage(packageName: String) {
        viewModelScope.launch {
            userPreferences.removeExcludedPackage(packageName)
        }
    }

    fun resetExcludedPackagesToDefault() {
        viewModelScope.launch {
            userPreferences.setExcludedPackages(UserSettings.DEFAULT_EXCLUDED_PACKAGES)
        }
    }

    suspend fun saveSyncConfig(url: String, token: String): SaveConfigResult {
        return if (syncConfigState.value is SyncConfigState.CorruptedNeedsReauth) {
            secureConfigStore.resetKeysetAndSave(url, token)
        } else {
            secureConfigStore.saveConfig(url, token)
        }
    }

    fun clearSyncConfig() {
        viewModelScope.launch {
            secureConfigStore.clearConfig()
        }
    }

    fun setAutoSyncUnattributedText(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setAutoSyncUnattributedText(enabled)
        }
    }

    fun setRequireApprovalForUnattributedImages(required: Boolean) {
        viewModelScope.launch {
            userPreferences.setRequireApprovalForUnattributedImages(required)
        }
    }

    suspend fun loadFullText(id: Long): String? = clipRepository.getById(id)?.textContent

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 250L
        private const val KEY_SEARCH_QUERY = "search_query"
        private const val KEY_SELECTED_CATEGORY = "selected_category"
        private const val KEY_SHOW_SETTINGS = "show_settings_sheet"
        private const val KEY_PENDING_DELETE_ID = "pending_delete_clip_id"
        private const val KEY_FULL_TEXT_ID = "full_text_clip_id"
        private const val KEY_SHOW_RESET_DIALOG = "show_reset_config_dialog"
        private const val KEY_SHOW_NOTIF_DIALOG = "show_notif_settings_dialog"

        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                val app = checkNotNull(extras[APPLICATION_KEY]) as ClipVaultApp
                val savedStateHandle = extras.createSavedStateHandle()
                return HomeViewModel(
                    savedStateHandle = savedStateHandle,
                    clipRepository = app.clipRepository,
                    userPreferences = app.userPreferences,
                    secureConfigStore = app.secureConfigStore
                ) as T
            }
        }
    }
}
