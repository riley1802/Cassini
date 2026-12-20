package dev.riley.jarvis.ui.chat

import dev.riley.jarvis.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.Attachment
import dev.riley.jarvis.data.Author
import dev.riley.jarvis.data.ChatMessage
import dev.riley.jarvis.data.ReplySteps
import dev.riley.jarvis.data.ToolChange
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.setValue
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.ButtonStyle
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.data.ChatMode
import kotlinx.coroutines.delay

/**
 * The conversation: bubbles, the live words while a voice session runs, and the input row.
 * Stateless: everything comes in as values and lambdas so previews and tests can drive it.
 */
@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    draft: String,
    voice: VoiceState,
    channelName: String?,
    pending: List<Attachment>,
    importing: Int,
    error: String?,
    onRemoveAttachment: (Attachment) -> Unit,
    onDismissError: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onAdd: () -> Unit,
    onStartVoice: () -> Unit,
    onToggleMute: () -> Unit,
    onEndVoice: () -> Unit,
    modifier: Modifier = Modifier,
    dictating: Boolean = false,
    onToggleDictation: () -> Unit = {},
    mode: ChatMode = ChatMode.Auto,
    onMode: (ChatMode) -> Unit = {},
    loadingOlder: Boolean = false,
    onLoadOlder: () -> Unit = {},
    onUndoChange: (String) -> Unit = {},
    onOpenCard: (String) -> Unit = {},
    aboveChips: (@Composable (room: Dp) -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    // Pulling down once the list is at its top (or has nothing in it yet) asks for older messages.
    val loadOlder by rememberUpdatedState(onLoadOlder)
    val olderOnPull = remember(listState) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !listState.canScrollBackward) loadOlder()
                return Offset.Zero
            }
        }
    }
    // A line under the list (the voice words, the mic hint, an error) shrinks it, which used to
    // leave the newest message half behind the orb. Scroll again when one comes or goes.
    val lineUnderList = error != null || !voice.partial.isNullOrBlank() || voice.micOff
    // Keyed on the newest message, not the count: older ones added above must not pull the list down.
    LaunchedEffect(messages.lastOrNull()?.id, lineUnderList) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    // The slot floats at the right edge, just above the model chips, in line with the message box.
    // It is told how much room there is above the chips and may leave itself out when there is none.
    var bottomPx by remember { mutableIntStateOf(0) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val bottomDp = with(LocalDensity.current) { bottomPx.toDp() }
        Column(Modifier.fillMaxSize().nestedScroll(olderOnPull).testTag("chatScreen")) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loadingOlder) {
                    item(key = "loadingOlder") {
                        Text(
                            "Loading earlier messages…",
                            style = JarvisTheme.type.caption,
                            color = JarvisTheme.colors.textTertiary,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("loadingOlder"),
                        )
                    }
                }
                if (channelName != null) {
                    item(key = "channel") {
                        Text(
                            "#$channelName",
                            style = JarvisTheme.type.caption,
                            color = JarvisTheme.colors.textTertiary,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        )
                    }
                }
                items(messages, key = { it.id }) { message ->
                    Bubble(message, onUndoChange, onOpenCard, Modifier.animateItem())
                }
            }
            Column(
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!voice.partial.isNullOrBlank()) {
                    Text(
                        voice.partial,
                        style = JarvisTheme.type.caption,
                        color = JarvisTheme.colors.textSecondary,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp).testTag("voicePartial"),
                    )
                }
                if (voice.micOff) {
                    Text(
                        stringResource(R.string.mic_off),
                        style = JarvisTheme.type.caption,
                        color = JarvisTheme.colors.textSecondary,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp).testTag("micOff"),
                    )
                }
            }
            if (error != null) {
                LaunchedEffect(error) {
                    delay(ErrorShownMs)
                    onDismissError()
                }
                Text(
                    error,
                    style = JarvisTheme.type.caption,
                    color = JarvisTheme.colors.danger,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(4.dp).testTag("chatError"),
                )
            }
            Column(Modifier.onSizeChanged { bottomPx = it.height }) {
                ModeSwitch(mode, onMode)
                PendingAttachments(pending, importing, onRemoveAttachment)
                InputRow(
                    draft = draft,
                    canSend = (draft.isNotBlank() || pending.isNotEmpty()) && importing == 0,
                    voice = voice,
                    onDraftChange = onDraftChange,
                    onSend = onSend,
                    onAdd = onAdd,
                    onStartVoice = onStartVoice,
                    dictating = dictating,
                    onToggleMute = onToggleMute,
                    onToggleDictation = onToggleDictation,
                    onEndVoice = onEndVoice,
                )
            }
        }
        if (aboveChips != null) {
            // The message box sits 12 dp in from the screen edge; the buttons line up with it.
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = bottomDp)) {
                aboveChips(this@BoxWithConstraints.maxHeight - bottomDp)
            }
        }
    }
}

