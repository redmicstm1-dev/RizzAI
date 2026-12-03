package com.rizz.app

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.rizz.app.service.FloatingBubbleService
import com.rizz.app.ui.RizzMainScreen
import com.rizz.app.ui.theme.RizzTheme

class MainActivity : ComponentActivity() {

    private var sharedSelectionText by mutableStateOf<String?>(null)
    private var isBubbleRunning by mutableStateOf(false)
    private var hasAskedNotificationPermission = false

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (hasOverlayPermission()) {
            ensureNotificationPermissionAndStartBubble()
        } else {
            Toast.makeText(
                this,
                "Overlay permission is needed for the floating bubble",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Notification permission keeps the floating wingman visible in your shade",
                Toast.LENGTH_SHORT
            ).show()
        }
        startFloatingBubble()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isBubbleRunning = isFloatingServiceRunning()
        handleIncomingIntent(intent)

        setContent {
            RizzTheme {
                RizzMainScreen(
                    incomingSharedText = sharedSelectionText,
                    onClearSharedText = { sharedSelectionText = null },
                    onToggleFloatingBubble = { toggleFloatingBubble() },
                    isBubbleRunning = isBubbleRunning
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isBubbleRunning = isFloatingServiceRunning()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (!selected.isNullOrBlank()) {
                    sharedSelectionText = selected
                }
            }

            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!shared.isNullOrBlank()) {
                        sharedSelectionText = shared
                    }
                }
            }
        }
    }

    private fun toggleFloatingBubble() {
        if (isBubbleRunning) {
            stopService(Intent(this, FloatingBubbleService::class.java))
            isBubbleRunning = false
            return
        }

        if (!hasOverlayPermission()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        } else {
            ensureNotificationPermissionAndStartBubble()
        }
    }

    private fun ensureNotificationPermissionAndStartBubble() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasAskedNotificationPermission &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            hasAskedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startFloatingBubble()
    }

    private fun hasOverlayPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun startFloatingBubble() {
        if (!hasOverlayPermission()) {
            Toast.makeText(this, "Overlay permission is required", Toast.LENGTH_SHORT).show()
            return
        }

        val serviceIntent = Intent(this, FloatingBubbleService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            isBubbleRunning = true
        } catch (e: Exception) {
            isBubbleRunning = false
            Toast.makeText(
                this,
                "Could not start floating orb: ${e.message ?: "Unknown error"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun isFloatingServiceRunning(): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return try {
            manager.getRunningServices(Int.MAX_VALUE).any {
                it.service.className == FloatingBubbleService::class.java.name
            }
        } catch (_: Exception) {
            false
        }
    }
}