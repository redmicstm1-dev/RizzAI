package com.rizz.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.rizz.app.data.AiRepository
import com.rizz.app.data.ChatMessage
import com.rizz.app.data.RizzMood
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: View
    private lateinit var overlayCardView: View
    private lateinit var paramsBubble: WindowManager.LayoutParams
    private lateinit var paramsCard: WindowManager.LayoutParams

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val aiRepository = AiRepository()
    private lateinit var speechManager: SpeechManager
    private var isExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        speechManager = SpeechManager(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        setupBubbleView()
        setupOverlayCard()
    }

    private fun startForegroundNotification() {
        val channelId = "rizz_bubble_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Rizz Floating Wingman",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Rizz is active")
            .setContentText("Tap your floating orb anytime for replies, translation & voice.")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        startForeground(101, notification)
    }

    private fun overlayLayoutType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun setupBubbleView() {
        val orb = TextView(this).apply {
            text = "R"
            textSize = 20f
            setTextColor(Color.parseColor("#0B0B0E"))
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E5B85C")) // Warm Luxury Gold
                setStroke(4, Color.parseColor("#18181F"))
            }
        }

        val sizePx = (58 * resources.displayMetrics.density).toInt()
        paramsBubble = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 320
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = paramsBubble.x
                    initialY = paramsBubble.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    paramsBubble.x = initialX + (event.rawX - initialTouchX).toInt()
                    paramsBubble.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(orb, paramsBubble)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = kotlin.math.abs(event.rawX - initialTouchX)
                    val dy = kotlin.math.abs(event.rawY - initialTouchY)
                    if (dx < 12 && dy < 12) toggleOverlayCard()
                    true
                }
                else -> false
            }
        }

        bubbleView = orb
        windowManager.addView(bubbleView, paramsBubble)
    }

    private fun setupOverlayCard() {
        val dp = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(Color.parseColor("#F2111116"))
                setStroke(2, Color.parseColor("#E5B85C"))
            }
        }

        // Header Row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "RIZZ WINGMAN"
            setTextColor(Color.parseColor("#E5B85C"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(16, 4, 8, 4)
            setOnClickListener { toggleOverlayCard() }
        }
        header.addView(title)
        header.addView(closeBtn)

        // Input Box (Auto-fills from Clipboard)
        val inputBox = EditText(this).apply {
            hint = "Paste or edit copied message..."
            setHintTextColor(Color.parseColor("#7A7A8C"))
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 4
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp
                setColor(Color.parseColor("#1C1C24"))
            }
        }

        // Result Display
        val outputScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (170 * dp).toInt()
            ).apply { topMargin = (10 * dp).toInt() }
        }
        val outputText = TextView(this).apply {
            text = "Copy any chat text, tap Rizz, and own the conversation."
            setTextColor(Color.parseColor("#EAEAF0"))
            textSize = 13.5f
            setLineSpacing(6f, 1.1f)
        }
        outputScroll.addView(outputText)

        // Action Buttons Row
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * dp).toInt() }
        }

        fun makeActionButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                textSize = 11.5f
                isAllCaps = false
                setTextColor(Color.parseColor(textHex))
                background = GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setColor(Color.parseColor(bgHex))
                }
                layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 1f).apply {
                    marginEnd = (6 * dp).toInt()
                }
                setOnClickListener { onClick() }
            }
        }

        val rizzBtn = makeActionButton("🔥 Rizz", "#E5B85C", "#0B0B0E") {
            val query = inputBox.text.toString().trim()
            if (query.isNotEmpty()) {
                outputText.text = "Cooking..."
                serviceScope.launch {
                    val res = aiRepository.generateRizz(
                        listOf(ChatMessage(text = "They said: \"$query\" — give me 3 killer replies.", isUser = true)),
                        RizzMood.AUTO
                    )
                    outputText.text = res.getOrElse { it.message ?: "Error" }
                }
            }
        }

        val translateBtn = makeActionButton("🌍 Pidgin/EN", "#23232E", "#FFFFFF") {
            val query = inputBox.text.toString().trim()
            if (query.isNotEmpty()) {
                outputText.text = "Translating..."
                serviceScope.launch {
                    val res = aiRepository.translateText(query, "Natural English & Nigerian Pidgin")
                    outputText.text = res.getOrElse { it.message ?: "Error" }
                }
            }
        }

        val speakBtn = makeActionButton("🔊 Read", "#23232E", "#FFFFFF") {
            val target = if (outputText.text.startsWith("Copy any")) inputBox.text.toString() else outputText.text.toString()
            speechManager.speak(target)
        }

        val copyBtn = makeActionButton("📋 Copy", "#23232E", "#E5B85C") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Rizz Reply", outputText.text.toString()))
            Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }

        btnRow.addView(rizzBtn)
        btnRow.addView(translateBtn)
        btnRow.addView(speakBtn)
        btnRow.addView(copyBtn)

        container.addView(header)
        container.addView(inputBox)
        container.addView(outputScroll)
        container.addView(btnRow)

        container.tag = inputBox

        paramsCard = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        overlayCardView = container
    }

    private fun toggleOverlayCard() {
        if (isExpanded) {
            windowManager.removeView(overlayCardView)
            isExpanded = false
        } else {
            // Auto-pull latest copied text from Android Clipboard
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val copied = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            (overlayCardView.tag as? EditText)?.setText(copied)

            windowManager.addView(overlayCardView, paramsCard)
            isExpanded = true
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        speechManager.shutdown()
        if (::bubbleView.isInitialized) windowManager.removeView(bubbleView)
        if (isExpanded && ::overlayCardView.isInitialized) windowManager.removeView(overlayCardView)
    }
}