package dev.riley.jarvis.ui.health

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.HealthEntryKind
import dev.riley.jarvis.data.HealthPlanStatus
import dev.riley.jarvis.data.HealthStats
import dev.riley.jarvis.ui.components.ButtonStyle
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.icons.HealthIcons
import dev.riley.jarvis.ui.theme.metal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CARD_SHAPE = RoundedCornerShape(14.dp)
private val PILL_SHAPE = CircleShape
private val TIME_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val TIME_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val DATE_HDR = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/**
 * The Health tab: quick Meal / Snack / Water logging, conditional Health Connect summary +
 * one-time permission grant, today's plan + logged timeline, and the dedicated Health chat
 * where health.md is always in context.
 */
@Composable
fun HealthScreen(
    ui: HealthUiState,
    onQuickMeal: () -> Unit,
    onQuickSnack: () -> Unit,
    onQuickWater: () -> Unit,
    onRefresh: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
    onConnectHealthConnect: () -> Unit = {},
    modifier: Modifier = Modifier,
    chatContent: @Composable () -> Unit,
) {
    val c = JarvisTheme.colors
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    var timelineExpanded by rememberSaveable { mutableStateOf(true) }

    Column(modifier.fillMaxSize().testTag("healthScreen")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(
                Modifier.fillMaxWidth().testTag("healthHeader"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Health",
                        style = JarvisTheme.type.screenTitle,
                        color = c.textPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        formatDate(ui.date),
                        style = JarvisTheme.type.caption,
                        color = c.textSecondary,
                    )
                }
                JarvisIconButton(
                    JarvisIcons.Refresh,
                    "Refresh Health",
                    onClick = onRefresh,
                    style = ButtonStyle.Edged,
                    size = 38.dp,
                    iconSize = 18.dp,
                    modifier = Modifier.testTag("healthRefreshButton"),
                )
            }

            if (ui.notice != null) {
                Text(
                    ui.notice,
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .pressable(onClick = onDismissNotice, onClickLabel = "Dismiss")
                        .testTag("healthNotice"),
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickLogChip("Meal", Modifier.weight(1f).testTag("quickLogMeal"), onClick = onQuickMeal)
                QuickLogChip("Snack", Modifier.weight(1f).testTag("quickLogSnack"), onClick = onQuickSnack)
                QuickLogChip("Water", Modifier.weight(1f).testTag("quickLogWater"), onClick = onQuickWater)
            }

            if (ui.needsHealthConnectPermission) {
                Spacer(Modifier.height(10.dp))
                HealthConnectPrompt(onConnect = onConnectHealthConnect)
            }

            if (ui.stats.hasAny) {
                Spacer(Modifier.height(10.dp))
                HealthStatsStrip(ui.stats)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressable(onClick = { timelineExpanded = !timelineExpanded }, role = Role.Button)
                    .padding(vertical = 2.dp)
                    .testTag("healthTimelineToggle"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "TODAY'S PLAN & LOG",
                    style = JarvisTheme.type.caption,
                    color = c.textTertiary,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Text(
                    if (timelineExpanded) "Hide" else "Show (${ui.timeline.size})",
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                )
            }

            if (timelineExpanded) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp, max = 164.dp)
                        .clip(CARD_SHAPE)
                        .background(metal(c.panelTop, c.panelBottom))
                        .border(1.dp, c.outline, CARD_SHAPE)
                        .testTag("healthTimeline"),
                ) {
                    if (ui.timeline.isEmpty()) {
                        Text(
                            "Nothing planned or logged yet today.",
                            style = JarvisTheme.type.caption,
                            color = c.textSecondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(ui.timeline, key = { it.id }) { item ->
                                TimelineRow(item, use24)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                HealthIcons.HeartPulse,
                contentDescription = null,
                tint = c.health,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "Health chat",
                style = JarvisTheme.type.caption,
                color = c.textSecondary,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth().testTag("healthChatSection")) {
            chatContent()
        }
    }
}

@Composable
private fun QuickLogChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    Row(
        modifier
            .height(38.dp)
            .clip(PILL_SHAPE)
            .background(metal(c.steelTop, c.steelBottom))
            .border(1.dp, c.outline, PILL_SHAPE)
            .pressable(onClick = onClick, role = Role.Button),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c.health))
        Spacer(Modifier.width(6.dp))
        Text(
            "+ $label",
            style = JarvisTheme.type.bodyStrong,
            color = c.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun HealthConnectPrompt(onConnect: () -> Unit) {
    val c = JarvisTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.health.copy(alpha = 0.55f), CARD_SHAPE)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("healthConnectBanner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Health Connect",
                style = JarvisTheme.type.bodyStrong,
                color = c.textPrimary,
            )
            Text(
                "Allow steps, sleep, and heart rate sync.",
                style = JarvisTheme.type.caption,
                color = c.textSecondary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .clip(PILL_SHAPE)
                .background(metal(c.chromeTop, c.chromeBottom))
                .pressable(onClick = onConnect, role = Role.Button)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("healthConnectButton"),
        ) {
            Text("Connect", style = JarvisTheme.type.caption, color = c.onChrome)
        }
    }
}

@Composable
private fun HealthStatsStrip(stats: HealthStats) {
    val c = JarvisTheme.colors
    val parts = buildList {
        stats.steps?.let { add(HealthViewModel.formatSteps(it)) }
        stats.sleepLabel?.let { add(it) }
        stats.heartRateLabel?.let { add(it) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outline, CARD_SHAPE)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag("healthStatsCard"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(c.health))
        Spacer(Modifier.width(8.dp))
        Text(
            parts.joinToString(" · "),
            style = JarvisTheme.type.caption,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TimelineRow(item: HealthTimelineItem, use24: Boolean) {
    val c = JarvisTheme.colors
    val dotColor = when {
        item.isPlan && item.planStatus == HealthPlanStatus.Done -> c.statusReady
        item.isPlan -> c.health
        else -> c.textSecondary
    }
    Row(
        Modifier.fillMaxWidth().testTag(item.id),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            item.time?.let { formatTime(it, use24) } ?: "Today",
            style = JarvisTheme.type.caption,
            color = if (item.time == null) c.textTertiary else c.textSecondary,
            modifier = Modifier.width(64.dp),
            maxLines = 1,
        )
        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            val tag = when {
                item.isPlan && item.planStatus == HealthPlanStatus.Done -> "Done"
                item.isPlan -> "Planned"
                item.pending -> "Saving"
                item.kind == HealthEntryKind.Med -> "Med"
                else -> item.kind.label
            }
            Text(
                item.title,
                style = JarvisTheme.type.bodyStrong,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(tag, item.detail).joinToString(" · ")
            Text(
                sub,
                style = JarvisTheme.type.caption,
                color = if (item.isPlan) c.health else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatDate(date: LocalDate): String = date.format(DATE_HDR)

private fun formatTime(time: LocalTime, use24: Boolean): String =
    time.format(if (use24) TIME_24 else TIME_12)
