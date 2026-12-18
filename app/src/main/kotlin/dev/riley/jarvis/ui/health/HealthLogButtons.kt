package dev.riley.jarvis.ui.health

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.icons.HealthIcons
import dev.riley.jarvis.ui.theme.metal

/** How big the four round log buttons are for the room above the model chips, or null if they don't fit. */
object LogButtonLayout {
    val Full = 44.dp
    val FullGap = 10.dp
    val Compact = 36.dp
    val CompactGap = 6.dp

    /** A little air between the top button and whatever is above, and between the bottom one and the chips. */
    val Margin = 8.dp

    private fun need(size: Dp, gap: Dp): Dp = size * 4 + gap * 3 + Margin

    /** The button size that fits in [room] (the height above the chips), or null: then they are left out. */
    fun sizeFor(room: Dp): Dp? = when {
        room >= need(Full, FullGap) -> Full
        room >= need(Compact, CompactGap) -> Compact
        else -> null
    }

    fun gapFor(size: Dp): Dp = if (size >= Full) FullGap else CompactGap
}

/**
 * W (water), S (snack), M (meal), then a pill (meds): four same-size circles in one column.
 * Dark steel fill like the pills, the Health green for the outline and the glyphs.
 */
@Composable
fun HealthLogButtons(
    room: Dp,
    onWater: () -> Unit,
    onSnack: () -> Unit,
    onMeal: () -> Unit,
    onMed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val size = LogButtonLayout.sizeFor(room) ?: return
    Column(
        modifier.testTag("healthLogButtons"),
        verticalArrangement = Arrangement.spacedBy(LogButtonLayout.gapFor(size)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LetterButton("W", "Log water", "quickLogWater", size, onWater)
        LetterButton("S", "Log a snack", "quickLogSnack", size, onSnack)
        LetterButton("M", "Log a meal", "quickLogMeal", size, onMeal)
        RoundButton("Log a medication", "quickLogMed", size, onMed) {
            Icon(HealthIcons.Pill, contentDescription = null, tint = JarvisTheme.colors.health, modifier = Modifier.size(size * 0.5f))
        }
    }
}

@Composable
private fun LetterButton(letter: String, label: String, tag: String, size: Dp, onClick: () -> Unit) {
    RoundButton(label, tag, size, onClick) {
        Text(letter, style = JarvisTheme.type.bodyStrong, color = JarvisTheme.colors.health)
    }
}

@Composable
private fun RoundButton(label: String, tag: String, size: Dp, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    val c = JarvisTheme.colors
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(metal(c.steelTop, c.steelBottom))
            .border(1.5.dp, c.health, CircleShape)
            .pressable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        glyph()
    }
}
