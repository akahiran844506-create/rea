package com.nexora.ai

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Midnight = Color(0xFF080B18)
private val TextPrimary = Color(0xFFF2F4FF)
private val TextSecondary = Color(0xFFA8B0C7)
private val AccentBlue = Color(0xFF4F8CFF)
private val AccentCyan = Color(0xFF3CD7E8)
private val AccentViolet = Color(0xFF9A72FF)
private const val MAX_CONVERSATION_MESSAGES = 40

private enum class MessageAuthor {
    USER,
    ASSISTANT,
}

private data class DemoChatMessage(
    val id: Long,
    val author: MessageAuthor,
    val text: String,
)

@Composable
fun NexoraDemoScreen(modifier: Modifier = Modifier) {
    val messages = remember {
        mutableStateListOf(
            DemoChatMessage(
                id = 0L,
                author = MessageAuthor.ASSISTANT,
                text = "Welcome to NEXORA AI. This is an offline UI demo, not a connected AI assistant. " +
                    "Try “help” or ask about privacy.",
            ),
        )
    }
    var draft by remember { mutableStateOf("") }
    var nextMessageId by remember { mutableLongStateOf(1L) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF141B38), Midnight, Color(0xFF0A1021)),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Header(
                onClear = {
                    messages.clear()
                    messages += DemoChatMessage(
                        id = nextMessageId++,
                        author = MessageAuthor.ASSISTANT,
                        text = "Conversation cleared. This offline demo does not save chat history.",
                    )
                },
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    top = 14.dp,
                    bottom = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(messages, key = DemoChatMessage::id) { message ->
                    MessageBubble(message)
                }
            }
            Composer(
                draft = draft,
                onDraftChange = { draft = it.take(DemoAssistant.MAX_INPUT_CHARS) },
                onSend = {
                    val prompt = draft.trim()
                    if (prompt.isNotEmpty()) {
                        while (messages.size > MAX_CONVERSATION_MESSAGES - 2) {
                            if (messages.size > 1) messages.removeAt(1) else messages.removeAt(0)
                        }
                        messages += DemoChatMessage(nextMessageId++, MessageAuthor.USER, prompt)
                        messages += DemoChatMessage(
                            nextMessageId++,
                            MessageAuthor.ASSISTANT,
                            DemoAssistant.replyTo(prompt),
                        )
                        draft = ""
                    }
                },
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun Header(onClear: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DemoOrb()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "NEXORA AI",
                    color = TextPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                )
                Text(
                    text = "YOUR VOICE. YOUR AI. YOUR CONTROL.",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                )
            }
            IconButton(onClick = onClear) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Clear demo conversation",
                    tint = TextSecondary,
                )
            }
        }
        Surface(
            modifier = Modifier.padding(start = 74.dp, top = 10.dp),
            color = Color(0x334F8CFF),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, Color(0x665F9EFF)),
        ) {
            Text(
                text = "OFFLINE DEMO · NO AI PROVIDER CONFIGURED",
                color = Color(0xFFC7D8FF),
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun DemoOrb() {
    val transition = rememberInfiniteTransition(label = "demo-orb")
    val scale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "demo-orb-scale",
    )
    Box(
        modifier = Modifier
            .size(58.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(AccentCyan, AccentBlue, AccentViolet))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun MessageBubble(message: DemoChatMessage) {
    val isUser = message.author == MessageAuthor.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.9f),
            color = if (isUser) Color(0xAA263C68) else Color(0xAA171D31),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomEnd = if (isUser) 6.dp else 18.dp,
                bottomStart = if (isUser) 18.dp else 6.dp,
            ),
            border = BorderStroke(
                1.dp,
                if (isUser) Color(0x664F8CFF) else Color(0x33FFFFFF),
            ),
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                if (!isUser) {
                    Text(
                        text = "NEXORA · DEMO",
                        color = Color(0xFF91C9FF),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
                Text(
                    text = message.text,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Message the offline demo…", color = TextSecondary) },
            supportingText = {
                Text("Demo only · ${DemoAssistant.MAX_INPUT_CHARS} character limit", color = TextSecondary)
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            shape = RoundedCornerShape(20.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = Color(0xAA6A9BFF),
                unfocusedBorderColor = Color(0x447F8AA8),
                cursorColor = AccentCyan,
                focusedContainerColor = Color(0x99141A2D),
                unfocusedContainerColor = Color(0x99141A2D),
            ),
        )
        IconButton(
            onClick = onSend,
            enabled = draft.isNotBlank(),
            modifier = Modifier
                .padding(bottom = 26.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (draft.isNotBlank()) {
                        Brush.linearGradient(listOf(AccentBlue, AccentViolet))
                    } else {
                        Brush.linearGradient(listOf(Color(0xFF43485A), Color(0xFF34394B)))
                    },
                ),
        ) {
            Icon(
                imageVector = Icons.Rounded.Send,
                contentDescription = "Send demo message",
                tint = Color.White,
            )
        }
    }
}
