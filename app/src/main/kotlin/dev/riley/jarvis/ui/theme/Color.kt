package dev.riley.jarvis.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

/**
 * The full Jarvis palette, "Chrome": zinc greys and brushed silver, with one accent as the highlight
 * (Riley's pick, Dec 1). The highlight colour is one [JarvisAccent]. Metal surfaces are drawn as a top-to-bottom shine between a Top and a
 * Bottom colour, see [metal]. Dark only for now.
 * Every colour on screen comes from here, so a light theme later is one new instance.
 */
@Immutable
data class JarvisColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfacePressed: Color,
    val outline: Color,
    val outlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val userBubble: Color,
    val assistantBubble: Color,
    val link: Color,
    val danger: Color,
    val statusNeedsInput: Color,
    val statusReady: Color,
    val statusWorking: Color,
    val statusWaiting: Color,
    val switchTrackOn: Color,
    val switchThumbOn: Color,
    val switchTrackOff: Color,
    val switchThumbOff: Color,
    val heroCard: Color,
    val heroCardOutline: Color,
    val heroDoc: Color,
    val heroDocLine: Color,
    val online: Color,
    /** The hub banner's dot while it reconnects: blue for the first second, rose until three seconds. Red is [danger]. */
    val statusLinkBlue: Color,
    val statusLinkRose: Color,
    /** Background of bottom sheets, a step lighter than the page so the sheet edge reads. */
    val sheet: Color,
    /** Dim layer behind sheets and the open drawer. */
    val scrim: Color,
    /** Dark steel: icon buttons, the bottom bar, the avatar. */
    val steelTop: Color,
    val steelBottom: Color,
    /** Raised panels: Jarvis's bubbles, the message box, cards, tiles. */
    val panelTop: Color,
    val panelBottom: Color,
    /** Brushed silver: your bubbles, send and the other primary buttons. */
    val chromeTop: Color,
    val chromeBottom: Color,
    /** Text and icons on silver. */
    val onChrome: Color,
    /** The accent outline on a button that should stand out from the box it sits in. */
    val accentEdge: Color,
    /** The accent these colours were built from, for the few places that paint its gradient. */
    val accentSpec: JarvisAccent,
    /** Teal-green colour for Health items on Schedule and Health timeline (never orange/amber). */
    val health: Color = Color(0xFF5FA896),
)

/**
 * The app's one highlight colour. Everything that "lights up" (the orb, the voice waveform,
 * links, the cursor, the on-switch, the Add to chat edge) reads from here, so trying another
 * accent is a one-line change to [CurrentAccent].
 */
@Immutable
data class JarvisAccent(
    val name: String,
    /** Fills and icons: the orb, waveforms, the cursor. */
    val main: Color,
    /** Outlines and small solid marks: the Add to chat edge, the switch thumb. */
    val edge: Color,
    /** Small text in the accent, such as links; must stay readable on the panel grey. */
    val text: Color,
    /** Bars and marks drawn on top of [main]. */
    val onAccent: Color,
    /** Marks that sit on light silver, such as the switch thumb on its silver track. */
    val onSilver: Color = edge,
    /** When set, the orb and waveforms are painted as this left-to-right blend instead of [main]. */
    val gradient: List<Color>? = null,
    /** When set, accent outlines use this blend instead of [edge]. */
    val edgeGradient: List<Color>? = null,
) {
    val brush: Brush get() = gradient?.let { Brush.horizontalGradient(it) } ?: SolidColor(main)
    val edgeBrush: Brush get() = edgeGradient?.let { Brush.horizontalGradient(it) } ?: SolidColor(edge)
    /** The same gradient run top to bottom, for a thin vertical edge. */
    val verticalBrush: Brush get() = gradient?.let { Brush.verticalGradient(it) } ?: SolidColor(main)
}

