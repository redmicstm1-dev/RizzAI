lpackage com.rizz.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.rizz.app.R
import com.rizz.app.data.AiRepository
import com.rizz.app.data.ChatMessage
import com.rizz.app.data.RizzLanguage
import com.rizz.app.data.RizzMood
import com.rizz.app.data.RizzVoice
import com.rizz.app.data.SupportedLanguages
import com.rizz.app.data.VoicePreferences
import com.rizz.app.service.SpeechManager
import com.rizz.app.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RizzMainScreen(
    incomingSharedText: String?,
    onClearSharedText: () -> Unit,
    onToggleFloatingBubble: () -> Unit,
    isBubbleRunning: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiRepository = remember { AiRepository() }
    val speechManager = remember(context) { SpeechManager(context, aiRepository) }
    val listState = rememberLazyListState()

    var selectedMood by remember { mutableStateOf(RizzMood.AUTO) }
    var selectedVoice by remember { mutableStateOf(VoicePreferences.getSavedVoice(context)) }
    var selectedLanguage by remember { mutableStateOf(VoicePreferences.getSavedLanguage(context)) }
    var inputText by remember { mutableStateOf("") }
    var lastIncomingText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }
    var langSearchQuery by remember { mutableStateOf("") }

    val messages = remember {
        mutableStateListOf(
            ChatMessage(
                id = WELCOME_MESSAGE_ID,
                text = "Talk to me. Paste what they texted, switch between 33 languages, or let Flare & Glow voice your next move.",
                isUser = false
            )
        )
    }

    LaunchedEffect(selectedVoice) {
        speechManager.setVoice(selectedVoice)
    }

    LaunchedEffect(incomingSharedText) {
        if (!incomingSharedText.isNullOrBlank()) {
            val shared = incomingSharedText.trim()
            inputText = shared
            lastIncomingText = shared
            onClearSharedText()
        }
    }

    // Keep voice & language synced if changed from FloatingBubbleService while app was backgrounded
    DisposableEffect(context) {
        val lifecycleOwner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                selectedVoice = VoicePreferences.getSavedVoice(context)
                selectedLanguage = VoicePreferences.getSavedLanguage(context)
                speechManager.setVoice(selectedVoice)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            speechManager.shutdown()
        }
    }

    fun speakText(text: String, messageId: String? = null, voice: RizzVoice = selectedVoice) {
        if (text.isBlank()) return
        if (isSpeaking && speakingMessageId == messageId) {
            speechManager.stop()
            isSpeaking = false
            speakingMessageId = null
            return
        }
        speakingMessageId = messageId
        speechManager.speak(text, voice) { active ->
            isSpeaking = active
            if (!active) {
                speakingMessageId = null
            }
        }
    }

    fun sendMessage(promptOverride: String? = null, customPromptText: String? = null) {
        val raw = (promptOverride ?: inputText).trim()
        if (raw.isEmpty() || isLoading) return

        if (promptOverride == null) {
            lastIncomingText = raw
        }
        val displayMsg = (customPromptText ?: raw).trim()
        val userMsg = ChatMessage(text = displayMsg, isUser = true)
        messages.add(userMsg)
        if (promptOverride == null) inputText = ""
        isLoading = true

        val historyForAi = messages
            .filter { it.id != WELCOME_MESSAGE_ID }
            .mapIndexed { idx, msg ->
                if (idx == messages.count { it.id != WELCOME_MESSAGE_ID } - 1 && promptOverride != null) {
                    msg.copy(text = raw)
                } else {
                    msg
                }
            }

        scope.launch {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
            val result = aiRepository.generateRizz(historyForAi, selectedMood)
            isLoading = false
            val reply = result.getOrElse { it.message ?: "Signal dropped—try again in a second." }
            messages.add(ChatMessage(text = reply, isUser = false))
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    fun translateConversationOrInput(targetLang: RizzLanguage = selectedLanguage) {
        if (isLoading) return
        val lastAiMsgIndex = messages.indexOfLast { !it.isUser && it.id != WELCOME_MESSAGE_ID }
        val sourceInput = inputText.trim()
            .ifEmpty { lastIncomingText.trim() }
            .ifEmpty { messages.lastOrNull { it.isUser && it.id != WELCOME_MESSAGE_ID }?.text.orEmpty() }

        if (sourceInput.isNotEmpty() && lastAiMsgIndex >= 0) {
            val currentReply = messages[lastAiMsgIndex].text
            isLoading = true
            scope.launch {
                val dual = aiRepository.translateBothSides(sourceInput, currentReply, targetLang)
                isLoading = false
                if (dual.isSuccess) {
                    val pair = dual.getOrThrow()
                    messages.add(
                        ChatMessage(
                            text = pair.translatedInput,
                            isUser = true,
                            tag = "Input • ${targetLang.flag} ${targetLang.name}"
                        )
                    )
                    messages.add(
                        ChatMessage(
                            text = pair.translatedOutput,
                            isUser = false,
                            tag = "Reply • ${targetLang.flag} ${targetLang.name}"
                        )
                    )
                    inputText = ""
                    listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
                } else {
                    Toast.makeText(
                        context,
                        dual.exceptionOrNull()?.message ?: "Translation failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return
        }

        val targetText = if (inputText.isNotBlank()) {
            inputText.trim()
        } else {
            messages.lastOrNull { !it.isUser && it.id != WELCOME_MESSAGE_ID }?.text.orEmpty()
        }
        if (targetText.isBlank()) {
            Toast.makeText(context, "Paste or send a message to translate", Toast.LENGTH_SHORT).show()
            return
        }

        if (inputText.isNotBlank()) {
            lastIncomingText = targetText
            inputText = ""
        }

        isLoading = true
        scope.launch {
            val result = aiRepository.translateText(targetText, targetLang)
            isLoading = false
            messages.add(
                ChatMessage(
                    text = result.getOrElse { it.message ?: "Couldn't translate right now." },
                    isUser = false,
                    tag = "${targetLang.flag} ${targetLang.name}"
                )
            )
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    if (showLanguageDialog) {
        val filtered = SupportedLanguages.ALL.filter {
            it.name.contains(langSearchQuery, ignoreCase = true)
        }
        AlertDialog(
            onDismissRequest = {
                showLanguageDialog = false
                langSearchQuery = ""
            },
            containerColor = SurfaceDark,
            title = {
                Column {
                    Text("Translate To Language", color = LuxuryGold, fontWeight = FontWeight.Bold)
                    Text(
                        "Current: ${selectedLanguage.flag} ${selectedLanguage.name} • Translates input & reply",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = langSearchQuery,
                        onValueChange = { langSearchQuery = it },
                        placeholder = { Text("Search Pidgin, French, Korean...", color = TextMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LuxuryGold,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(modifier = Modifier.height(300.dp)) {
                        items(filtered, key = { it.name }) { lang ->
                            val isCurrent = lang == selectedLanguage
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) CardElevated else Color.Transparent)
                                    .clickable {
                                        selectedLanguage = lang
                                        VoicePreferences.saveLanguage(context, lang)
                                        showLanguageDialog = false
                                        langSearchQuery = ""
                                        translateConversationOrInput(lang)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(lang.flag, fontSize = 18.sp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    lang.name,
                                    color = if (isCurrent) LuxuryGold else TextPrimary,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 15.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = LuxuryGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLanguageDialog = false
                        langSearchQuery = ""
                    }
                ) {
                    Text("Close", color = LuxuryGold)
                }
            }
        )
    }

    if (showVoiceDialog) {
        AlertDialog(
            onDismissRequest = { showVoiceDialog = false },
            containerColor = SurfaceDark,
            title = {
                Text("Voice Profile (Locked)", color = LuxuryGold, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RizzVoice.entries.forEach { voice ->
                        val active = voice == selectedVoice
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) CardElevated else ObsidianBg)
                                .border(
                                    1.dp,
                                    if (active) LuxuryGold else Color(0xFF282834),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    selectedVoice = voice
                                    speechManager.setVoice(voice)
                                    showVoiceDialog = false
                                    speakText(
                                        text = "Hey, this is ${voice.displayName}. Locked in and ready.",
                                        messageId = "voice_preview_${voice.name}",
                                        voice = voice
                                    )
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.RecordVoiceOver,
                                contentDescription = null,
                                tint = if (active) LuxuryGold else TextMuted
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(voice.displayName, color = TextPrimary, fontWeight = FontWeight.Bold)
                                Text(voice.subtitle, color = TextMuted, fontSize = 12.sp)
                            }
                            if (active) {
                                Icon(Icons.Default.CheckCircle, null, tint = LuxuryGold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVoiceDialog = false }) {
                    Text("Done", color = LuxuryGold)
                }
            }
        )
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = "Melting Heart Logo",
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "RIZZ",
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 2.sp,
                            color = TextPrimary,
                            fontSize = 20.sp
                        )
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { showVoiceDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.GraphicEq,
                            contentDescription = "Voice",
                            tint = LuxuryGold,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(selectedVoice.displayName, color = TextPrimary, fontSize = 12.sp)
                    }

                    FilledTonalButton(
                        onClick = onToggleFloatingBubble,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isBubbleRunning) LuxuryGold else CardElevated,
                            contentColor = if (isBubbleRunning) ObsidianBg else LuxuryGold
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Icon(
                            Icons.Default.Favorite,
                            contentDescription = "Floating Bubble",
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isBubbleRunning) "Orb On" else "Float",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RizzMood.entries.forEach { mood ->
                    val selected = mood == selectedMood
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (selected) LuxuryGold else SurfaceDark)
                            .border(
                                1.dp,
                                if (selected) LuxuryGold else Color(0xFF282834),
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { selectedMood = mood }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${mood.emoji} ${mood.label}",
                            color = if (selected) ObsidianBg else TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubbleCard(
                        message = msg,
                        voiceName = selectedVoice.displayName,
                        isCurrentlySpeaking = isSpeaking && speakingMessageId == msg.id,
                        onSpeak = { speakText(msg.text, msg.id, selectedVoice) },
                        onCopy = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("Rizz", msg.text))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                if (isLoading) {
                    item {
                        Text(
                            "Reading the room...",
                            color = LuxuryGold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                        if (clip.isNotBlank()) {
                            inputText = clip
                            lastIncomingText = clip
                        } else {
                            Toast.makeText(context, "Clipboard empty", Toast.LENGTH_SHORT).show()
                        }
                    },
                    label = { Text("Paste", fontSize = 12.sp, color = TextPrimary) },
                    leadingIcon = {
                        Icon(Icons.Default.ContentPaste, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )

                AssistChip(
                    onClick = {
                        if (inputText.isNotBlank() && !isLoading) {
                            val incoming = inputText.trim()
                            lastIncomingText = incoming
                            inputText = ""
                            sendMessage(
                                promptOverride = "They sent me this: \"$incoming\". Decode their vibe and give me one killer reply.",
                                customPromptText = incoming
                            )
                        } else if (inputText.isBlank()) {
                            Toast.makeText(context, "Paste or type their message first", Toast.LENGTH_SHORT).show()
                        }
                    },
                    label = { Text("Decode & Reply", fontSize = 12.sp, color = TextPrimary) },
                    leadingIcon = {
                        Icon(Icons.Default.AutoAwesome, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )

                AssistChip(
                    onClick = { showLanguageDialog = true },
                    label = {
                        Text(
                            "Translate (${selectedLanguage.flag} ${selectedLanguage.name})",
                            fontSize = 12.sp,
                            color = LuxuryGold
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Translate, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )

                AssistChip(
                    onClick = {
                        if (isSpeaking) {
                            speechManager.stop()
                            isSpeaking = false
                            speakingMessageId = null
                        } else {
                            val fallbackMsg = messages.lastOrNull { !it.isUser && it.id != WELCOME_MESSAGE_ID }
                            val target = inputText.trim().ifEmpty { fallbackMsg?.text.orEmpty() }
                            val msgId = if (inputText.isNotBlank()) "input_preview" else fallbackMsg?.id
                            if (target.isNotEmpty()) {
                                speakText(target, msgId, selectedVoice)
                            } else {
                                Toast.makeText(context, "Type or generate a reply to read", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    label = {
                        Text(
                            if (isSpeaking) "Stop Audio" else "Read (${selectedVoice.displayName})",
                            fontSize = 12.sp,
                            color = TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            null,
                            tint = LuxuryGold,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            "Paste their text, ask for game, or translate...",
                            color = TextMuted,
                            fontSize = 13.5.sp
                        )
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LuxuryGold,
                        unfocusedBorderColor = Color(0xFF2B2B38),
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = LuxuryGold
                    )
                )
                Spacer(Modifier.width(10.dp))
                val canSend = inputText.isNotBlank() && !isLoading
                IconButton(
                    onClick = { sendMessage() },
                    enabled = canSend,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (canSend) LuxuryGold else LuxuryGold.copy(alpha = 0.4f))
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = ObsidianBg
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleCard(
    message: ChatMessage,
    voiceName: String,
    isCurrentlySpeaking: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit
) {
    val align = if (message.isUser) Alignment.End else Alignment.Start
    val bgColor = if (message.isUser) CardElevated else SurfaceDark
    val borderColor = if (message.isUser) Color(0xFF323242) else LuxuryGold.copy(alpha = 0.35f)
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (message.isUser) 18.dp else 4.dp,
        bottomEnd = if (message.isUser) 4.dp else 18.dp
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(bubbleShape)
                .background(bgColor)
                .border(1.dp, borderColor, bubbleShape)
                .padding(14.dp)
        ) {
            Column {
                if (message.tag != null) {
                    Text(
                        text = message.tag.uppercase(),
                        color = LuxuryGold,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    text = message.text,
                    color = TextPrimary,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isCurrentlySpeaking) "Stop" else voiceName,
                        color = if (isCurrentlySpeaking) LuxuryGold else TextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clickable { onSpeak() }
                            .padding(end = 4.dp)
                    )
                    Icon(
                        imageVector = if (isCurrentlySpeaking) {
                            Icons.Default.Stop
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = if (isCurrentlySpeaking) {
                            "Stop audio"
                        } else {
                            "Read Aloud with $voiceName"
                        },
                        tint = LuxuryGold,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onSpeak() }
                    )
                    Spacer(Modifier.width(14.dp))
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "Copy",
                        tint = TextMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onCopy() }
                    )
                }
            }
        }
    }
}

private const val WELCOME_MESSAGE_ID = "welcome"

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}