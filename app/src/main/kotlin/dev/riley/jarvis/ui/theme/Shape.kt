package dev.riley.jarvis.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Shapes shared across the app (Riley's picks, Dec 1).
 * Boxes (bubbles, cards, the message box, sheets) have small 6 dp corners.
 * Buttons and the bottom bar are "Chamfer": corners cut off at an angle, like machined metal.
 * Toggles, status dots and the orb stay round.
 */
object JarvisShapes {
    private val box = 6.dp

    val bubble = RoundedCornerShape(box)
    val card = RoundedCornerShape(box)
    val field = RoundedCornerShape(box)
    val thumbnail = RoundedCornerShape(box)
    val sheet = RoundedCornerShape(topStart = box, topEnd = box)

    /** Icon buttons and the avatar: an octagon, each corner cut by 29% of the side. */
    val button = CutCornerShape(percent = 29)
    /** The bottom bar and the voice banner. */
    val bar = CutCornerShape(12.dp)
    /** The highlight behind the selected tab, one step inside [bar]. */
    val barIndicator = CutCornerShape(9.dp)
    /** Small text buttons and chips, such as Done. */
    val chip = CutCornerShape(8.dp)
    val voicePill = CutCornerShape(8.dp)
    /** The Schedule tab's Next up card: square on the left where the accent edge runs, chamfered on the right. */
    val nextUpCard = CutCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)

    /** Round, for things that stay round: switch tracks, sheet handles, sketch lines. */
    val pill = RoundedCornerShape(percent = 50)

    private val inner = 2.dp

    /** Shape for one row inside a grouped settings-style card. */
    fun groupItem(isFirst: Boolean, isLast: Boolean) = RoundedCornerShape(
        topStart = if (isFirst) box else inner,
        topEnd = if (isFirst) box else inner,
        bottomStart = if (isLast) box else inner,
        bottomEnd = if (isLast) box else inner,
    )
}