/** The accents Riley has seen as mockups (reference/accent-options.png). */
object Accents {
    val Blue = JarvisAccent("Blue", main = Color(0xFF60A5FA), edge = Color(0xFF3B82F6), text = Color(0xFF60A5FA), onAccent = Color(0xFFFFFFFF))
    /**
     * Riley's pick (Dec 1): purple to a welded-titanium tint. The gold end became rose on Dec 16
     * (no orange). Text uses the mid tone (4.5:1 on the panel grey). The Add to chat edge starts at a
     * lifted violet, because the deep purple is under 3:1 on steel. The switch thumb keeps the deep
     * purple, which reads on silver.
     */
    val Titanium = JarvisAccent(
        "Heat-tinted titanium",
        main = Color(0xFFA4808E),
        edge = Color(0xFFE58BB5),
        text = Color(0xFFA4808E),
        onAccent = Color(0xFF09090B),
        onSilver = Color(0xFF6E5BD0),
        gradient = listOf(Color(0xFF6E5BD0), Color(0xFFE58BB5)),
        edgeGradient = listOf(Color(0xFF8A7AE0), Color(0xFFE58BB5)),
    )
    val Verdigris = JarvisAccent("Verdigris", main = Color(0xFF5FA896), edge = Color(0xFF4A8F7E), text = Color(0xFF5FA896), onAccent = Color(0xFF09090B))
    val Thermal = JarvisAccent("Thermal camera", main = Color(0xFFE8467C), edge = Color(0xFFD63A6E), text = Color(0xFFE8467C), onAccent = Color(0xFF09090B))
    val Phosphor = JarvisAccent("Oscilloscope phosphor", main = Color(0xFF6BF178), edge = Color(0xFF4ED65C), text = Color(0xFF6BF178), onAccent = Color(0xFF09090B))
}

/** The accent in use. Change this one line to try another. */
val CurrentAccent: JarvisAccent = Accents.Titanium

fun chromeColors(accent: JarvisAccent) = JarvisColors(
    accentSpec = accent,
    background = Color(0xFF0A0A0B),
    surface = Color(0xFF18181B),
    surfaceRaised = Color(0xFF27272A),
    surfacePressed = Color(0xFF3F3F46),
    outline = Color(0xFF303036),
    outlineStrong = Color(0xFF52525B),
    textPrimary = Color(0xFFFAFAFA),
    textSecondary = Color(0xFFA1A1AA),
    textTertiary = Color(0xFF71717A),
    accent = accent.main,
    onAccent = accent.onAccent,
    userBubble = Color(0xFFD4D4D8),
    assistantBubble = Color(0xFF1F1F23),
    link = accent.text,
    danger = Color(0xFFF87171),
    statusNeedsInput = Color(0xFF38BDF8),
    statusReady = Color(0xFF4ADE80),
    statusWorking = accent.main,
    statusWaiting = Color(0xFFA1A1AA),
    switchTrackOn = Color(0xFFD4D4D8),
    switchThumbOn = accent.onSilver,
    switchTrackOff = Color(0xFF3F3F46),
    switchThumbOff = Color(0xFFA1A1AA),
    heroCard = Color(0xFF1A181D),
    heroCardOutline = Color(0xFF36303C),
    heroDoc = Color(0xFF221E27),
    heroDocLine = accent.main,
    online = Color(0xFF4ADE80),
    statusLinkBlue = Color(0xFF3B82F6),
    statusLinkRose = Color(0xFFE58BB5),
    sheet = Color(0xFF111113),
    scrim = Color(0xFF000000),
    steelTop = Color(0xFF2E2E33),
    steelBottom = Color(0xFF1A1A1D),
    panelTop = Color(0xFF232327),
    panelBottom = Color(0xFF18181B),
    chromeTop = Color(0xFFF4F4F5),
    chromeBottom = Color(0xFFA1A1AA),
    onChrome = Color(0xFF09090B),
    accentEdge = accent.edge,
    health = Color(0xFF5FA896),
)

val DarkJarvisColors = chromeColors(CurrentAccent)

/** A vertical shine from [top] to [bottom], which is what makes a flat colour read as metal. */
fun metal(top: Color, bottom: Color): Brush = Brush.verticalGradient(listOf(top, bottom))
