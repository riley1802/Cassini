package dev.riley.jarvis.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Thin outline icons drawn on a 24-unit grid, in the light-stroke style of the reference app.
 * Drawn for this project (no icon pack), so the look stays consistent and there is no
 * licence to track. Tint them with Icon(tint = ...).
 */
object JarvisIcons {
    private const val CIRCLE = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z"

    val Menu = stroke("Menu", "M5 7h14", "M5 12h11", "M5 17h7")
    val Close = stroke("Close", "M6 6l12 12", "M18 6L6 18")
    val Plus = stroke("Plus", "M12 5v14", "M5 12h14")
    /** A heavier plus for the Add to chat button, so it reads clearly against the message box. */
    val PlusBold = ImageVector.Builder("PlusBold", 24.dp, 24.dp, 24f, 24f).apply {
        strokePath("M12 5v14", width = 2.4f)
        strokePath("M5 12h14", width = 2.4f)
    }.build()
    val Check = stroke("Check", "M5 12.5l4.5 4.5L19 7.5")
    val ChevronRight = stroke("ChevronRight", "M9.5 6l6 6-6 6")
    val ChevronsUpDown = stroke("ChevronsUpDown", "M8 9.5l4-4 4 4", "M8 14.5l4 4 4-4")
    val ArrowUp = stroke("ArrowUp", "M12 19V5", "M5.5 11.5L12 5l6.5 6.5")
    val Search = stroke("Search", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z", "M20 20l-4-4")
    val Refresh = stroke("Refresh", "M20 12a8 8 0 1 1-2.35-5.65L20 8.5", "M20 3.5v5h-5")

    val Chat = stroke(
        "Chat",
        "M12 4c4.4 0 8 3.1 8 7s-3.6 7-8 7c-1.1 0-2.1-.2-3.1-.5L5 19.5l1.2-3.6C4.8 14.6 4 12.9 4 11c0-3.9 3.6-7 8-7z",
    )
    val ChatFilled = filled(
        "ChatFilled",
        "M12 4c4.4 0 8 3.1 8 7s-3.6 7-8 7c-1.1 0-2.1-.2-3.1-.5L5 19.5l1.2-3.6C4.8 14.6 4 12.9 4 11c0-3.9 3.6-7 8-7z",
    )
    val Tasks = stroke("Tasks", "M4 7l2.2 2.2L10.5 5", "M7 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z", "M13.5 7.5h7", "M13.5 17h7")
    val TasksFilled = ImageVector.Builder("TasksFilled", 24.dp, 24.dp, 24f, 24f).apply {
        strokePath("M4 7l2.2 2.2L10.5 5")
        strokePath("M13.5 7.5h7")
        strokePath("M13.5 17h7")
        fillPath("M7 14a3 3 0 1 0 0 6a3 3 0 1 0 0-6z")
    }.build()
    val Make = stroke(
        "Make",
        "M11.5 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5.5",
        "M18.2 3.3a2.1 2.1 0 0 1 3 3L12.5 15l-4 1 1-4z",
    )
    val MakeFilled = ImageVector.Builder("MakeFilled", 24.dp, 24.dp, 24f, 24f).apply {
        strokePath("M11.5 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5.5", width = 2.2f)
        fillPath("M18.2 3.3a2.1 2.1 0 0 1 3 3L12.5 15l-4 1 1-4z")
    }.build()
    val Laptop = stroke("Laptop", "M5.5 6.5a1 1 0 0 1 1-1h11a1 1 0 0 1 1 1v8.5h-13z", "M3 18.5h18")
    val Cloud = stroke("Cloud", "M7.5 18h9.5a4 4 0 0 0 .4-8A6 6 0 0 0 6.2 9.6 4.2 4.2 0 0 0 7.5 18z")

    val Mic = stroke("Mic", "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3z", "M19 11a7 7 0 0 1-14 0", "M12 18v3")
    val MicOff = stroke(
        "MicOff",
        "M15 10V6a3 3 0 0 0-5.7-1.3",
        "M9 9v2a3 3 0 0 0 5.1 2.1",
        "M19 11a7 7 0 0 1-1.1 3.8",
        "M5 11a7 7 0 0 0 11.6 5.3",
        "M12 18v3",
        "M3.5 3.5l17 17",
    )
    val Waveform = stroke("Waveform", "M3 11v2", "M7 8v8", "M11 4.5v15", "M15 8v8", "M19 11v2")

    val Bell = stroke("Bell", "M6 9.5a6 6 0 0 1 12 0c0 5.5 2.5 7 2.5 7h-17S6 15 6 9.5z", "M10.2 20a2 2 0 0 0 3.6 0")
    val Moon = stroke("Moon", "M20 14.5A8.5 8.5 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z")
    val Phone = stroke("Phone", "M8 3h8a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 16 21H8a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 8 3z")
    val Globe = stroke("Globe", CIRCLE, "M3 12h18", "M12 3c2.4 2.5 3.7 5.5 3.7 9s-1.3 6.5-3.7 9c-2.4-2.5-3.7-5.5-3.7-9S9.6 5.5 12 3z")
    val Location = stroke("Location", "M3.5 11L20.5 3.5 13 20.5l-2-7.5z")
    val Send = stroke("Send", "M21 3L10 14", "M21 3l-7 18-4-7-7-4z")
    val Info = stroke("Info", CIRCLE, "M12 11v5.5", "M12 7.8v.1")
    val Trash = stroke("Trash", "M4 7h16", "M9 7V4.5h6V7", "M6 7l1 13h10l1-13", "M10 11v5.5", "M14 11v5.5")
    val SignOut = stroke("SignOut", "M9 20H5.5a1.5 1.5 0 0 1-1.5-1.5v-13A1.5 1.5 0 0 1 5.5 4H9", "M15.5 16l4-4-4-4", "M19.5 12H9.5")
    val Speaker = stroke("Speaker", "M11 5L6.5 9H3.5v6h3l4.5 4z", "M15 9.2a4 4 0 0 1 0 5.6", "M17.8 6.5a8 8 0 0 1 0 11")
    val FastForward = stroke("FastForward", "M3.5 6l7.5 6-7.5 6z", "M12.5 6l7.5 6-7.5 6z")
    val Hand = stroke(
        "Hand",
        "M9 12V5.5a1.5 1.5 0 0 1 3 0V11",
        "M12 10.5V9a1.5 1.5 0 0 1 3 0v2",
        "M15 10.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-.8a6 6 0 0 1-5-2.7l-2-3.1a1.5 1.5 0 0 1 2.4-1.8L9 15",
    )
    val ShieldCheck = stroke("ShieldCheck", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", "M9 12l2.2 2.2L15.5 10")
    val Backspace = stroke("Backspace", "M9 6h11v12H9l-6-6z", "M12.5 9.5l5 5", "M17.5 9.5l-5 5")
    val Fingerprint = stroke(
        "Fingerprint",
        "M5.5 9.5a7 7 0 0 1 13 0",
        "M7.5 19a8 8 0 0 1-1.5-5a6 6 0 0 1 12 0v1",
        "M9.5 20a6 6 0 0 1-1-3.5V14a3.5 3.5 0 0 1 7 0v1.5",
        "M12 14v2.5c0 1.5.6 2.8 1.5 3.8",
    )
    val Lock = stroke("Lock", "M6 11h12v9.5H6z", "M8.5 11V8a3.5 3.5 0 0 1 7 0v3")
    val Grid = stroke("Grid", "M4.5 4.5h6v6h-6z", "M4.5 13.5h6v6h-6z", "M13.5 13.5h6v6h-6z", "M14.5 4.5h4v4h-4z")
    val Play = stroke("Play", CIRCLE, "M10 8.5l5.5 3.5-5.5 3.5z")
    val Doc = stroke("Doc", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5")
    val Diagram = stroke("Diagram", "M9.5 3.5h5v4h-5z", "M3.5 16.5h5v4h-5z", "M15.5 16.5h5v4h-5z", "M12 7.5v4.5", "M6 16.5V12h12v4.5")
    val Lightbulb = stroke(
        "Lightbulb",
        "M9 18h6",
        "M10 21h4",
        "M12 3a6 6 0 0 0-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0 0 12 3z",
    )
    val Layers = stroke("Layers", "M12 3.5l8.5 4.5-8.5 4.5L3.5 8z", "M3.5 12l8.5 4.5 8.5-4.5", "M3.5 16l8.5 4.5 8.5-4.5")
    val Cube = stroke("Cube", "M12 2.8l8.3 4.6v9.2L12 21.2l-8.3-4.6V7.4z", "M3.7 7.4L12 12l8.3-4.6", "M12 12v9.2")
    val Mail = stroke("Mail", "M4 6h16v12H4z", "M4 7l8 6 8-6")
    val Calendar = stroke("Calendar", "M4 6h16v14H4z", "M4 10h16", "M8 3.5v4", "M16 3.5v4")
    val Clock = stroke("Clock", CIRCLE, "M12 7.5V12l3 2")
    val ClockFilled = ImageVector.Builder("ClockFilled", 24.dp, 24.dp, 24f, 24f).apply {
        strokePath(CIRCLE, width = 2.2f)
        strokePath("M12 7.5V12l3 2", width = 2.2f)
    }.build()
    val Cards = stroke("Cards", "M7 6.5h11.5v13H7z", "M5.5 4.5H17v2")
    val CardsFilled = ImageVector.Builder("CardsFilled", 24.dp, 24.dp, 24f, 24f).apply {
        strokePath("M5.5 4.5H17v2", width = 2.2f)
        fillPath("M7 6.5h11.5v13H7z")
    }.build()
    val Flag = stroke("Flag", "M6 21V4", "M6 4.5h11l-2.5 4 2.5 4H6")
    val Camera = stroke("Camera", "M4 8h3l1.5-2h7L17 8h3v11H4z", "M12 10.5a3 3 0 1 0 0 6a3 3 0 1 0 0-6z")
}

private fun ImageVector.Builder.strokePath(d: String, width: Float = 1.7f) {
    addPath(
        pathData = addPathNodes(d),
        fill = null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}

private fun ImageVector.Builder.fillPath(d: String) {
    addPath(pathData = addPathNodes(d), fill = SolidColor(Color.White))
}

private fun stroke(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { strokePath(it) }
    }.build()

private fun filled(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { fillPath(it) }
    }.build()