@Composable
private fun Bubble(
    message: ChatMessage,
    onUndoChange: (String) -> Unit,
    onOpenCard: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    val mine = message.author == Author.User
    Box(modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (message.attachments.isNotEmpty()) {
            BubbleAttachments(message.attachments, Modifier.padding(bottom = 4.dp).testTag("bubbleAttachments"))
        }
        if (!mine && message.pending && message.steps.isNotEmpty()) {
            // Waiting: one line with the stage the hub reported and how long it has run.
            LiveStatus(message)
        } else if (message.text.isNotEmpty()) Row(
            Modifier
                .widthIn(max = 300.dp)
                .clip(JarvisShapes.bubble)
                .background(if (mine) metal(c.chromeTop, c.chromeBottom) else metal(c.panelTop, c.panelBottom))
                .then(if (mine) Modifier else Modifier.border(1.dp, c.outline, JarvisShapes.bubble))
                .padding(horizontal = 16.dp, vertical = 11.dp)
                .testTag(if (mine) "bubbleUser" else "bubbleJarvis"),
            verticalAlignment = Alignment.Top,
        ) {
            if (message.spoken) {
                Icon(
                    JarvisIcons.Waveform, "Spoken",
                    tint = (if (mine) c.onChrome else c.textPrimary).copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 3.dp, end = 6.dp).size(14.dp),
                )
            }
            val textColor = when {
                mine -> c.onChrome
                message.pending -> c.textSecondary
                else -> c.textPrimary
            }
            val textModifier = if (message.pending) Modifier.testTag("bubblePending") else Modifier
            // Your own words are shown as typed; a model's reply has its markdown drawn.
            if (mine) Text(message.text, style = JarvisTheme.type.body, color = textColor, modifier = textModifier)
            else MarkdownText(message.text, color = textColor, modifier = textModifier)
        }
        if (!mine && !message.pending && message.cardId != null) {
            OpenCardRow(message.cardId, onOpenCard, Modifier.padding(top = 6.dp))
        }
        if (!mine && !message.pending && message.changes.isNotEmpty()) {
            ToolChangesList(message.changes, onUndoChange, Modifier.padding(top = 6.dp))
        }
        if (!mine && !message.pending) {
            // Answered: source date tag (if any) and how long each stage took, faded, under the answer.
            ReplySteps.caption(message.steps, message.sourceDates)?.let {
                Text(
                    it,
                    style = JarvisTheme.type.caption,
                    color = c.textTertiary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp).testTag("replySteps"),
                )
            }
        }
        }
    }
}

/** Under a "your card is ready" message: one tap opens that card. */
@Composable
private fun OpenCardRow(cardId: String, onOpenCard: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    Box(
        modifier
            .clip(JarvisShapes.chip)
            .background(metal(c.steelTop, c.steelBottom))
            .border(1.dp, c.outlineStrong, JarvisShapes.chip)
            .pressable(onClick = { onOpenCard(cardId) }, onClickLabel = "Open card")
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("openCard:$cardId"),
    ) {
        Text("Open card", style = JarvisTheme.type.caption, color = c.accent)
    }
}

@Composable
private fun ToolChangesList(
    changes: List<ToolChange>,
    onUndoChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    Column(
        modifier.widthIn(max = 300.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        changes.forEach { change ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(JarvisShapes.card)
                    .background(metal(c.surface, c.background))
                    .border(1.dp, c.outline, JarvisShapes.card)
                    .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                    .testTag("toolChange:${change.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    change.summary,
                    style = JarvisTheme.type.caption.copy(
                        textDecoration = if (change.undone) TextDecoration.LineThrough else null,
                    ),
                    color = if (change.undone) c.textTertiary else c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("toolChangeLine:${change.id}"),
                )
                if (change.undone) {
                    Text(
                        "Undone",
                        style = JarvisTheme.type.caption,
                        color = c.textTertiary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).testTag("toolChangeUndone:${change.id}"),
                    )
                } else {
                    Box(
                        Modifier
                            .clip(JarvisShapes.chip)
                            .background(metal(c.steelTop, c.steelBottom))
                            .border(1.dp, c.outlineStrong, JarvisShapes.chip)
                            .pressable(
                                enabled = !change.undoPending,
                                onClick = { onUndoChange(change.id) },
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("undoChange:${change.id}"),
                    ) {
                        Text(
                            if (change.undoPending) "Undoing" else "Undo",
                            style = JarvisTheme.type.caption,
                            color = if (change.undoPending) c.textTertiary else c.accent,
                        )
                    }
                }
            }
        }
    }
}

