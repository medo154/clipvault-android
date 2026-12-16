package com.clipvault.app.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipItemType
import com.clipvault.app.data.local.ClipSummaryProjection
import com.clipvault.app.data.local.SyncStatus
import com.clipvault.app.data.preferences.AppLanguage
import com.clipvault.app.data.preferences.ThemeMode
import com.clipvault.app.data.preferences.UserSettings
import com.clipvault.app.security.SyncConfigState
import com.clipvault.app.ui.theme.ClipVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deleteRequiresConfirmationBeforeDeletingClip() {
        var pendingDeleteId by mutableStateOf<Long?>(null)
        var confirmedDelete = false
        val sampleClip = ClipSummaryProjection(
            id = 42L,
            type = ClipItemType.TEXT,
            category = ClipCategory.NOTE,
            textPreview = "Sample note to delete",
            textLength = 21,
            imageLocalPath = null,
            sourceApp = null,
            createdAt = 1_700_000_000_000L,
            syncStatus = SyncStatus.PENDING,
            syncError = null,
            syncedAt = null,
            driveUrl = null,
            isPinned = false,
            requiresUserConfirmBeforeSync = true
        )

        composeRule.setContent {
            ClipVaultTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                HomeScreen(
                    clips = listOf(sampleClip),
                    totalCount = 1,
                    pendingCount = 0,
                    pendingApprovalCount = 1,
                    permanentErrorCount = 0,
                    syncConfigState = SyncConfigState.Unconfigured,
                    settings = UserSettings(themeMode = ThemeMode.DARK),
                    activeLanguage = AppLanguage.ENGLISH,
                    selectedCategory = null,
                    searchQuery = "",
                    showSettingsSheet = false,
                    pendingDeleteClipId = pendingDeleteId,
                    fullTextContent = null,
                    showResetConfigDialog = false,
                    showNotifSettingsDialog = false,
                    thumbnailCache = null,
                    onSearchQueryChange = {},
                    onSelectCategory = {},
                    onPasteFromClipboard = {},
                    onSyncNow = {},
                    onTogglePin = { _, _ -> },
                    onRequestDeleteClip = { pendingDeleteId = it },
                    onConfirmDeleteClip = {
                        confirmedDelete = true
                        pendingDeleteId = null
                    },
                    onDismissDeleteClip = { pendingDeleteId = null },
                    onApproveImageSync = {},
                    onRetryFailedSync = {},
                    onOpenFullText = {},
                    onCloseFullText = {},
                    onLoadFullText = { null },
                    onOpenSettings = {},
                    onDismissSettings = {},
                    onRequestResetConfig = {},
                    onConfirmResetConfig = {},
                    onDismissResetConfig = {},
                    onOpenNotifSystemSettings = {},
                    onDismissNotifSettingsDialog = {},
                    onThemeChange = {},
                    onLanguageChange = {},
                    onToggleQuickCaptureNotification = {},
                    onToggleAutoSyncUnattributedText = {},
                    onToggleRequireApprovalImages = {}
                )
            }
        }

        composeRule.onNodeWithText("Needs approval: 1", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Delete").performClick()
        assertEquals(42L, pendingDeleteId)
        assertTrue(!confirmedDelete)

        composeRule.onNodeWithText("Delete clip?").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()
        assertTrue(confirmedDelete)
    }

    @Test
    @Config(qualifiers = "ar")
    fun arabicRtlDarkModeLargeFontSettingsSheetScrollsWithoutClipping() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(density = 2.5f, fontScale = 1.5f)
            ) {
                ClipVaultTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                    HomeScreen(
                        clips = emptyList(),
                        totalCount = 0,
                        pendingCount = 0,
                        pendingApprovalCount = 0,
                        permanentErrorCount = 0,
                        syncConfigState = SyncConfigState.Unconfigured,
                        settings = UserSettings(themeMode = ThemeMode.DARK),
                        activeLanguage = AppLanguage.ARABIC,
                        selectedCategory = null,
                        searchQuery = "",
                        showSettingsSheet = true,
                        pendingDeleteClipId = null,
                        fullTextContent = null,
                        showResetConfigDialog = false,
                        showNotifSettingsDialog = false,
                        thumbnailCache = null,
                        onSearchQueryChange = {},
                        onSelectCategory = {},
                        onPasteFromClipboard = {},
                        onSyncNow = {},
                        onTogglePin = { _, _ -> },
                        onRequestDeleteClip = {},
                        onConfirmDeleteClip = {},
                        onDismissDeleteClip = {},
                        onApproveImageSync = {},
                        onRetryFailedSync = {},
                        onOpenFullText = {},
                        onCloseFullText = {},
                        onLoadFullText = { null },
                        onOpenSettings = {},
                        onDismissSettings = {},
                        onRequestResetConfig = {},
                        onConfirmResetConfig = {},
                        onDismissResetConfig = {},
                        onOpenNotifSystemSettings = {},
                        onDismissNotifSettingsDialog = {},
                        onThemeChange = {},
                        onLanguageChange = {},
                        onToggleQuickCaptureNotification = {},
                        onToggleAutoSyncUnattributedText = {},
                        onToggleRequireApprovalImages = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("العربية").performScrollTo().assertIsDisplayed()
    }
}
