package com.clipvault.app.capture

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.R
import com.clipvault.app.data.repository.CaptureResult
import com.clipvault.app.domain.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class ShareReceiverActivity : AppCompatActivity() {

    private val started = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!started.compareAndSet(false, true)) return

        val app = application as ClipVaultApp
        val sourceApp = CaptureCoordinator.resolveVerifiedSourceApp(this)
        val incomingIntent = intent

        lifecycleScope.launch {
            try {
                val message = when (incomingIntent?.action) {
                    Intent.ACTION_SEND -> handleSingleSend(app, incomingIntent, sourceApp)
                    Intent.ACTION_SEND_MULTIPLE -> handleMultipleSend(app, incomingIntent, sourceApp)
                    else -> getString(R.string.msg_empty)
                }
                Toast.makeText(this@ShareReceiverActivity, message, Toast.LENGTH_SHORT).show()
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            }
        }
    }

    private suspend fun handleSingleSend(
        app: ClipVaultApp,
        intent: Intent,
        sourceApp: String?
    ): String {
        val type = intent.type.orEmpty()
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val streamUri = intent.getParcelableExtraCompat<Uri>(Intent.EXTRA_STREAM)

        val combinedText = listOfNotNull(sharedSubject, sharedText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n")

        val isImageIntent = streamUri != null && (
            type.startsWith("image/", ignoreCase = true) ||
                runCatching { contentResolver.getType(streamUri)?.startsWith("image/", ignoreCase = true) == true }
                    .getOrDefault(false)
            )

        if (isImageIntent && streamUri != null) {
            val compressed = ImageCompressor.compressUriToStagedWebp(this, streamUri)
            if (compressed == null) {
                if (combinedText.isNotBlank()) {
                    val textResult = app.clipRepository.saveText(
                        rawText = combinedText,
                        sourceApp = sourceApp
                    )
                    val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
                    CaptureCoordinator.triggerSyncIfEligible(applicationContext, textResult, wifiOnly)
                    return if (textResult is CaptureResult.Saved) {
                        getString(R.string.msg_image_failed_saved_text)
                    } else {
                        "${getString(R.string.msg_image_failed)} • ${CaptureCoordinator.formatMessage(this, textResult)}"
                    }
                }
                return getString(R.string.msg_image_failed)
            }

            return try {
                val result = app.clipRepository.saveImage(
                    stagedWebpFile = compressed.stagedFile,
                    imageSha256 = compressed.sha256,
                    caption = combinedText.takeIf { it.isNotBlank() },
                    sourceApp = sourceApp
                )
                val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
                CaptureCoordinator.triggerSyncIfEligible(applicationContext, result, wifiOnly)
                CaptureCoordinator.formatMessage(this, result)
            } catch (t: Throwable) {
                compressed.stagedFile.delete()
                throw t
            }
        }

        val result = app.clipRepository.saveText(
            rawText = combinedText,
            sourceApp = sourceApp
        )
        val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
        CaptureCoordinator.triggerSyncIfEligible(applicationContext, result, wifiOnly)
        return CaptureCoordinator.formatMessage(this, result)
    }

    private suspend fun handleMultipleSend(
        app: ClipVaultApp,
        intent: Intent,
        sourceApp: String?
    ): String {
        val rawUris = intent.getParcelableArrayListExtraCompat<Uri>(Intent.EXTRA_STREAM)
            .orEmpty()
            .filterNotNull()
        if (rawUris.isEmpty()) return getString(R.string.msg_empty)

        val imageUris = rawUris.filter { uri ->
            intent.type?.startsWith("image/", ignoreCase = true) == true ||
                runCatching { contentResolver.getType(uri)?.startsWith("image/", ignoreCase = true) == true }
                    .getOrDefault(false)
        }
        if (imageUris.isEmpty()) return getString(R.string.msg_image_failed)

        val truncated = imageUris.size > MAX_BATCH_URIS
        val batch = imageUris.take(MAX_BATCH_URIS)

        var savedCount = 0
        var duplicateCount = 0
        var blockedCount = 0
        var failedCount = 0

        for (uri in batch) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val compressed = ImageCompressor.compressUriToStagedWebp(this, uri)
            if (compressed == null) {
                failedCount++
                continue
            }
            var ownershipTransferred = false
            try {
                val result = app.clipRepository.saveImage(
                    stagedWebpFile = compressed.stagedFile,
                    imageSha256 = compressed.sha256,
                    sourceApp = sourceApp
                )
                ownershipTransferred = true
                when (result) {
                    is CaptureResult.Saved -> savedCount++
                    CaptureResult.SkippedDuplicate -> duplicateCount++
                    is CaptureResult.BlockedSensitive -> blockedCount++
                    CaptureResult.Empty, CaptureResult.ImageProcessingFailed, is CaptureResult.TooLarge -> failedCount++
                }
            } finally {
                if (!ownershipTransferred) {
                    compressed.stagedFile.delete()
                }
            }
        }

        if (savedCount > 0) {
            val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
            com.clipvault.app.sync.SyncScheduler.enqueueOneTimeSync(applicationContext, wifiOnly)
        }

        val base = getString(
            R.string.msg_batch_summary,
            savedCount,
            duplicateCount,
            blockedCount,
            failedCount
        )
        return if (truncated) {
            base + getString(R.string.msg_batch_truncated, MAX_BATCH_URIS)
        } else {
            base
        }
    }

    @Suppress("DEPRECATION")
    private inline fun <reified T : Parcelable> Intent.getParcelableExtraCompat(name: String): T? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(name, T::class.java)
        } else {
            getParcelableExtra(name)
        }

    @Suppress("DEPRECATION")
    private inline fun <reified T : Parcelable> Intent.getParcelableArrayListExtraCompat(name: String): ArrayList<T>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(name, T::class.java)
        } else {
            getParcelableArrayListExtra(name)
        }

    companion object {
        const val MAX_BATCH_URIS = 10
    }
}
