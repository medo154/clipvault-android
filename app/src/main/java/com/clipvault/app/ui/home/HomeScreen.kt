package com.clipvault.app.ui.home

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PersistableBundle
import android.text.BidiFormatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipvault.app.R
import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipItemType
import com.clipvault.app.data.local.ClipSummaryProjection
import com.clipvault.app.data.local.SyncStatus
import com.clipvault.app.data.preferences.AppLanguage
import com.clipvault.app.data.preferences.ThemeMode
import com.clipvault.app.data.preferences.UserSettings
import com.clipvault.app.domain.ImageCompressor
import com.clipvault.app.domain.PrivacyCheckResult
import com.clipvault.app.domain.PrivacyFilter
import com.clipvault.app.security.SaveConfigResult
import com.clipvault.app.security.SyncConfigState
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    clips: List<ClipSummaryProjection>,
    totalCount: Int,
    pendingCount: Int,
    pendingApprovalCount: Int,
    permanentErrorCount: Int,
    syncConfigState: SyncConfigState,
    settings: UserSettings,
    activeLanguage: AppLanguage,
    selectedCategory: ClipCategory?,
    searchQuery: String,
    showSettingsSheet: Boolean,
    pendingDeleteClipId: Long?,
    fullTextContent: String?,
    showResetConfigDialog: Boolean,
    showNotifSettingsDialog: Boolean,
    thumbnailCache: ThumbnailCache?,
    onSearchQueryChange: (String) -> Unit,
    onSelectCategory: (ClipCategory?) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onSyncNow: () -> Unit,
    onTogglePin: (Long, Boolean) -> Unit,
    onRequestDeleteClip: (Long) -> Unit,
    onConfirmDeleteClip: () -> Unit,
    onDismissDeleteClip: () -> Unit,
    onApproveImageSync: (Long) -> Unit,
    onRetryFailedSync: () -> Unit,
    onOpenFullText: (Long) -> Unit,
    onCloseFullText: () -> Unit,
    onLoadFullText: suspend (Long) -> String?,
    onOpenSettings: () -> Unit,
    onDismissSettings: () -> Unit,
    onRequestResetConfig: () -> Unit,
    onConfirmResetConfig: () -> Unit,
    onDismissResetConfig: () -> Unit,
    onOpenNotifSystemSettings: () -> Unit,
    onDismissNotifSettingsDialog: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleQuickCaptureNotification: (Boolean) -> Unit,
    onToggleAutoSyncUnattributedText: (Boolean) -> Unit,
    onToggleRequireApprovalImages: (Boolean) -> Unit,
    onToggleWifiOnlySync: (Boolean) -> Unit = {},
    onToggleFilterSensitive: (Boolean) -> Unit = {},
    onSaveSyncConfig: suspend (String, String) -> SaveConfigResult = { _, _ -> SaveConfigResult.Saved },
    onClearSyncConfig: () -> Unit = {},
    onAddExcludedPackage: (String) -> Unit = {},
    onRemoveExcludedPackage: (String) -> Unit = {},
    onResetExcludedPackages: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val currentLocale = configuration.locales[0]
    val bidiFormatter = remember(currentLocale) { BidiFormatter.getInstance(currentLocale) }
    val navBarBottomPadding = with(LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = stringResource(R.string.app_name))
                        val savedSpan = bidiFormatter.unicodeWrap(stringResource(R.string.total_clips, totalCount))
                        val pendingSpan = bidiFormatter.unicodeWrap(stringResource(R.string.pending_sync, pendingCount))
                        val subtitle = buildString {
                            append(savedSpan)
                            append(" • ")
                            append(pendingSpan)
                            if (pendingApprovalCount > 0) {
                                append(" • ")
                                append(
                                    bidiFormatter.unicodeWrap(
                                        stringResource(R.string.needs_approval_count, pendingApprovalCount)
                                    )
                                )
                            }
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSyncNow) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = stringResource(R.string.action_sync_now)
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.action_settings)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPasteFromClipboard,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.action_paste_save)) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (syncConfigState is SyncConfigState.CorruptedNeedsReauth) {
                DiagnosticBanner(
                    message = stringResource(R.string.sync_config_corrupted, syncConfigState.reason),
                    actionLabel = stringResource(R.string.sync_config_reset_action),
                    onAction = onRequestResetConfig
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (permanentErrorCount > 0) {
                DiagnosticBanner(
                    message = pluralStringResource(
                        R.plurals.sync_permanent_error_count,
                        permanentErrorCount,
                        permanentErrorCount
                    ),
                    actionLabel = stringResource(R.string.retry_failed_sync),
                    onAction = onRetryFailedSync
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = stringResource(R.string.action_clear_search)
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            CategoryFilterRow(
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (clips.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.empty_clips_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.empty_clips_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 104.dp + navBarBottomPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(clips, key = { it.id }) { clip ->
                        ClipCard(
                            clip = clip,
                            thumbnailCache = thumbnailCache,
                            onCopy = {
                                scope.launch {
                                    val full = onLoadFullText(clip.id) ?: clip.textPreview.orEmpty()
                                    if (full.isNotEmpty()) {
                                        copyToClipboard(context, full, settings)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.msg_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onTogglePin = { onTogglePin(clip.id, !clip.isPinned) },
                            onDelete = { onRequestDeleteClip(clip.id) },
                            onApproveSync = { onApproveImageSync(clip.id) },
                            onExpandFullText = { onOpenFullText(clip.id) },
                            onFilterBySourceApp = { pkg -> onSearchQueryChange(pkg) }
                        )
                    }
                }
            }
        }
    }

    if (pendingDeleteClipId != null) {
        AlertDialog(
            onDismissRequest = onDismissDeleteClip,
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            text = { Text(stringResource(R.string.delete_confirm_body)) },
            confirmButton = {
                Button(onClick = onConfirmDeleteClip) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteClip) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showResetConfigDialog) {
        AlertDialog(
            onDismissRequest = onDismissResetConfig,
            title = { Text(stringResource(R.string.reset_config_confirm_title)) },
            text = { Text(stringResource(R.string.reset_config_confirm_body)) },
            confirmButton = {
                Button(onClick = onConfirmResetConfig) {
                    Text(stringResource(R.string.sync_config_reset_action))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissResetConfig) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showNotifSettingsDialog) {
        AlertDialog(
            onDismissRequest = onDismissNotifSettingsDialog,
            title = { Text(stringResource(R.string.notif_permission_rationale_title)) },
            text = { Text(stringResource(R.string.notif_permission_rationale_body)) },
            confirmButton = {
                Button(onClick = onOpenNotifSystemSettings) {
                    Text(stringResource(R.string.open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissNotifSettingsDialog) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (fullTextContent != null) {
        val chunks = remember(fullTextContent) {
            fullTextContent.chunked(2048)
        }
        AlertDialog(
            onDismissRequest = onCloseFullText,
            confirmButton = {
                TextButton(onClick = {
                    copyToClipboard(context, fullTextContent, settings)
                    Toast.makeText(context, context.getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
                    onCloseFullText()
                }) {
                    Text(stringResource(R.string.action_copy))
                }
            },
            dismissButton = {
                TextButton(onClick = onCloseFullText) {
                    Text(stringResource(R.string.action_close))
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    items(chunks) { chunk ->
                        Text(
                            text = chunk,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = onDismissSettings) {
            SettingsSheetContent(
                settings = settings,
                syncConfigState = syncConfigState,
                activeLanguage = activeLanguage,
                onThemeChange = onThemeChange,
                onLanguageChange = onLanguageChange,
                onToggleQuickCaptureNotification = onToggleQuickCaptureNotification,
                onToggleAutoSyncUnattributedText = onToggleAutoSyncUnattributedText,
                onToggleRequireApprovalImages = onToggleRequireApprovalImages,
                onToggleWifiOnlySync = onToggleWifiOnlySync,
                onToggleFilterSensitive = onToggleFilterSensitive,
                onSaveSyncConfig = onSaveSyncConfig,
                onClearSyncConfig = onClearSyncConfig,
                onAddExcludedPackage = onAddExcludedPackage,
                onRemoveExcludedPackage = onRemoveExcludedPackage,
                onResetExcludedPackages = onResetExcludedPackages
            )
        }
    }
}

@Composable
private fun DiagnosticBanner(
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterRow(
    selectedCategory: ClipCategory?,
    onSelectCategory: (ClipCategory?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selectedCategory == null,
            onClick = { onSelectCategory(null) },
            label = { Text(stringResource(R.string.category_all)) }
        )
        ClipCategory.entries.forEach { category ->
            FilterChip(
                selected = selectedCategory == category,
                onClick = { onSelectCategory(category) },
                label = { Text(stringResource(categoryLabelRes(category))) }
            )
        }
    }
}

@Composable
private fun ClipCard(
    clip: ClipSummaryProjection,
    thumbnailCache: ThumbnailCache?,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
    onApproveSync: () -> Unit,
    onExpandFullText: () -> Unit,
    onFilterBySourceApp: (String) -> Unit
) {
    val activeLocale = LocalConfiguration.current.locales[0]
    val dateFormatted = remember(clip.createdAt, activeLocale) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, activeLocale)
            .format(Date(clip.createdAt))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (clip.isPinned) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(categoryLabelRes(clip.category)),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = dateFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                SyncStatusBadge(clip.syncStatus)
            }

            if (clip.type == ClipItemType.IMAGE && clip.imageLocalPath != null) {
                Spacer(modifier = Modifier.height(10.dp))
                ClipThumbnail(path = clip.imageLocalPath, thumbnailCache = thumbnailCache)
            }

            if (!clip.textPreview.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = clip.textPreview,
                    style = if (clip.category == ClipCategory.CODE) {
                        MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (clip.textLength > 500) {
                    TextButton(
                        onClick = onExpandFullText,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.action_show_more))
                    }
                }
            }

            if (clip.requiresUserConfirmBeforeSync) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.unattributed_item_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onApproveSync) {
                        Text(stringResource(R.string.action_approve_sync))
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (!clip.sourceApp.isNullOrBlank()) {
                    AssistChip(
                        onClick = { onFilterBySourceApp(clip.sourceApp) },
                        label = {
                            Text(
                                text = clip.sourceApp.substringAfterLast('.'),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row {
                    if (!clip.textPreview.isNullOrBlank()) {
                        IconButton(onClick = onCopy) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.action_copy)
                            )
                        }
                    }
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            imageVector = if (clip.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(
                                if (clip.isPinned) R.string.action_unpin else R.string.action_pin
                            )
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipThumbnail(
    path: String,
    thumbnailCache: ThumbnailCache?
) {
    val bitmap by produceState<Bitmap?>(initialValue = thumbnailCache?.get(path), key1 = path) {
        val cached = thumbnailCache?.get(path)
        if (cached != null) {
            value = cached
        } else {
            val decoded = ImageCompressor.decodeThumbnail(path, maxPx = 420)
            if (decoded != null) {
                thumbnailCache?.put(path, decoded)
            }
            value = decoded
        }
    }
    bitmap?.let { bmp ->
        if (!bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = stringResource(R.string.clip_image_description),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun SyncStatusBadge(status: SyncStatus) {
    val (icon, labelRes, tint) = when (status) {
        SyncStatus.PENDING -> Triple(Icons.Default.CloudQueue, R.string.sync_status_pending, MaterialTheme.colorScheme.onSurfaceVariant)
        SyncStatus.SYNCING -> Triple(Icons.Default.Sync, R.string.sync_status_syncing, MaterialTheme.colorScheme.primary)
        SyncStatus.SYNCED -> Triple(Icons.Default.CheckCircle, R.string.sync_status_synced, MaterialTheme.colorScheme.primary)
        SyncStatus.FAILED -> Triple(Icons.Default.CloudOff, R.string.sync_status_failed, MaterialTheme.colorScheme.tertiary)
        SyncStatus.PERMANENT_ERROR -> Triple(Icons.Default.ErrorOutline, R.string.sync_status_permanent_error, MaterialTheme.colorScheme.error)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = tint)
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSheetContent(
    settings: UserSettings,
    syncConfigState: SyncConfigState,
    activeLanguage: AppLanguage,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleQuickCaptureNotification: (Boolean) -> Unit,
    onToggleAutoSyncUnattributedText: (Boolean) -> Unit,
    onToggleRequireApprovalImages: (Boolean) -> Unit,
    onToggleWifiOnlySync: (Boolean) -> Unit,
    onToggleFilterSensitive: (Boolean) -> Unit,
    onSaveSyncConfig: suspend (String, String) -> SaveConfigResult,
    onClearSyncConfig: () -> Unit,
    onAddExcludedPackage: (String) -> Unit,
    onRemoveExcludedPackage: (String) -> Unit,
    onResetExcludedPackages: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val initialUrl = (syncConfigState as? SyncConfigState.Ready)?.url.orEmpty()
    val initialToken = (syncConfigState as? SyncConfigState.Ready)?.token.orEmpty()
    var scriptUrl by rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    var scriptToken by rememberSaveable(initialToken) { mutableStateOf(initialToken) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var syncConfigError by remember { mutableStateOf<String?>(null) }
    var newPackageInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.action_settings),
            style = MaterialTheme.typography.titleLarge
        )

        // Cloud Sync Configuration (Apps Script Bridge)
        Text(
            text = stringResource(R.string.cloud_sync_section),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = when (syncConfigState) {
                is SyncConfigState.Ready -> stringResource(R.string.sync_status_configured)
                is SyncConfigState.CorruptedNeedsReauth -> stringResource(R.string.sync_config_corrupted, syncConfigState.reason)
                SyncConfigState.Loading, SyncConfigState.Unconfigured -> stringResource(R.string.sync_status_unconfigured)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (syncConfigState is SyncConfigState.Ready) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )

        OutlinedTextField(
            value = scriptUrl,
            onValueChange = {
                scriptUrl = it
                syncConfigError = null
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.apps_script_url_label)) }
        )

        OutlinedTextField(
            value = scriptToken,
            onValueChange = {
                scriptToken = it
                syncConfigError = null
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null
                    )
                }
            },
            label = { Text(stringResource(R.string.apps_script_token_label)) }
        )

        syncConfigError?.let { err ->
            Text(
                text = err,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                scope.launch {
                    when (val res = onSaveSyncConfig(scriptUrl, scriptToken)) {
                        SaveConfigResult.Saved -> {
                            syncConfigError = null
                            Toast.makeText(
                                context,
                                context.getString(R.string.msg_sync_config_saved),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        is SaveConfigResult.InvalidInput -> {
                            syncConfigError = res.reason
                        }
                    }
                }
            }) {
                Text(stringResource(R.string.action_save_sync_config))
            }

            if (syncConfigState is SyncConfigState.Ready) {
                OutlinedButton(onClick = onClearSyncConfig) {
                    Text(stringResource(R.string.action_clear_sync_config))
                }
            }
        }

        HorizontalDivider()

        SettingsSwitchRow(
            label = stringResource(R.string.wifi_only_sync_toggle),
            checked = settings.wifiOnlySync,
            onCheckedChange = onToggleWifiOnlySync
        )

        SettingsSwitchRow(
            label = stringResource(R.string.filter_sensitive_toggle),
            checked = settings.filterSensitivePatterns,
            onCheckedChange = onToggleFilterSensitive
        )

        SettingsSwitchRow(
            label = stringResource(R.string.quick_notif_toggle),
            checked = settings.quickCaptureNotificationEnabled,
            onCheckedChange = onToggleQuickCaptureNotification
        )

        SettingsSwitchRow(
            label = stringResource(R.string.auto_sync_unattributed_text_toggle),
            checked = settings.autoSyncUnattributedText,
            onCheckedChange = onToggleAutoSyncUnattributedText
        )

        SettingsSwitchRow(
            label = stringResource(R.string.require_approval_images_toggle),
            checked = settings.requireApprovalForUnattributedImages,
            onCheckedChange = onToggleRequireApprovalImages
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                text = stringResource(R.string.clipboard_source_disclosure),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }

        HorizontalDivider()

        // Excluded Banking & Password Apps
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.excluded_apps_section),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onResetExcludedPackages) {
                Text(stringResource(R.string.action_reset_defaults))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = newPackageInput,
                onValueChange = { newPackageInput = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.excluded_package_hint)) }
            )
            Button(
                onClick = {
                    val pkg = newPackageInput.trim()
                    if (pkg.isNotEmpty()) {
                        onAddExcludedPackage(pkg)
                        newPackageInput = ""
                    }
                }
            ) {
                Text(stringResource(R.string.action_add_package))
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            settings.excludedPackages.sorted().forEach { pkg ->
                InputChip(
                    selected = false,
                    onClick = { onRemoveExcludedPackage(pkg) },
                    label = { Text(pkg, style = MaterialTheme.typography.labelSmall) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_delete),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                )
            }
        }

        HorizontalDivider()

        Text(text = stringResource(R.string.theme_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ThemeMode.entries.forEach { mode ->
                val labelRes = when (mode) {
                    ThemeMode.SYSTEM -> R.string.theme_system
                    ThemeMode.DARK -> R.string.theme_dark
                    ThemeMode.LIGHT -> R.string.theme_light
                }
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { onThemeChange(mode) },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }

        Text(text = stringResource(R.string.language_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppLanguage.entries.forEach { lang ->
                val labelRes = when (lang) {
                    AppLanguage.SYSTEM -> R.string.language_system
                    AppLanguage.ARABIC -> R.string.language_arabic
                    AppLanguage.ENGLISH -> R.string.language_english
                }
                FilterChip(
                    selected = activeLanguage == lang,
                    onClick = { onLanguageChange(lang) },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun categoryLabelRes(category: ClipCategory): Int = when (category) {
    ClipCategory.LINK -> R.string.category_link
    ClipCategory.CODE -> R.string.category_code
    ClipCategory.PHONE -> R.string.category_phone
    ClipCategory.EMAIL -> R.string.category_email
    ClipCategory.NOTE -> R.string.category_note
    ClipCategory.IMAGE -> R.string.category_image
}

private fun copyToClipboard(context: Context, text: String, settings: UserSettings) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("ClipVault", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val check = PrivacyFilter.checkText(
            text = text,
            sourcePackage = null,
            isSystemSensitive = false,
            settings = settings.copy(filterSensitivePatterns = true)
        )
        if (check is PrivacyCheckResult.Blocked) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    clipboard.setPrimaryClip(clip)
}
