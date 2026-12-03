package com.rizz.app.service

import android.annotation.SuppressLint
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
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.rizz.app.R
import com.rizz.app.data.AiRepository
import com.rizz.app.data.ChatMessage
import com.rizz.app.data.RizzMood
import com.rizz.app.data.RizzVoice
import com.rizz.app.data.SupportedLanguages
import com.rizz.app.data.VoicePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var clipboardManager: ClipboardManager
    private lateinit var bubbleView: View
    private lateinit var overlayCardView: View
    private lateinit var paramsBubble: WindowManager.LayoutParams
    private lateinit var paramsCard: WindowManager.LayoutParams

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val aiRepository = AiRepository()
    private lateinit var speechManager: SpeechManager

    private var activeAiJob: Job? = null
    private var isExpanded = false
    private var isSpeaking = false
    private var selectedLangIndex = 0
    private var selectedVoice = RizzVoice.FLARE
    private var lastDetectedClip: String = ""

    private var voicePillView: TextView? = null
    private var speakBtnView: Button? = null
    private var langCycleBtnView: TextView? = null
    private var inputBoxView: EditText? = null
    private var outputTextView: TextView? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val copied = readLatestClipText()
        if (copied.isNotBlank() && copied != lastDetectedClip) {
            lastDetectedClip = copied
            inputBoxView?.setText(copied)
            Toast.makeText(this, "Copied text detected", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission missing; stopping FloatingBubbleService.")
            stopSelf()
            return
        }

        selectedVoice = VoicePreferences.getSavedVoice(this)
        val savedLang = VoicePreferences.getSavedLanguage(this)
        selectedLangIndex = SupportedLanguages.ALL
            .indexOfFirst { it.name == savedLang.name }
            .coerceAtLeast(0)

        startForegroundNotification()

        speechManager = SpeechManager(this, aiRepository).apply {
            setVoice(selectedVoice)
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        lastDetectedClip = readLatestClipText()
        clipboardManager.addPrimaryClipChangedListener(clipListener)

        setupBubbleView()
        setupOverlayCard()
    }

    private fun readLatestClipText(): String {
        return try {
            clipboardManager.primaryClip
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                .orEmpty()
                .trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun startForegroundNotification() {
        val channelId = "rizz_bubble_channel"
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Rizz Floating Wingman",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setContentTitle("Rizz is active")
            .setContentText("Tap your Melting Heart orb anytime for replies, translation & voice.")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()

        startForeground(101, notification)
    }

    private fun overlayLayoutType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun syncPersistedPrefsToUi() {
        selectedVoice = VoicePreferences.getSavedVoice(this)
        speechManager.setVoice(selectedVoice)

        val savedLang = VoicePreferences.getSavedLanguage(this)
        selectedLangIndex = SupportedLanguages.ALL
            .indexOfFirst { it.name == savedLang.name }
            .coerceAtLeast(0)

        voicePillView?.text = "🎙️ ${selectedVoice.displayName}"
        updateSpeakButtonUi()
        val currentLang = SupportedLanguages.ALL[selectedLangIndex]
        langCycleBtnView?.text = "🌍 Target Language: ${currentLang.flag} ${currentLang.name} (Tap to switch)"
    }

    private fun updateSpeakButtonUi() {
        speakBtnView?.text = if (isSpeaking) {
            "⏹ Stop"
        } else {
            "🔊 ${selectedVoice.displayName}"
        }
    }

    private fun isPlaceholderOrStatus(text: String): Boolean {
        return text.isBlank() ||
            text == DEFAULT_PROMPT_HINT ||
            text.startsWith("Reading the room") ||
            text.startsWith("Translating")
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBubbleView() {
        val dp = resources.displayMetrics.density
        val sizePx = (62 * dp).toInt()
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        val orb = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = (8 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0A0A0E"))
                setStroke((2 * dp).toInt(), Color.parseColor("#E5B85C"))
            }
        }

        paramsBubble = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * dp).toInt()
            y = (160 * dp).toInt()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        val tapSlop = 12 * dp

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
                    val maxX = (screenWidth - sizePx).coerceAtLeast(0)
                    val maxY = (screenHeight - sizePx).coerceAtLeast(0)
                    paramsBubble.x = (initialX + (event.rawX - initialTouchX).toInt()).coerceIn(0, maxX)
                    paramsBubble.y = (initialY + (event.rawY - initialTouchY).toInt()).coerceIn(0, maxY)
                    try {
                        windowManager.updateViewLayout(orb, paramsBubble)
                    } catch (_: Exception) {
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.rawX - initialTouchX)
                    val dy = abs(event.rawY - initialTouchY)
                    if (dx < tapSlop && dy < tapSlop) {
                        toggleOverlayCard()
                    }
                    true
                }

                else -> false
            }
        }

        bubbleView = orb
        try {
            windowManager.addView(bubbleView, paramsBubble)
        } catch (e: Exception) {
            Log.e(TAG, "Failed adding bubble view", e)
            stopSelf()
        }
    }

    private fun setupOverlayCard() {
        val dp = resources.displayMetrics.density
        val container = object : LinearLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    if (isExpanded) {
                        toggleOverlayCard()
                        return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(Color.parseColor("#F5111116"))
                setStroke((1.5f * dp).toInt(), Color.parseColor("#E5B85C"))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "RIZZ WINGMAN"
            setTextColor(Color.parseColor("#E5B85C"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val voicePill = TextView(this).apply {
            text = "🎙️ ${selectedVoice.displayName}"
            setTextColor(Color.parseColor("#0A0A0E"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 12 * dp
                setColor(Color.parseColor("#E5B85C"))
            }
            setOnClickListener {
                val voices = RizzVoice.entries
                selectedVoice = voices[(voices.indexOf(selectedVoice) + 1) % voices.size]
                speechManager.setVoice(selectedVoice)
                text = "🎙️ ${selectedVoice.displayName}"
                updateSpeakButtonUi()
                Toast.makeText(
                    this@FloatingBubbleService,
                    "Locked Voice: ${selectedVoice.displayName} (${selectedVoice.subtitle})",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        voicePillView = voicePill

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding((12 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener { toggleOverlayCard() }
        }

        header.addView(title)
        header.addView(voicePill)
        header.addView(closeBtn)

        val inputBox = EditText(this).apply {
            hint = "Paste or copy any message..."
            setHintTextColor(Color.parseColor("#7A7A8C"))
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 4
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * dp).toInt() }
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp
                setColor(Color.parseColor("#1C1C24"))
            }
        }
        inputBoxView = inputBox

        val outputScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (170 * dp).toInt()
            ).apply { topMargin = (10 * dp).toInt() }
        }
        val outputText = TextView(this).apply {
            text = DEFAULT_PROMPT_HINT
            setTextColor(Color.parseColor("#EAEAF0"))
            textSize = 13.5f
            setLineSpacing(6f, 1.1f)
        }
        outputTextView = outputText
        outputScroll.addView(outputText)

        val langCycleBtn = TextView(this).apply {
            val currentLang = SupportedLanguages.ALL[selectedLangIndex]
            text = "🌍 Target Language: ${currentLang.flag} ${currentLang.name} (Tap to switch)"
            setTextColor(Color.parseColor("#E5B85C"))
            textSize = 12f
            setPadding(0, (8 * dp).toInt(), 0, (4 * dp).toInt())
            setOnClickListener {
                selectedLangIndex = (selectedLangIndex + 1) % SupportedLanguages.ALL.size
                val nextLang = SupportedLanguages.ALL[selectedLangIndex]
                VoicePreferences.saveLanguage(this@FloatingBubbleService, nextLang)
                text = "🌍 Target Language: ${nextLang.flag} ${nextLang.name} (Tap to switch)"
            }
        }
        langCycleBtnView = langCycleBtn

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * dp).toInt() }
        }

        fun makeActionButton(
            label: String,
            bgHex: String,
            textHex: String,
            isLast: Boolean = false,
            onClick: () -> Unit
        ): Button {
            return Button(this).apply {
                text = label
                textSize = 11.5f
                isAllCaps = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
                setTextColor(Color.parseColor(textHex))
                background = GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setColor(Color.parseColor(bgHex))
                }
                layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 1f).apply {
                    if (!isLast) marginEnd = (6 * dp).toInt()
                }
                setOnClickListener { onClick() }
            }
        }

        val rizzBtn = makeActionButton("🔥 Rizz", "#E5B85C", "#0B0B0E") {
            val query = inputBox.text.toString().trim()
            if (query.isEmpty()) {
                Toast.makeText(this, "Paste or type a message first", Toast.LENGTH_SHORT).show()
                return@makeActionButton
            }
            activeAiJob?.cancel()
            outputText.text = "Reading the room..."
            activeAiJob = serviceScope.launch {
                val res = aiRepository.generateRizz(
                    listOf(ChatMessage(text = "They said: \"$query\"", isUser = true)),
                    RizzMood.AUTO
                )
                outputText.text = res.getOrElse { it.message ?: "Error generating reply" }
            }
        }

        val translateBtn = makeActionButton("🌍 Translate", "#23232E", "#FFFFFF") {
            val query = inputBox.text.toString().trim()
            val reply = outputText.text.toString().trim()
            val targetLang = SupportedLanguages.ALL[selectedLangIndex]
            val hasReply = !isPlaceholderOrStatus(reply)

            if (query.isEmpty() && !hasReply) {
                Toast.makeText(this, "Nothing to translate yet", Toast.LENGTH_SHORT).show()
                return@makeActionButton
            }

            activeAiJob?.cancel()
            if (query.isNotEmpty() && hasReply) {
                outputText.text = "Translating both sides to ${targetLang.name}..."
                activeAiJob = serviceScope.launch {
                    val res = aiRepository.translateBothSides(query, reply, targetLang)
                    if (res.isSuccess) {
                        val pair = res.getOrThrow()
                        inputBox.setText(pair.translatedInput)
                        outputText.text = pair.translatedOutput
                    } else {
                        outputText.text = res.exceptionOrNull()?.message ?: "Translation error"
                    }
                }
            } else {
                val sourceText = if (query.isNotEmpty()) query else reply
                outputText.text = "Translating to ${targetLang.name}..."
                activeAiJob = serviceScope.launch {
                    val res = aiRepository.translateText(sourceText, targetLang)
                    outputText.text = res.getOrElse { it.message ?: "Translation error" }
                }
            }
        }

        val speakBtn = makeActionButton("🔊 ${selectedVoice.displayName}", "#23232E", "#FFFFFF") {
            if (isSpeaking) {
                speechManager.stop()
                return@makeActionButton
            }

            val outputCandidate = outputText.text.toString().trim()
            val target = if (!isPlaceholderOrStatus(outputCandidate)) {
                outputCandidate
            } else {
                inputBox.text.toString().trim()
            }

            if (target.isEmpty()) {
                Toast.makeText(this, "Nothing to speak yet", Toast.LENGTH_SHORT).show()
                return@makeActionButton
            }

            val currentVoice = VoicePreferences.getSavedVoice(this)
            selectedVoice = currentVoice
            voicePillView?.text = "🎙️ ${currentVoice.displayName}"

            speechManager.speak(target, currentVoice) { speaking ->
                isSpeaking = speaking
                updateSpeakButtonUi()
            }
        }
        speakBtnView = speakBtn

        val copyBtn = makeActionButton("📋 Copy", "#23232E", "#E5B85C", isLast = true) {
            val reply = outputText.text.toString().trim()
            if (isPlaceholderOrStatus(reply)) {
                Toast.makeText(this, "No reply to copy yet", Toast.LENGTH_SHORT).show()
                return@makeActionButton
            }
            // Prevent our own clipListener from overwriting inputBox with the copied reply
            lastDetectedClip = reply
            clipboardManager.setPrimaryClip(ClipData.newPlainText("Rizz Reply", reply))
            Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }

        btnRow.addView(rizzBtn)
        btnRow.addView(translateBtn)
        btnRow.addView(speakBtn)
        btnRow.addView(copyBtn)

        container.addView(header)
        container.addView(inputBox)
        container.addView(outputScroll)
        container.addView(langCycleBtn)
        container.addView(btnRow)

        paramsCard = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        overlayCardView = container
    }

    private fun toggleOverlayCard() {
        if (isExpanded) {
            removeViewSafely(overlayCardView)
            isExpanded = false
        } else {
            syncPersistedPrefsToUi()
            val copied = readLatestClipText()
            if (copied.isNotBlank() &&
                (copied != lastDetectedClip || inputBoxView?.text.isNullOrBlank())
            ) {
                lastDetectedClip = copied
                inputBoxView?.setText(copied)
            }

            try {
                windowManager.addView(overlayCardView, paramsCard)
                isExpanded = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed adding overlay card", e)
            }
        }
    }

    private fun removeViewSafely(view: View) {
        try {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            if (::clipboardManager.isInitialized) {
                clipboardManager.removePrimaryClipChangedListener(clipListener)
            }
        } catch (_: Exception) {
        }
        activeAiJob?.cancel()
        serviceScope.cancel()
        if (::speechManager.isInitialized) {
            speechManager.shutdown()
        }
        if (::bubbleView.isInitialized) {
            removeViewSafely(bubbleView)
        }
        if (isExpanded && ::overlayCardView.isInitialized) {
            removeViewSafely(overlayCardView)
        }
    }

    private companion object {
        const val TAG = "FloatingBubbleService"
        const val DEFAULT_PROMPT_HINT = "Copy any chat text, tap Rizz, or translate both input & reply."
    }
}