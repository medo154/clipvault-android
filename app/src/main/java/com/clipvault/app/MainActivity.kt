package com.clipvault.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipvault.app.capture.CaptureCoordinator
import com.clipvault.app.capture.QuickCaptureNotifier
import com.clipvault.app.data.preferences.AppLanguage
import com.clipvault.app.data.preferences.UserSettings
import com.clipvault.app.security.SyncConfigState
import com.clipvault.app.sync.SyncScheduler
import com.clipvault.app.ui.home.HomeScreen
import com.clipvault.app.ui.home.HomeViewModel
import com.clipvault.app.ui.theme.ClipVaultTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: HomeViewModel by viewModels { HomeViewModel.Factory }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && QuickCaptureNotifier.canPostShortcut(this)) {
            QuickCaptureNotifier.showShortcut(this)
            viewModel.setQuickCaptureNotificationEnabled(true)
        } else {
            viewModel.setQuickCaptureNotificationEnabled(false)
            if (!shouldShowRequestPermissionRationaleCompat()) {
                viewModel.setShowNotifSettingsDialog(true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { viewModel.settings.value == null }

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ClipVaultApp

        setContent {
            val loadedSettings by viewModel.settings.collectAsStateWithLifecycle()
            val settings = loadedSettings ?: UserSettings()
            val clips by viewModel.clips.collectAsStateWithLifecycle()
            val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
            val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
            val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
            val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
            val pendingApprovalCount by viewModel.pendingApprovalCount.collectAsStateWithLifecycle()
            val permanentErrorCount by viewModel.permanentErrorCount.collectAsStateWithLifecycle()
            val syncConfigState by viewModel.syncConfigState.collectAsStateWithLifecycle()
            val showSettingsSheet by viewModel.showSettingsSheet.collectAsStateWithLifecycle()
            val pendingDeleteClipId by viewModel.pendingDeleteClipId.collectAsStateWithLifecycle()
            val fullTextContent by viewModel.fullTextContent.collectAsStateWithLifecycle()
            val showResetConfigDialog by viewModel.showResetConfigDialog.collectAsStateWithLifecycle()
            val showNotifSettingsDialog by viewModel.showNotifSettingsDialog.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()

            var activeLanguage by remember { mutableStateOf(resolveAppLanguage()) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, settings.quickCaptureNotificationEnabled) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        activeLanguage = resolveAppLanguage()
                        if (settings.quickCaptureNotificationEnabled) {
                            if (QuickCaptureNotifier.canPostShortcut(this@MainActivity)) {
                                QuickCaptureNotifier.showShortcut(this@MainActivity)
                            } else {
                                QuickCaptureNotifier.hideShortcut(this@MainActivity)
                                viewModel.setQuickCaptureNotificationEnabled(false)
                            }
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            ClipVaultTheme(themeMode = settings.themeMode) {
                HomeScreen(
                    clips = clips,
                    totalCount = totalCount,
                    pendingCount = pendingCount,
                    pendingApprovalCount = pendingApprovalCount,
                    permanentErrorCount = permanentErrorCount,
                    syncConfigState = syncConfigState,
                    settings = settings,
                    activeLanguage = activeLanguage,
                    selectedCategory = selectedCategory,
                    searchQuery = searchQuery,
                    showSettingsSheet = showSettingsSheet,
                    pendingDeleteClipId = pendingDeleteClipId,
                    fullTextContent = fullTextContent,
                    showResetConfigDialog = showResetConfigDialog,
                    showNotifSettingsDialog = showNotifSettingsDialog,
                    thumbnailCache = app.thumbnailCache,
                    onSearchQueryChange = viewModel::setSearchQuery,
                    onSelectCategory = viewModel::selectCategory,
                    onPasteFromClipboard = {
                        val snapshot = CaptureCoordinator.snapshotClipboardOnMain(this@MainActivity)
                        scope.launch {
                            val result = CaptureCoordinator.captureSnapshot(
                                context = applicationContext,
                                snapshot = snapshot,
                                repository = app.clipRepository
                            )
                            CaptureCoordinator.triggerSyncIfEligible(
                                context = applicationContext,
                                result = result,
                                wifiOnly = settings.wifiOnlySync
                            )
                            Toast.makeText(
                                this@MainActivity,
                                CaptureCoordinator.formatMessage(this@MainActivity, result),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onSyncNow = {
                        if (syncConfigState is SyncConfigState.Ready) {
                            SyncScheduler.enqueueOneTimeSync(
                                context = applicationContext,
                                wifiOnly = settings.wifiOnlySync,
                                replaceExisting = true
                            )
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.msg_sync_queued),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.msg_sync_not_configured),
                                Toast.LENGTH_SHORT
                            ).show()
                            viewModel.setShowSettingsSheet(true)
                        }
                    },
                    onTogglePin = viewModel::togglePin,
                    onRequestDeleteClip = viewModel::requestDeleteClip,
                    onConfirmDeleteClip = viewModel::confirmDeleteClip,
                    onDismissDeleteClip = viewModel::dismissDeleteClip,
                    onApproveImageSync = { id ->
                        viewModel.approveClipForSync(id)
                        SyncScheduler.enqueueOneTimeSync(
                            context = applicationContext,
                            wifiOnly = settings.wifiOnlySync,
                            replaceExisting = false
                        )
                    },
                    onRetryFailedSync = {
                        viewModel.retryFailedSync()
                        SyncScheduler.enqueueOneTimeSync(
                            context = applicationContext,
                            wifiOnly = settings.wifiOnlySync,
                            replaceExisting = true
                        )
                    },
                    onOpenFullText = viewModel::openFullText,
                    onCloseFullText = viewModel::closeFullText,
                    onLoadFullText = viewModel::loadFullText,
                    onOpenSettings = { viewModel.setShowSettingsSheet(true) },
                    onDismissSettings = { viewModel.setShowSettingsSheet(false) },
                    onRequestResetConfig = { viewModel.setShowResetConfigDialog(true) },
                    onConfirmResetConfig = viewModel::confirmResetCorruptedConfig,
                    onDismissResetConfig = { viewModel.setShowResetConfigDialog(false) },
                    onOpenNotifSystemSettings = {
                        viewModel.setShowNotifSettingsDialog(false)
                        openNotificationSettings()
                    },
                    onDismissNotifSettingsDialog = { viewModel.setShowNotifSettingsDialog(false) },
                    onThemeChange = viewModel::setThemeMode,
                    onLanguageChange = { lang ->
                        activeLanguage = lang
                        val locales = if (lang.tag.isEmpty()) {
                            LocaleListCompat.getEmptyLocaleList()
                        } else {
                            LocaleListCompat.forLanguageTags(lang.tag)
                        }
                        AppCompatDelegate.setApplicationLocales(locales)
                    },
                    onToggleQuickCaptureNotification = { enabled ->
                        if (enabled) {
                            if (QuickCaptureNotifier.canPostShortcut(this@MainActivity)) {
                                QuickCaptureNotifier.showShortcut(this@MainActivity)
                                viewModel.setQuickCaptureNotificationEnabled(true)
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !QuickCaptureNotifier.hasNotificationPermission(this@MainActivity)
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.setShowNotifSettingsDialog(true)
                            }
                        } else {
                            QuickCaptureNotifier.hideShortcut(this@MainActivity)
                            viewModel.setQuickCaptureNotificationEnabled(false)
                        }
                    },
                    onToggleAutoSyncUnattributedText = viewModel::setAutoSyncUnattributedText,
                    onToggleRequireApprovalImages = viewModel::setRequireApprovalForUnattributedImages,
                    onToggleWifiOnlySync = { wifiOnly ->
                        viewModel.setWifiOnlySync(wifiOnly)
                        SyncScheduler.ensurePeriodicSync(applicationContext, wifiOnly)
                    },
                    onToggleFilterSensitive = viewModel::setFilterSensitivePatterns,
                    onSaveSyncConfig = viewModel::saveSyncConfig,
                    onClearSyncConfig = viewModel::clearSyncConfig,
                    onAddExcludedPackage = viewModel::addExcludedPackage,
                    onRemoveExcludedPackage = viewModel::removeExcludedPackage,
                    onResetExcludedPackages = viewModel::resetExcludedPackagesToDefault
                )
            }
        }
    }

    private fun shouldShowRequestPermissionRationaleCompat(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        runCatching { startActivity(intent) }.onFailure { runCatching { startActivity(fallback) } }
    }

    companion object {
        fun resolveAppLanguage(
            locales: LocaleListCompat = AppCompatDelegate.getApplicationLocales()
        ): AppLanguage {
            val tag = locales[0]?.language?.lowercase()
            return when (tag) {
                "ar" -> AppLanguage.ARABIC
                "en" -> AppLanguage.ENGLISH
                else -> AppLanguage.SYSTEM
            }
        }
    }
}
