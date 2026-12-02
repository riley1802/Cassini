package dev.riley.jarvis.ui.sessions

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.Computer
import dev.riley.jarvis.data.SessionSummary
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.Group
import dev.riley.jarvis.ui.components.GroupRow
import dev.riley.jarvis.ui.components.RowTrailing
import dev.riley.jarvis.ui.components.SheetHeader
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisTheme

private const val CollapsedCount = 3

/** Body of the Sessions sheet: recent sessions (first three, then "Show all") and computers. */
@Composable
fun ColumnScope.SessionsSheetContent(
    sessions: List<SessionSummary>,
    computers: List<Computer>,
    onClose: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val c = JarvisTheme.colors
    SheetHeader(
        title = "Sessions",
        leading = { JarvisIconButton(JarvisIcons.Close, "Close sessions", onClose) },
        trailing = { JarvisIconButton(JarvisIcons.Refresh, "Refresh", onClick = {}) },
    )
    Column(
        Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(bottom = 24.dp)
            .testTag("sessionsSheetBody"),
    ) {
        GroupRow("New session", icon = JarvisIcons.Plus, trailing = RowTrailing.None, onClick = {})
        Group("Earlier", Modifier.animateContentSize(JarvisMotion.settle())) {
            val shown = if (expanded) sessions else sessions.take(CollapsedCount)
            shown.forEachIndexed { i, s ->
                GroupRow(
                    s.title,
                    subtitle = s.details.joinToString(" · "),
                    isFirst = i == 0,
                    isLast = i == shown.lastIndex && sessions.size <= CollapsedCount,
                    onClick = {},
                    modifier = Modifier.testTag("session:${s.title}"),
                )
            }
            if (sessions.size > CollapsedCount) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(dev.riley.jarvis.ui.theme.JarvisShapes.groupItem(isFirst = false, isLast = true))
                        .background(c.surface)
                        .pressable(onClick = { expanded = !expanded }, pressedScale = 0.98f)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("showAllSessions"),
                ) {
                    Text(
                        if (expanded) "Show fewer" else "Show all ${sessions.size}",
                        style = JarvisTheme.type.rowSubtitle,
                        color = c.link,
                    )
                }
            }
        }
        Group("Computers") {
            computers.forEachIndexed { i, comp ->
                GroupRow(
                    comp.name,
                    subtitle = comp.details.joinToString(" · "),
                    isFirst = i == 0,
                    isLast = i == computers.lastIndex,
                    onClick = {},
                    leading = {
                        Box {
                            Icon(if (comp.isCloud) JarvisIcons.Cloud else JarvisIcons.Laptop, null, tint = c.textPrimary, modifier = Modifier.size(22.dp))
                            if (comp.online) {
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(c.online),
                                )
                            }
                        }
                    },
                )
            }
        }
        GroupRow(
            "Add a computer",
            icon = JarvisIcons.Plus,
            trailing = RowTrailing.None,
            onClick = {},
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}
