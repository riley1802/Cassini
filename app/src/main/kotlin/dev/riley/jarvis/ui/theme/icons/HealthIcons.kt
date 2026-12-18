package dev.riley.jarvis.ui.theme.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object HealthIcons {
    /** Stroke heart + subtle pulse trace for the Health tab. */
    val HeartPulse: ImageVector by lazy { buildHeartPulse(filled = false) }
    val HeartPulseFilled: ImageVector by lazy { buildHeartPulse(filled = true) }

    /** A capsule pill on the diagonal, with the line across its middle. */
    val Pill: ImageVector by lazy {
        ImageVector.Builder(
            name = "Pill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            val stroke = SolidColor(Color.Black)
            path(
                stroke = stroke,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.38f, 13.38f)
                lineTo(13.38f, 6.38f)
                arcTo(3f, 3f, 0f, false, true, 17.62f, 10.62f)
                lineTo(10.62f, 17.62f)
                arcTo(3f, 3f, 0f, false, true, 6.38f, 13.38f)
                close()
                moveTo(9.88f, 9.88f)
                lineTo(14.12f, 14.12f)
            }
        }.build()
    }

    private fun buildHeartPulse(filled: Boolean): ImageVector = ImageVector.Builder(
        name = if (filled) "HeartPulseFilled" else "HeartPulse",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        val stroke = SolidColor(Color.Black)
        val fill = if (filled) SolidColor(Color.Black.copy(alpha = 0.22f)) else null
        path(
            fill = fill,
            stroke = stroke,
            strokeLineWidth = if (filled) 2.1f else 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(12f, 20.5f)
            lineTo(4.3f, 13.1f)
            curveTo(2.4f, 11.2f, 2.5f, 8.1f, 4.5f, 6.4f)
            curveTo(6.3f, 4.9f, 9.0f, 5.2f, 10.6f, 6.9f)
            lineTo(12f, 8.4f)
            lineTo(13.4f, 6.9f)
            curveTo(15.0f, 5.2f, 17.7f, 4.9f, 19.5f, 6.4f)
            curveTo(21.5f, 8.1f, 21.6f, 11.2f, 19.7f, 13.1f)
            close()
        }
        path(
            stroke = stroke,
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(6.5f, 12.2f)
            lineTo(9.2f, 12.2f)
            lineTo(10.7f, 9.6f)
            lineTo(13.1f, 14.8f)
            lineTo(14.8f, 12.2f)
            lineTo(17.5f, 12.2f)
        }
    }.build()
}
