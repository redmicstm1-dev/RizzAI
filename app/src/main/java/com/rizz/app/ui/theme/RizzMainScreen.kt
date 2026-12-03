package com.rizz.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rizz.app.data.AiRepository
import com.rizz.app.data.ChatMessage
import com.rizz.app.data.RizzMood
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
    val speechManager = remember { SpeechManager(context) }
    val listState = rememberLazyListState()

    var selectedMood by remember { mutableStateOf(RizzMood.AUTO) }
    var inputText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var selectedTargetLang by remember { mutableStateOf("Nigerian Pidgin") }
    var showTranslateMenu by remember { mutableStateOf(false) }

    val messages = remember {
        mutableStateListOf(
            ChatMessage(
                text = "Talk to me. Paste what they texted, tell me the vibe, or let me translate and read the room for you.",
                isUser = false
            )
        )
    }

    // Handle text highlighted from WhatsApp / Instagram / Tinder via Android selection toolbar
    LaunchedEffect(incomingSharedText) {
        if (!incomingSharedText.isNullOrBlank()) {
            inputText = incomingSharedText
            onClearSharedText()
        }
    }

    DisposableEffect(Unit) {
        onDispose { speechManager.shutdown() }
    }

    fun sendMessage(promptOverride: String? = null, customPromptText: String? = null) {
        val raw = (promptOverride ?: inputText).trim()
        if (raw.isEmpty() || isLoading) return

        val displayMsg = customPromptText ?: raw
        messages.add(ChatMessage(text = displayMsg, isUser = true))
        if (promptOverride == null) inputText = ""
        isLoading = true

        scope.launch {
            listState.animateScrollToItem(messages.size - 1)
            val result = aiRepository.generateRizz(messages.toList(), selectedMood)
            isLoading = false
            val reply = result.getOrElse { "Signal dropped—try again in a second." }
            messages.add(ChatMessage(text = reply, isUser = false))
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun translateCurrentInput() {
        val raw = inputText.trim()
        if (raw.isEmpty() || isLoading) return
        messages.add(ChatMessage(text = "Translate to $selectedTargetLang:\n\"$raw\"", isUser = true))
        inputText = ""
        isLoading = true

        scope.launch {
            val result = aiRepository.translateText(raw, selectedTargetLang)
            isLoading = false
            messages.add(
                ChatMessage(
                    text = result.getOrElse { "Couldn't translate right now." },
                    isUser = false,
                    tag = selectedTargetLang
                )
            )
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(LuxuryGold)
                        )
                        Spacer(Modifier.width(10.dp))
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
                    // Floating Bubble Trigger Button
                    FilledTonalButton(
                        onClick = onToggleFloatingBubble,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isBubbleRunning) LuxuryGold else CardElevated,
                            contentColor = if (isBubbleRunning) ObsidianBg else LuxuryGold
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(
                            Icons.Default.BubbleChart,
                            contentDescription = "Floating Bubble",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isBubbleRunning) "Bubble On" else "Float Bubble",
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
        ) {
            // Adaptive Mood / Vibe Selector Strip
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

            // Conversation Feed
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
                        onSpeak = { speechManager.speak(msg.text) },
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

            // Quick Utility Strip: Paste Clipboard, Reply Copilot, Translate, Read Aloud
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
                        val clip = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (clip.isNotBlank()) {
                            inputText = clip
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
                        if (inputText.isNotBlank()) {
                            sendMessage(
                                promptOverride = "They sent me this: \"${inputText.trim()}\". Decode their vibe and give me 3 killer replies.",
                                customPromptText = "Reply to: \"${inputText.trim()}\""
                            )
                            inputText = ""
                        }
                    },
                    label = { Text("Decode & Reply", fontSize = 12.sp, color = TextPrimary) },
                    leadingIcon = {
                        Icon(Icons.Default.AutoAwesome, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )

                Box {
                    AssistChip(
                        onClick = {
                            if (inputText.isNotBlank()) translateCurrentInput() else showTranslateMenu = true
                        },
                        label = { Text("Translate ($selectedTargetLang)", fontSize = 12.sp, color = TextPrimary) },
                        leadingIcon = {
                            Icon(Icons.Default.Translate, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                        },
                        colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                    )
                    DropdownMenu(
                        expanded = showTranslateMenu,
                        onDismissRequest = { showTranslateMenu = false }
                    ) {
                        listOf(
                            "Nigerian Pidgin",
                            "English",
                            "French",
                            "Spanish",
                            "Yoruba",
                            "Igbo",
                            "Hausa",
                            "Portuguese",
                            "Arabic"
                        ).forEach { lang ->
                            DropdownMenuItem(
                                text = { Text(lang) },
                                onClick = {
                                    selectedTargetLang = lang
                                    showTranslateMenu = false
                                    if (inputText.isNotBlank()) translateCurrentInput()
                                }
                            )
                        }
                    }
                }

                AssistChip(
                    onClick = {
                        if (inputText.isNotBlank()) speechManager.speak(inputText)
                    },
                    label = { Text("Read Input", fontSize = 12.sp, color = TextPrimary) },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = LuxuryGold, modifier = Modifier.size(15.dp))
                    },
                    colors = AssistChipDefaults.assistChipColors(containerColor = SurfaceDark)
                )
            }

            // Bottom Input Bar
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
                IconButton(
                    onClick = { sendMessage() },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(LuxuryGold)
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
    onSpeak: () -> Unit,
    onCopy: () -> Unit
) {
    val align = if (message.isUser) Alignment.End else Alignment.Start
    val bgColor = if (message.isUser) CardElevated else SurfaceDark
    val borderColor = if (message.isUser) Color(0xFF323242) else LuxuryGold.copy(alpha = 0.35f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (message.isUser) 18.dp else 4.dp,
                        bottomEnd = if (message.isUser) 4.dp else 18.dp
                    )
                )
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(18.dp))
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
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Read Aloud",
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