/** The stage a reply is in and how long it has run, counting up each second until the answer starts. */
@Composable
private fun LiveStatus(message: ChatMessage) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(message.steps.size) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Text(
        ReplySteps.live(message.steps, now) ?: message.text,
        style = JarvisTheme.type.caption,
        color = JarvisTheme.colors.textSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp).testTag("bubblePending"),
    )
}

/**
 * "+", the text field, and two buttons that never move: the mic, then the live button.
 *
 * The mic is speech-to-text only until a live chat starts: tapping it turns it teal and the words go
 * into the box; tapping again turns it off. In a live chat it is the mute button instead: normal white
 * while the mic is on, slashed and grey while muted. The live button is the waveform; once a live chat starts it becomes an X in the
 * same place that cancels the live chat. With text in the box the same place holds Send. Each button
 * keeps its own fixed-size slot, so nothing in the bar shifts when a mode changes.
 */
@Composable
private fun InputRow(
    draft: String,
    canSend: Boolean,
    voice: VoiceState,
    dictating: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onAdd: () -> Unit,
    onStartVoice: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleDictation: () -> Unit,
    onEndVoice: () -> Unit,
) {
    val c = JarvisTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(JarvisShapes.field)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outlineStrong, JarvisShapes.field)
            .padding(4.dp)
            .animateContentSize(JarvisMotion.settle()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        JarvisIconButton(
            JarvisIcons.PlusBold, "Add to chat", onAdd,
            style = ButtonStyle.Edged,
            modifier = Modifier.testTag("addButton"),
        )
        Box(Modifier.weight(1f).heightIn(min = 44.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) {
                Text("Message ${stringResource(R.string.app_name)}", style = JarvisTheme.type.body, color = c.textTertiary)
            }
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                textStyle = JarvisTheme.type.body.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                maxLines = 5,
                modifier = Modifier.fillMaxWidth().testTag("messageField"),
            )
        }
        // Slot 1: the mic.
        val live = voice.active
        when {
            live && voice.muted -> JarvisIconButton(
                JarvisIcons.MicOff, "Unmute", onToggleMute,
                tint = c.textTertiary, modifier = Modifier.testTag("micButton"),
            )
            live -> JarvisIconButton(
                JarvisIcons.Mic, "Mute", onToggleMute,
                modifier = Modifier.testTag("micButton"),
            )
            dictating -> JarvisIconButton(
                JarvisIcons.Mic, "Stop dictating", onToggleDictation,
                tint = c.health, modifier = Modifier.testTag("micButton"),
            )
            else -> JarvisIconButton(
                JarvisIcons.Mic, "Dictate", onToggleDictation,
                modifier = Modifier.testTag("micButton"),
            )
        }
        // Slot 2: live chat, its X, or Send. A box of the button's own size, so swapping never resizes the row.
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = when {
                    live -> InputMode.Voice
                    canSend -> InputMode.Send
                    else -> InputMode.Idle
                },
                transitionSpec = { fadeIn(JarvisMotion.fadeIn(120)) togetherWith fadeOut(JarvisMotion.fadeOut()) },
                label = "liveSlot",
            ) { mode ->
                when (mode) {
                    InputMode.Voice -> JarvisIconButton(
                        JarvisIcons.Close, "Cancel live chat", onEndVoice,
                        style = ButtonStyle.Solid, modifier = Modifier.testTag("endVoice"),
                    )
                    InputMode.Send -> JarvisIconButton(
                        JarvisIcons.ArrowUp, "Send", onSend, style = ButtonStyle.Solid, modifier = Modifier.testTag("sendButton"),
                    )
                    InputMode.Idle -> JarvisIconButton(
                        JarvisIcons.Waveform, "Start live chat", onStartVoice,
                        style = ButtonStyle.Solid, modifier = Modifier.testTag("startVoice"),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}

private enum class InputMode { Idle, Send, Voice }

private const val ErrorShownMs = 3000L

/** The chat's switch: Auto lets the router pick; the others send every message to one model. */
@Composable
private fun ModeSwitch(mode: ChatMode, onMode: (ChatMode) -> Unit) {
    val c = JarvisTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp).testTag("modeSwitch"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChatMode.entries.forEach { m ->
            val on = m == mode
            Box(
                Modifier
                    .pressable(onClick = { onMode(m) }, pressedScale = 0.96f)
                    .clip(JarvisShapes.chip)
                    .background(if (on) metal(c.steelTop, c.steelBottom) else metal(c.background, c.background))
                    .border(1.dp, if (on) c.outlineStrong else c.outline, JarvisShapes.chip)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
                    .testTag("mode:${m.wire}"),
            ) {
                Text(m.label, style = JarvisTheme.type.caption, color = if (on) c.textPrimary else c.textSecondary)
            }
        }
    }
}
