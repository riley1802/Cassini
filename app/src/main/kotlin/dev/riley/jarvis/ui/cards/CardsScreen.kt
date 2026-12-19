package dev.riley.jarvis.ui.cards

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.CassiniCard
import dev.riley.jarvis.ui.chat.MarkdownText
import dev.riley.jarvis.ui.components.UndoBar
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.metal
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CardsScreen(
    ui: CardsUiState,
    onOpenDeep: (CassiniCard) -> Unit,
    onArchive: (CassiniCard) -> Unit,
    onUndo: () -> Unit,
    onShowArchive: () -> Unit,
    onShowStack: () -> Unit,
    onLoadMoreArchive: () -> Unit,
    onCloseDeep: () -> Unit,
    onRetryDeep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    Box(modifier.fillMaxSize().testTag("cardsScreen")) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (ui.pane == CardsPane.Stack) "Cards" else "Archive",
                    style = JarvisTheme.type.screenTitle,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f).testTag("cardsTitle"),
                )
                Text(
                    if (ui.pane == CardsPane.Stack) "Archive" else "Cards",
                    style = JarvisTheme.type.bodyStrong,
                    color = c.accent,
                    modifier = Modifier
                        .pressable(
                            onClick = { if (ui.pane == CardsPane.Stack) onShowArchive() else onShowStack() },
                            role = Role.Button,
                            onClickLabel = if (ui.pane == CardsPane.Stack) "Open archive" else "Back to cards",
                        )
                        .padding(8.dp)
                        .semantics { contentDescription = if (ui.pane == CardsPane.Stack) "Open archive" else "Back to cards" }
                        .testTag("cardsPaneToggle"),
                )
            }
            if (ui.pane == CardsPane.Stack) {
                CardStack(
                    ui = ui,
                    onOpenDeep = onOpenDeep,
                    onArchive = onArchive,
                    modifier = Modifier.weight(1f),
                )
            } else {
                ArchiveList(
                    ui = ui,
                    onOpenDeep = onOpenDeep,
                    onLoadMore = onLoadMoreArchive,
                    modifier = Modifier.weight(1f),
                )
            }
            if (ui.held != null) {
                UndoBar(ui.held.title, onUndo, verb = "Archived")
            }
        }
        if (ui.deepCard != null) {
            DeepPage(
                card = ui.deepCard,
                markdown = ui.deepMarkdown,
                loading = ui.deepLoading,
                error = ui.deepError,
                onClose = onCloseDeep,
                onRetry = onRetryDeep,
            )
        }
    }
}

@Composable
private fun CardStack(
    ui: CardsUiState,
    onOpenDeep: (CassiniCard) -> Unit,
    onArchive: (CassiniCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (ui.emptyText != null) {
            Text(
                ui.emptyText,
                style = JarvisTheme.type.body,
                color = c.textSecondary,
                modifier = Modifier.padding(24.dp).testTag("cardsEmpty"),
            )
            return
        }
        val top = ui.stack.first()
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            ui.stack.drop(1).take(2).reversed().forEachIndexed { i, _ ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = ((2 - i) * 8).dp, start = 8.dp, end = 8.dp)
                        .height(180.dp)
                        .clip(JarvisShapes.card)
                        .background(metal(c.steelTop, c.steelBottom))
                        .border(1.dp, c.outline, JarvisShapes.card),
                )
            }
            SwipeCard(
                card = top,
                onOpenDeep = { onOpenDeep(top) },
                onArchive = { onArchive(top) },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ActionChip("Dig deeper", "Open the full page for this card", "cardDigDeeper") { onOpenDeep(top) }
            ActionChip("Archive", "Archive this card", "cardArchive") { onArchive(top) }
        }
    }
}

@Composable
private fun SwipeCard(
    card: CassiniCard,
    onOpenDeep: () -> Unit,
    onArchive: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .draggable(
                rememberDraggableState { delta ->
                    scope.launch { offset.snapTo(offset.value + delta) }
                },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val threshold = width * 0.35f
                    when {
                        width > 0 && (offset.value > threshold || velocity > 2_000f) -> {
                            offset.animateTo(width.toFloat(), tween(150))
                            onOpenDeep()
                            offset.snapTo(0f)
                        }
                        width > 0 && (offset.value < -threshold || velocity < -2_000f) -> {
                            offset.animateTo(-width.toFloat(), tween(150))
                            onArchive()
                            offset.snapTo(0f)
                        }
                        else -> offset.animateTo(0f, spring())
                    }
                },
            )
            .testTag("cardTop"),
    ) {
        CardFace(card, onOpenDeep)
    }
}

