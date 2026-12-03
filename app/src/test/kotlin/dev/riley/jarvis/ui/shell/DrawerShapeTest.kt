package dev.riley.jarvis.ui.shell

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerShapeTest {
    private fun outline(progress: Float) =
        RoundedCornerShape(drawerCorner(progress)).createOutline(Size(1080f, 2370f), LayoutDirection.Ltr, Density(3f))

    /** The drawer's close spring dips just below 0 before it settles; that once crashed the app. */
    @Test
    fun closingSpringDipsBelowZero() {
        val anim = TargetBasedAnimation(spring<Float>(dampingRatio = 0.86f, stiffness = 420f), Float.VectorConverter, 1f, 0f)
        val lowest = (0..anim.durationNanos step 4_000_000L).minOf { anim.getValueFromNanos(it) }
        assertTrue("lowest was $lowest", lowest < 0f)
    }

    /** Why the dip mattered: Compose refuses a negative corner. */
    @Test(expected = IllegalArgumentException::class)
    fun negativeCornerThrows() {
        RoundedCornerShape((-0.03).dp).createOutline(Size(1080f, 2370f), LayoutDirection.Ltr, Density(3f))
    }

    @Test
    fun cornerIsNeverNegative() {
        for (p in listOf(-0.05f, -0.001f, 0f, 0.5f, 1f, 1.02f)) {
            assertTrue(drawerCorner(p) >= 0.dp)
            outline(p) // throws on a negative corner
        }
    }

    @Test
    fun cornerTracksProgress() {
        assertTrue(drawerCorner(0f) == 0.dp)
        assertTrue(drawerCorner(1f) == 6.dp)
    }
}
