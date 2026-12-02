package dev.riley.jarvis.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private val LocalJarvisColors = staticCompositionLocalOf { DarkJarvisColors }
private val LocalJarvisType = staticCompositionLocalOf { DefaultJarvisType }

/**
 * Everything on screen, text and spacing included, is drawn this much bigger than stock Android
 * sizes, so the app feels solid rather than fragile (Riley picked 8%, Dec 1).
 * Applied once, through the density, so every dp and sp scales together.
 */
const val UiScale = 1.08f

/** Access point for the design tokens: `JarvisTheme.colors.accent`, `JarvisTheme.type.body`. */
object JarvisTheme {
    val colors: JarvisColors
        @Composable @ReadOnlyComposable get() = LocalJarvisColors.current

    val type: JarvisType
        @Composable @ReadOnlyComposable get() = LocalJarvisType.current
}

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    val colors = DarkJarvisColors
    // Material 3 is only used for a few widgets (text fields, menus, ripples),
    // so its scheme is mapped onto the Jarvis palette.
    val scheme = darkColorScheme(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        background = colors.background,
        onBackground = colors.textPrimary,
        surface = colors.surface,
        onSurface = colors.textPrimary,
        surfaceVariant = colors.surfaceRaised,
        onSurfaceVariant = colors.textSecondary,
        surfaceContainer = colors.surfaceRaised,
        outline = colors.outlineStrong,
        error = colors.danger,
    )
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * UiScale, density.fontScale),
        LocalJarvisColors provides colors,
        LocalJarvisType provides DefaultJarvisType,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
