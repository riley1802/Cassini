package dev.riley.jarvis.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing

/**
 * One place for motion. Springs for anything the finger moves (they keep velocity and
 * never jump), short eased tweens for fades. Timings marked "measured" come from
 * frame-by-frame study of the reference screen recording.
 */
object JarvisMotion {
    /** Standard "emphasized decelerate" curve for things entering the screen. */
    val EnterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Things leaving the screen speed up as they go. */
    val ExitEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Tab indicator, drawer, sheets: quick, no visible bounce. */
    fun <T> settle(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.86f, stiffness = 420f)

    /** Small playful elements (FAB, orb appear): a hint of overshoot. */
    fun <T> bouncy(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)

    /** Press feedback: fast in, fast out. */
    fun <T> press(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.9f, stiffness = 1200f)

    /** Tab content swap: measured at about 0.27 s in the reference recording, decelerating. */
    const val TabSwitchMs = 270

    fun <T> tabSwitch(): FiniteAnimationSpec<T> = tween(durationMillis = TabSwitchMs, easing = EnterEasing)

    fun <T> fadeIn(durationMs: Int = 220, delayMs: Int = 0): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMs, delayMillis = delayMs, easing = EnterEasing)

    fun <T> fadeOut(durationMs: Int = 120): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMs, easing = ExitEasing)
}
