lpackage com.rizz.app.service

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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var clipboardManager: ClipboardManager
    private lateinit var bubbleView: View
    private lateinit var overlayCardView: View
    private lateinit var paramsBubble: WindowManager.LayoutParams
    private lateinit var paramsCard: WindowManager.LayoutParams

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val aiRepository = AiRepository()
    private lateinit var speechManager: SpeechManager
    private var isExpanded = false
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
            Toast.makeText(
                this,
                "Copied text detected",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        selectedVoice = VoicePreferences.getSavedVoice(this)
        val savedLang = VoicePreferences.getSavedLanguage(this)
        selectedLangIndex = SupportedLanguages.ALL.indexOfFirst { it.name == savedLang.name }.coerceAtLeast(0)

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
            clipboardManager.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
        } catch (_: Exception) {
            ""
        }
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
            .setContentText("Tap your Melting Heart orb anytime for replies, translation & voice.")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .build()
        startForeground(101, notification)
    }

    private fun overlayLayoutType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun syncPersistedPrefsToUi() {
        selectedVoice = VoicePreferences.getSavedVoice(this)
        speechManager.setVoice(selectedVoice)

        val savedLang = VoicePreferences.getSavedLanguage(this)
        selectedLangIndex = SupportedLanguages.ALL.indexOfFirst { it.name == savedLang.name }.coerceAtLeast(0)

        voicePillView?.text = "🎙️ ${selectedVoice.displayName}"
        speakBtnView?.text = "🔊 ${selectedVoice.displayName}"
        val currentLang = SupportedLanguages.ALL[selectedLangIndex]
        langCycleBtnView?.text = "🌍 Target Language: ${currentLang.flag} ${currentLang.name} (Tap to switch)"
    }

    private fun setupBubbleView() {
        val orb = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(8, 8, 8, 8)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0A0A0E"))
                setStroke(4, Color.parseColor("#E5B85C"))
            }
        }

        val sizePx = (62 * resources.displayMetrics.density).toInt()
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
                setColor(Color.parseColor("#F5111116"))
                setStroke(2, Color.parseColor("#E5B85C"))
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
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        lateinit var speakBtn: Button
        val voicePill = TextView(this).apply {
            text = "🎙️ ${selectedVoice.displayName}"
            setTextColor(Color.parseColor("#0A0A0E"))
            textSize = 11.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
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
                speakBtn.text = "🔊 ${selectedVoice.displayName}"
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
            setPadding(20, 4, 8, 4)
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
            text = "Copy any chat text, tap Rizz, or translate both input & reply."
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
                outputText.text = "Reading the room..."
                serviceScope.launch {
                    val res = aiRepository.generateRizz(
                        listOf(ChatMessage(text = "They said: \"$query\"", isUser = true)),
                        RizzMood.AUTO
                    )
                    outputText.text = res.getOrElse { it.message ?: "Error" }
                }
            }
        }

        val translateBtn = makeActionButton("🌍 Translate", "#23232E", "#FFFFFF") {
            val query = inputBox.text.toString().trim()
            val reply = outputText.text.toString().trim()
            val targetLang = SupportedLanguages.ALL[selectedLangIndex]
            val hasReply = reply.isNotEmpty() && !reply.startsWith("Copy any") && !reply.startsWith("Reading the room") && !reply.startsWith("Translating")

            if (query.isNotEmpty() && hasReply) {
                outputText.text = "Translating both sides to ${targetLang.name}..."
                serviceScope.launch {
                    val res = aiRepository.translateBothSides(query, reply, targetLang)
                    if (res.isSuccess) {
                        val pair = res.getOrThrow()
                        inputBox.setText(pair.translatedInput)
                        outputText.text = pair.translatedOutput
                    } else {
                        outputText.text = res.exceptionOrNull()?.message ?: "Translation error"
                    }
                }
            } else if (query.isNotEmpty()) {
                outputText.text = "Translating to ${targetLang.name}..."
                serviceScope.launch {
                    val res = aiRepository.translateText(query, targetLang)
                    outputText.text = res.getOrElse { it.message ?: "Error" }
                }
            }
        }

        speakBtn = makeActionButton("🔊 ${selectedVoice.displayName}", "#23232E", "#FFFFFF") {
            val target = if (outputText.text.startsWith("Copy any")) inputBox.text.toString() else outputText.text.toString()
            val currentVoice = VoicePreferences.getSavedVoice(this)
            selectedVoice = currentVoice
            Toast.makeText(this, "Speaking with ${currentVoice.displayName}...", Toast.LENGTH_SHORT).show()
            speechManager.speak(target, currentVoice)
        }
        speakBtnView = speakBtn

        val copyBtn = makeActionButton("📋 Copy", "#23232E", "#E5B85C") {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("Rizz Reply", outputText.text.toString()))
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
        }

        overlayCardView = container
    }

    private fun toggleOverlayCard() {
        if (isExpanded) {
            windowManager.removeView(overlayCardView)
            isExpanded = false
        } else {
            syncPersistedPrefsToUi()
            val copied = readLatestClipText()
            if (copied.isNotBlank()) {
                lastDetectedClip = copied
                inputBoxView?.setText(copied)
            }

            windowManager.addView(overlayCardView, paramsCard)
            isExpanded = true
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            clipboardManager.removePrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
        serviceScope.cancel()
        speechManager.shutdown()
        if (::bubbleView.isInitialized) windowManager.removeView(bubbleView)
        if (isExpanded && ::overlayCardView.isInitialized) windowManager.removeView(overlayCardView)
    }
}
