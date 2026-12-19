package dev.riley.jarvis.ui.shell

import dev.riley.jarvis.ui.theme.metal
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.icons.HealthIcons

enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Chat("Chat", JarvisIcons.Chat, JarvisIcons.ChatFilled),
    Tasks("Tasks", JarvisIcons.Tasks, JarvisIcons.TasksFilled),
    Make("Make", JarvisIcons.Make, JarvisIcons.MakeFilled),
    Schedule("Schedule", JarvisIcons.Clock, JarvisIcons.ClockFilled),
    Health("Health", HealthIcons.HeartPulse, HealthIcons.HeartPulseFilled),
    Cards("Cards", JarvisIcons.Cards, JarvisIcons.CardsFilled),
}

private val PILL_TABS = listOf(Tab.Chat, Tab.Tasks, Tab.Make, Tab.Schedule)

/**
 * The floating pill tab bar with a separate Health button in the right slot.
 */
@Composable
fun BottomBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    tasksBadge: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    val pillSelected = selected in PILL_TABS
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .height(62.dp)
                .clip(JarvisShapes.bar)
                .background(metal(c.steelTop, c.steelBottom))
                .border(1.dp, c.outline, JarvisShapes.bar)
                .padding(5.dp)
                .testTag("bottomBar"),
        ) {
            val itemWidth = maxWidth / PILL_TABS.size
            val pillIndex = PILL_TABS.indexOf(selected).coerceAtLeast(0)
            val indicatorX by animateDpAsState(itemWidth * pillIndex, JarvisMotion.settle(), label = "tabIndicator")
            if (pillSelected) {
                Box(
                    Modifier
                        .offset(x = indicatorX)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(JarvisShapes.barIndicator)
                        .background(metal(c.surfacePressed, c.surfaceRaised)),
                )
            }
            Row(Modifier.fillMaxWidth()) {
                PILL_TABS.forEach { tab ->
                    TabItem(
                        tab = tab,
                        selected = tab == selected,
                        badge = tab == Tab.Tasks && tasksBadge,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.width(itemWidth),
                    )
                }
            }
        }
        HealthTabButton(
            selected = selected == Tab.Health,
            onClick = { onSelect(Tab.Health) },
        )
    }
}

@Composable
private fun HealthTabButton(selected: Boolean, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    Box(
        Modifier
            .width(56.dp)
            .height(62.dp)
            .clip(JarvisShapes.bar)
            .background(if (selected) metal(c.surfacePressed, c.surfaceRaised) else metal(c.steelTop, c.steelBottom))
            .border(1.dp, if (selected) c.accent.copy(alpha = 0.7f) else c.outline, JarvisShapes.bar)
            .semantics {
                this.selected = selected
                this.contentDescription = Tab.Health.label
            }
            .pressable(onClick = onClick, role = Role.Tab)
            .testTag("tabHealth"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (selected) Tab.Health.selectedIcon else Tab.Health.icon,
            contentDescription = null,
            tint = if (selected) c.textPrimary else c.textSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, badge: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = JarvisTheme.colors
    Column(
        modifier
            .fillMaxHeight()
            .semantics { this.selected = selected }
            .pressable(onClick = onClick, role = Role.Tab)
            .testTag("tab${tab.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(
                if (selected) tab.selectedIcon else tab.icon,
                contentDescription = null,
                tint = if (selected) c.textPrimary else c.textSecondary,
                modifier = Modifier.size(22.dp),
            )
            if (badge) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-2).dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(c.danger),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            tab.label,
            style = JarvisTheme.type.navLabel,
            color = if (selected) c.textPrimary else c.textSecondary,
            maxLines = 1,
            softWrap = false,
        )
    }
}