@Composable
private fun CardFace(card: CassiniCard, onOpen: () -> Unit) {
    val c = JarvisTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(JarvisShapes.card)
            .background(metal(c.surfaceRaised, c.surface))
            .border(1.dp, c.outline, JarvisShapes.card)
            .pressable(onClick = onOpen, role = Role.Button, onClickLabel = "Open ${card.title}")
            .padding(16.dp)
            .semantics { contentDescription = "${card.slotDisplay}. ${card.title}. ${card.summary}" }
            .testTag("cardFace"),
    ) {
        Text(card.slotDisplay, style = JarvisTheme.type.caption, color = c.textSecondary, modifier = Modifier.testTag("cardSlot"))
        Spacer(Modifier.height(8.dp))
        Text(card.title, style = JarvisTheme.type.cardTitle, color = c.textPrimary, modifier = Modifier.testTag("cardTitle"))
        Spacer(Modifier.height(8.dp))
        Text(card.summary, style = JarvisTheme.type.body, color = c.textPrimary, maxLines = 6, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        val sources = card.sources.map { it.feed.ifBlank { it.title } }.filter { it.isNotBlank() }.distinct()
        if (sources.isNotEmpty()) {
            Text(sources.joinToString(" · "), style = JarvisTheme.type.caption, color = c.textTertiary, modifier = Modifier.testTag("cardSources"))
        }
        Text(card.createdAt, style = JarvisTheme.type.caption, color = c.textTertiary, modifier = Modifier.testTag("cardTime"))
    }
}

@Composable
private fun ActionChip(label: String, description: String, tag: String, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    Text(
        label,
        style = JarvisTheme.type.bodyStrong,
        color = c.textPrimary,
        modifier = Modifier
            .clip(JarvisShapes.chip)
            .background(metal(c.steelTop, c.steelBottom))
            .border(1.dp, c.outline, JarvisShapes.chip)
            .pressable(onClick = onClick, role = Role.Button, onClickLabel = description)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { contentDescription = description }
            .testTag(tag),
    )
}

@Composable
private fun ArchiveList(
    ui: CardsUiState,
    onOpenDeep: (CassiniCard) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    if (ui.emptyText != null) {
        Text(
            ui.emptyText,
            style = JarvisTheme.type.body,
            color = c.textSecondary,
            modifier = modifier.padding(24.dp).testTag("cardsEmpty"),
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().testTag("cardsArchive"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(ui.archive, key = { it.id }) { card ->
            CardFace(card) { onOpenDeep(card) }
        }
        if (ui.archiveHasMore) {
            item {
                Text(
                    "Load more",
                    style = JarvisTheme.type.bodyStrong,
                    color = c.accent,
                    modifier = Modifier
                        .pressable(onClick = onLoadMore, onClickLabel = "Load more archived cards")
                        .padding(12.dp)
                        .testTag("cardsArchiveMore"),
                )
            }
        }
    }
}

@Composable
private fun DeepPage(
    card: CassiniCard,
    markdown: String?,
    loading: Boolean,
    error: String?,
    onClose: () -> Unit,
    onRetry: () -> Unit,
) {
    val c = JarvisTheme.colors
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .testTag("cardDeep"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Back",
                style = JarvisTheme.type.bodyStrong,
                color = c.accent,
                modifier = Modifier
                    .pressable(onClick = onClose, onClickLabel = "Back to cards")
                    .padding(8.dp)
                    .semantics { contentDescription = "Back to cards" }
                    .testTag("cardDeepBack"),
            )
            Spacer(Modifier.width(8.dp))
            Text(card.title, style = JarvisTheme.type.headerTitle, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            when {
                loading -> Text("Writing the page…", style = JarvisTheme.type.body, color = c.textSecondary, modifier = Modifier.testTag("cardDeepLoading"))
                error != null -> {
                    Text(error, style = JarvisTheme.type.body, color = c.textPrimary, modifier = Modifier.testTag("cardDeepError"))
                    Spacer(Modifier.height(12.dp))
                    ActionChip("Retry", "Retry writing the deep page", "cardDeepRetry", onRetry)
                }
                markdown != null -> MarkdownText(markdown, c.textPrimary, modifier = Modifier.testTag("cardDeepBody"))
            }
            Spacer(Modifier.height(16.dp))
            card.sources.filter { it.url.isNotBlank() }.forEach { source ->
                Text(
                    source.title.ifBlank { source.url },
                    style = JarvisTheme.type.body,
                    color = c.link,
                    modifier = Modifier
                        .pressable(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)))
                            },
                            onClickLabel = "Open source ${source.title}",
                        )
                        .padding(vertical = 6.dp)
                        .semantics { contentDescription = "Open source ${source.url}" }
                        .testTag("cardSourceLink"),
                )
            }
        }
    }
}
