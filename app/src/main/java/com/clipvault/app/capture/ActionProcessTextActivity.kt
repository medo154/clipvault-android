package com.clipvault.app.capture

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.clipvault.app.ClipVaultApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class ActionProcessTextActivity : AppCompatActivity() {

    private val started = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        if (!started.compareAndSet(false, true)) return

        val selectedText = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        val sourceApp = CaptureCoordinator.resolveVerifiedSourceApp(this)
        val app = application as ClipVaultApp

        lifecycleScope.launch {
            try {
                val result = app.clipRepository.saveText(
                    rawText = selectedText,
                    sourceApp = sourceApp
                )
                val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
                CaptureCoordinator.triggerSyncIfEligible(applicationContext, result, wifiOnly)
                Toast.makeText(
                    this@ActionProcessTextActivity,
                    CaptureCoordinator.formatMessage(this@ActionProcessTextActivity, result),
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            }
        }
    }
}
