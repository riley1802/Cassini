package dev.riley.jarvis.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme

/** A labelled group of rows, as in Settings and Sessions: small grey label, then stacked cards. */
@Composable
fun Group(label: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            Text(
                label,
                style = JarvisTheme.type.groupLabel,
                color = JarvisTheme.colors.textSecondary,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp, top = 18.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
    }
}

/** What sits at the right end of a row. */
sealed interface RowTrailing {
    data object None : RowTrailing
    data object Chevron : RowTrailing
    data class Value(val text: String, val chevron: Boolean = true) : RowTrailing
    data class Toggle(val checked: Boolean, val onChange: (Boolean) -> Unit) : RowTrailing
}

/**
 * One row inside a [Group]. Only the first and last rows get the big outer corners, which is
 * what makes a group read as one rounded card.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    trailing: RowTrailing = RowTrailing.Chevron,
    isFirst: Boolean = true,
    isLast: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val c = JarvisTheme.colors
    val interaction = when {
        trailing is RowTrailing.Toggle -> Modifier.toggleable(
            value = trailing.checked,
            role = Role.Switch,
            onValueChange = trailing.onChange,
        )
        onClick != null -> Modifier.pressable(onClick = onClick, pressedScale = 0.985f)
        else -> Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(interaction)
            .clip(JarvisShapes.groupItem(isFirst, isLast))
            .background(c.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = c.textPrimary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = JarvisTheme.type.rowTitle, color = c.textPrimary)
            if (subtitle != null) {
                Text(subtitle, style = JarvisTheme.type.rowSubtitle, color = c.textSecondary)
            }
        }
        when (trailing) {
            RowTrailing.None -> Unit
            RowTrailing.Chevron -> Chevron()
            is RowTrailing.Value -> {
                Text(trailing.text, style = JarvisTheme.type.rowSubtitle, color = c.textSecondary)
                if (trailing.chevron) Chevron()
            }
            is RowTrailing.Toggle -> {
                Spacer(Modifier.width(12.dp))
                JarvisSwitch(trailing.checked)
            }
        }
    }
}

@Composable
private fun Chevron() {
    Icon(
        JarvisIcons.ChevronRight, null,
        tint = JarvisTheme.colors.textTertiary,
        modifier = Modifier.padding(start = 6.dp).size(18.dp),
    )
}

/**
 * The switch: silver track with a blue thumb when on, dark track with a grey thumb when off.
 * Stays round, unlike buttons. Visual only; the row owns the toggle semantics.
 */
@Composable
fun JarvisSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val track by animateColorAsState(if (checked) c.switchTrackOn else c.switchTrackOff, label = "track")
    val thumb by animateColorAsState(if (checked) c.switchThumbOn else c.switchThumbOff, label = "thumb")
    val x by animateDpAsState(if (checked) 22.dp else 2.dp, JarvisMotion.settle(), label = "thumbX")
    Box(
        modifier
            .size(width = 48.dp, height = 28.dp)
            .clip(JarvisShapes.pill)
            .background(track)
            .testTag(if (checked) "switchOn" else "switchOff"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = x)
                .size(24.dp)
                .clip(CircleShape)
                .background(thumb),
        )
    }
}
