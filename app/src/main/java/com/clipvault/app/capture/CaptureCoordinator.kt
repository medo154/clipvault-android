package com.clipvault.app.capture

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import com.clipvault.app.R
import com.clipvault.app.data.repository.CaptureResult
import com.clipvault.app.data.repository.ClipRepository
import com.clipvault.app.domain.ImageCompressor

data class ClipboardSnapshot(
    val isSensitive: Boolean,
    val imageUri: Uri?,
    val text: String?
)

object CaptureCoordinator {

    /**
     * Reads primaryClip synchronously on the Main thread while the caller Activity holds window focus.
     */
    fun snapshotClipboardOnMain(context: Context): ClipboardSnapshot? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        if (!clipboard.hasPrimaryClip()) return null
        val clip: ClipData = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null

        val description = clip.description
        val isSensitive = isDescriptionSensitive(description)
        val item = clip.getItemAt(0)
        val uri = item.uri
        val imageUri = if (uri != null && isImageClip(context, description, uri)) uri else null
        val text = item.coerceToText(context)?.toString()

        return ClipboardSnapshot(
            isSensitive = isSensitive,
            imageUri = imageUri,
            text = text
        )
    }

    suspend fun captureSnapshot(
        context: Context,
        snapshot: ClipboardSnapshot?,
        repository: ClipRepository
    ): CaptureResult {
        if (snapshot == null) return CaptureResult.Empty

        if (snapshot.imageUri != null) {
            val compressed = ImageCompressor.compressUriToStagedWebp(context, snapshot.imageUri)
                ?: return CaptureResult.ImageProcessingFailed
            return try {
                repository.saveImage(
                    stagedWebpFile = compressed.stagedFile,
                    imageSha256 = compressed.sha256,
                    caption = snapshot.text,
                    sourceApp = null,
                    isSystemSensitive = snapshot.isSensitive
                )
            } catch (t: Throwable) {
                compressed.stagedFile.delete()
                throw t
            }
        }

        return repository.saveText(
            rawText = snapshot.text.orEmpty(),
            sourceApp = null,
            isSystemSensitive = snapshot.isSensitive
        )
    }

    suspend fun captureFromClipboard(
        context: Context,
        repository: ClipRepository
    ): CaptureResult {
        val snapshot = snapshotClipboardOnMain(context)
        return captureSnapshot(context, snapshot, repository)
    }

    fun triggerSyncIfEligible(
        context: Context,
        result: CaptureResult,
        wifiOnly: Boolean
    ) {
        if (result is CaptureResult.Saved) {
            com.clipvault.app.sync.SyncScheduler.enqueueOneTimeSync(
                context = context.applicationContext,
                wifiOnly = wifiOnly,
                replaceExisting = false
            )
        }
    }

    /**
     * Only trusts OS-verified caller attribution (callingPackage / API 34+ launchedFromPackage).
     * Intent.EXTRA_REFERRER is intentionally ignored because third parties can spoof it.
     */
    fun resolveVerifiedSourceApp(activity: Activity): String? {
        activity.callingPackage?.takeIf { it.isNotBlank() }?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.launchedFromPackage?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    fun isDescriptionSensitive(description: ClipDescription?): Boolean {
        if (description == null) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        } else {
            false
        }
    }

    private fun isImageClip(context: Context, description: ClipDescription?, uri: Uri): Boolean {
        if (description != null) {
            for (i in 0 until description.mimeTypeCount) {
                if (description.getMimeType(i).startsWith("image/", ignoreCase = true)) {
                    return true
                }
            }
        }
        val resolvedType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return resolvedType?.startsWith("image/", ignoreCase = true) == true
    }

    fun formatMessage(context: Context, result: CaptureResult): String = when (result) {
        is CaptureResult.Saved -> context.getString(R.string.msg_saved)
        CaptureResult.SkippedDuplicate -> context.getString(R.string.msg_duplicate)
        CaptureResult.Empty -> context.getString(R.string.msg_empty)
        CaptureResult.ImageProcessingFailed -> context.getString(R.string.msg_image_failed)
        is CaptureResult.BlockedSensitive -> context.getString(R.string.msg_blocked_sensitive)
        is CaptureResult.TooLarge -> context.getString(
            R.string.clip_too_large_error,
            result.maxBytes / 1024
        )
    }
}
