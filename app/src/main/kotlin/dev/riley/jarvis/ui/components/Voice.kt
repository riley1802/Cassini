package dev.riley.jarvis.ui.components

import dev.riley.jarvis.R
import androidx.compose.ui.res.stringResource
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.VoicePhase
import dev.riley.jarvis.data.VoiceState
import dev.riley.jarvis.data.monotonicMillis
import kotlinx.coroutines.delay
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import kotlin.math.PI
import kotlin.math.sin

/**
 * The voice orb: an accent disc with a live waveform. While speaking the bars swing wide and the
 * disc breathes; while listening they ripple gently; while thinking they settle to a flat line
 * that slowly pulses. Muted fades the bars out. Pure Canvas, so it costs one draw per frame.
 */
@Composable
fun VoiceOrb(
    phase: VoicePhase,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    muted: Boolean = false,
    // Mic level, 0 to 1, while listening. Null keeps the phase's own motion.
    level: Float? = null,
    description: String? = null,
) {
    val clock = rememberInfiniteTransition(label = "orb")
    val t by clock.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbClock",
    )
    val energy by animateFloatAsState(
        targetValue = when {
            muted -> 0.08f
            phase == VoicePhase.Speaking -> 1f
            phase == VoicePhase.Listening -> 0.08f + 0.92f * (level ?: 0.45f).coerceIn(0f, 1f)
            phase == VoicePhase.Idle -> 0.1f
            else -> 0.15f
        },
        animationSpec = JarvisMotion.settle(),
        label = "orbEnergy",
    )
    val label = description ?: stringResource(R.string.app_name)
    OrbCanvas(
        t = { t },
        energy = { energy },
        muted = muted,
        size = size,
        modifier = modifier.testTag("voiceOrb").semantics { contentDescription = label },
    )
}

/** The app's mark in headers: the orb, drawn still, so it costs nothing when idle. Placeholder logo. */
@Composable
fun LogoMark(modifier: Modifier = Modifier, size: Dp = 30.dp) {
    val appName = stringResource(R.string.app_name)
    OrbCanvas(
        t = { 0.15f },
        energy = { 0.55f },
        muted = false,
        size = size,
        modifier = modifier.semantics { contentDescription = appName },
    )
}

/** Reads [t] and [energy] only inside the draw phase, so animating them never recomposes. */
@Composable
private fun OrbCanvas(t: () -> Float, energy: () -> Float, muted: Boolean, size: Dp, modifier: Modifier) {
    val c = JarvisTheme.colors
    Canvas(modifier.size(size)) {
        val e = energy()
        val phaseT = t()
        val breathe = 1f + 0.04f * e * sin(2 * PI * phaseT).toFloat()
        drawCircle(c.accentSpec.brush, radius = this.size.minDimension / 2f * breathe)
        val bars = 9
        val gap = this.size.width * 0.075f
        val startX = center.x - gap * (bars - 1) / 2f
        val maxH = this.size.height * 0.46f
        for (i in 0 until bars) {
            val edge = 1f - kotlin.math.abs(i - (bars - 1) / 2f) / ((bars - 1) / 2f + 1f)
            val wave = 0.5f + 0.5f * sin(2 * PI * (phaseT * 2f + i * 0.17f)).toFloat()
            val h = (maxH * edge * (0.25f + 0.75f * wave * e)).coerceAtLeast(this.size.height * 0.04f)
            val x = startX + i * gap
            drawLine(
                color = c.onAccent.copy(alpha = if (muted) 0.45f else 1f),
                start = Offset(x, center.y - h / 2f),
                end = Offset(x, center.y + h / 2f),
                strokeWidth = this.size.width * 0.045f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * The quiet call indicator that takes the logo's place in the header while voice is on
 * (Riley's pick, Dec 1): mute on the left, the waveform and call time in the middle, end on the
 * right. Drawn 34 dp tall in panel grey; each button's tap area is 48 dp tall, and Compose
 * extends it to 48 dp wide (minimum touch target), so it stays easy to hit.
 */
@Composable
fun VoicePill(
    state: VoiceState,
    onToggleMute: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = JarvisTheme.colors
    val seconds = callSeconds(state.startedAtMs)
    Box(modifier.height(PillTapHeight).testTag("voicePill"), contentAlignment = Alignment.Center) {
        // The visible pill sits behind the full-height tap areas.
        Box(
            Modifier
                .matchParentSize()
                .padding(vertical = (PillTapHeight - PillHeight) / 2)
                .clip(JarvisShapes.voicePill)
                .background(metal(c.panelTop, c.panelBottom))
                .border(1.dp, c.outline, JarvisShapes.voicePill),
        )
        Row(Modifier.height(PillTapHeight), verticalAlignment = Alignment.CenterVertically) {
            PillButton(
                icon = if (state.muted) JarvisIcons.Mic else JarvisIcons.MicOff,
                description = if (state.muted) "Unmute" else "Mute",
                onClick = onToggleMute,
                modifier = Modifier.testTag("pillMute"),
            )
            PillDivider()
            Icon(
                JarvisIcons.Waveform, null,
                tint = c.accent,
                modifier = Modifier.padding(start = 10.dp).size(16.dp).accentFill(c.accentSpec.brush),
            )
            Text(
                "Voice \u00B7 ${formatCallTime(seconds)}",
                style = JarvisTheme.type.caption,
                color = c.textSecondary,
                maxLines = 1,
                modifier = Modifier.padding(start = 7.dp, end = 10.dp).testTag("pillTime"),
            )
            PillDivider()
            PillButton(JarvisIcons.Close, "End voice", onEnd, Modifier.testTag("pillEnd"))
        }
    }
}

@Composable
private fun PillButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(PillButtonWidth)
            .height(PillTapHeight)
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = JarvisTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun PillDivider() {
    Box(Modifier.width(1.dp).height(18.dp).background(JarvisTheme.colors.outline))
}

/** Repaints whatever is drawn here with [brush], keeping its shape (used for gradient icons). */
fun Modifier.accentFill(brush: Brush): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(brush, blendMode = BlendMode.SrcAtop)
    }

/** Seconds since [startedAtMs], ticking once a second while shown. */
@Composable
private fun callSeconds(startedAtMs: Long): Long {
    val now by produceState(monotonicMillis(), startedAtMs) {
        while (true) {
            value = monotonicMillis()
            delay(1_000L - (value - startedAtMs).mod(1_000L))
        }
    }
    return ((now - startedAtMs) / 1_000L).coerceAtLeast(0L)
}

/** Call time as m:ss, or h:mm:ss from an hour on. */
fun formatCallTime(totalSeconds: Long): String {
    val t = totalSeconds.coerceAtLeast(0L)
    val h = t / 3600
    val m = (t % 3600) / 60
    val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

private val PillHeight = 34.dp
private val PillTapHeight = 48.dp
/** Drawn 34 dp wide to keep the pill short; Compose widens a tap target under 48 dp by itself. */
private val PillButtonWidth = 34.dp
