package com.clipvault.app.capture

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transparent single-shot activity that acquires window focus so Android 10-16 grants
 * clipboard read access, captures the clip synchronously on Main, drops window touchability,
 * persists off-thread, and dismisses deterministically.
 */
class QuickCaptureActivity : AppCompatActivity() {

    private var captured = false
    private var focusWatchdogJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val keyguard = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isKeyguardLocked == true) {
            finish()
            return
        }

        startPreFocusWatchdog()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun startPreFocusWatchdog() {
        focusWatchdogJob?.cancel()
        focusWatchdogJob = lifecycleScope.launch {
            delay(PRE_FOCUS_TIMEOUT_MS)
            if (!captured && !isFinishing && !isDestroyed) {
                Toast.makeText(
                    this@QuickCaptureActivity,
                    getString(R.string.msg_capture_cancelled),
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!captured && !isFinishing) {
            focusWatchdogJob?.cancel()
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!captured && !isFinishing) {
            focusWatchdogJob?.cancel()
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!captured && !isFinishing) {
            focusWatchdogJob?.cancel()
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || captured) return
        captured = true
        focusWatchdogJob?.cancel()

        val snapshot = CaptureCoordinator.snapshotClipboardOnMain(this)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )

        val app = application as ClipVaultApp
        lifecycleScope.launch {
            try {
                val result = CaptureCoordinator.captureSnapshot(
                    context = applicationContext,
                    snapshot = snapshot,
                    repository = app.clipRepository
                )
                val wifiOnly = app.userPreferences.settingsFlow.firstOrNull()?.wifiOnlySync ?: true
                CaptureCoordinator.triggerSyncIfEligible(applicationContext, result, wifiOnly)
                Toast.makeText(
                    this@QuickCaptureActivity,
                    CaptureCoordinator.formatMessage(this@QuickCaptureActivity, result),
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

    companion object {
        internal const val PRE_FOCUS_TIMEOUT_MS = 1_500L
    }
}
