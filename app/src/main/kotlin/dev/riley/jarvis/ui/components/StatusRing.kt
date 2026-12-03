package dev.riley.jarvis.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.TaskStatus
import dev.riley.jarvis.ui.theme.JarvisTheme

/** Human label for a task status, shown in its colour under the title. */
fun TaskStatus.label(): String = when (this) {
    TaskStatus.Todo -> "To do"
    TaskStatus.NeedsInput -> "Needs input"
    TaskStatus.ReadyForReview -> "Ready for review"
    TaskStatus.Working -> "Working"
    TaskStatus.WaitingOnSomeone -> "Waiting on someone"
    TaskStatus.Done -> "Done"
}

/**
 * The small ring left of each task. A to-do is a plain empty ring, needs input is a half-filled disc, ready is a ring with a
 * dot, working is a ring of dashes that turns, waiting is a dotted ring, done is a filled check.
 */
@Composable
fun StatusRing(status: TaskStatus, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val c = JarvisTheme.colors
    val color = when (status) {
        TaskStatus.Todo -> c.textTertiary
        TaskStatus.NeedsInput -> c.statusNeedsInput
        TaskStatus.ReadyForReview -> c.statusReady
        TaskStatus.Working -> c.statusWorking
        TaskStatus.WaitingOnSomeone -> c.statusWaiting
        TaskStatus.Done -> c.statusReady
    }
    val spin = rememberInfiniteTransition(label = "ring")
    val angle by spin.animateFloat(
        0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "ringAngle",
    )
    Canvas(modifier.size(size).semantics { contentDescription = status.label() }) {
        val w = this.size.minDimension * 0.12f
        val inset = w / 2f
        val arcSize = Size(this.size.width - w, this.size.height - w)
        val topLeft = Offset(inset, inset)
        when (status) {
            TaskStatus.Todo -> drawArc(color, 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
            TaskStatus.NeedsInput -> {
                drawArc(color, 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
                drawArc(color, 90f, 180f, true, topLeft, arcSize)
            }
            TaskStatus.ReadyForReview -> {
                drawArc(color, 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
                drawCircle(color, radius = this.size.minDimension * 0.2f)
            }
            TaskStatus.Working -> rotate(if (status == TaskStatus.Working) angle else 0f) {
                val dash = (Math.PI * arcSize.width / 12).toFloat()
                drawArc(
                    color, 0f, 360f, false, topLeft, arcSize,
                    style = Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash * 0.9f, dash * 1.1f))),
                )
            }
            TaskStatus.WaitingOnSomeone -> {
                val dot = (Math.PI * arcSize.width / 16).toFloat()
                drawArc(
                    color, 0f, 360f, false, topLeft, arcSize,
                    style = Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot))),
                )
            }
            TaskStatus.Done -> {
                drawCircle(color)
                val s = this.size.minDimension
                drawLine(c.background, Offset(s * 0.28f, s * 0.52f), Offset(s * 0.44f, s * 0.68f), w * 1.3f, StrokeCap.Round)
                drawLine(c.background, Offset(s * 0.44f, s * 0.68f), Offset(s * 0.74f, s * 0.36f), w * 1.3f, StrokeCap.Round)
            }
        }
    }
}
