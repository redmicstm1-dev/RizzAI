package com.rizz.app

import android.content.Intent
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
import com.rizz.app.service.FloatingBubbleService
import com.rizz.app.ui.RizzMainScreen
import com.rizz.app.ui.theme.RizzTheme

class MainActivity : ComponentActivity() {

    private var sharedSelectionText by mutableStateOf<String?>(null)
    private var isBubbleRunning by mutableStateOf(false)

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            startFloatingBubble()
        } else {
            Toast.makeText(this, "Overlay permission is needed for the floating bubble", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_PROCESS_TEXT) {
            val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            if (!selected.isNullOrBlank()) {
                sharedSelectionText = selected
            }
        }
    }

    private fun toggleFloatingBubble() {
        if (isBubbleRunning) {
            stopService(Intent(this, FloatingBubbleService::class.java))
            isBubbleRunning = false
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        } else {
            startFloatingBubble()
        }
    }

    private fun startFloatingBubble() {
        val serviceIntent = Intent(this, FloatingBubbleService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        isBubbleRunning = true
    }
}
