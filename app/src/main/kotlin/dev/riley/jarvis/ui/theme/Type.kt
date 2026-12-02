package dev.riley.jarvis.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Named text styles, sized from the reference screenshots (1080 px wide phone). */
@Immutable
data class JarvisType(
    val screenTitle: TextStyle,
    val sectionTitle: TextStyle,
    val headerTitle: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val rowTitle: TextStyle,
    val rowSubtitle: TextStyle,
    val caption: TextStyle,
    val groupLabel: TextStyle,
    val navLabel: TextStyle,
    val cardTitle: TextStyle,
)

private val Sans = FontFamily.SansSerif

val DefaultJarvisType = JarvisType(
    screenTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp),
    sectionTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp),
    headerTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 23.sp),
    bodyStrong = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 23.sp),
    rowTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 22.sp),
    rowSubtitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp),
    caption = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp),
    groupLabel = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp),
    navLabel = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 14.sp),
    cardTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 19.sp, lineHeight = 24.sp),
)
