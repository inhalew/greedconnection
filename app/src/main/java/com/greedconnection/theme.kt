package com.greedconnection

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val googlesans = FontFamily(
    Font(R.font.googlesansregular, FontWeight.Normal),
    Font(R.font.googlesansmedium, FontWeight.Medium),
    Font(R.font.googlesanssemibold, FontWeight.SemiBold),
    Font(R.font.googlesansbold, FontWeight.Bold)
)

val cardradius = 16.dp
val controlradius = 12.dp
val outlinewidth = 1.75.dp
val cardborderwidth = 1.5.dp
val qrspinnercolor = Color(0xFF3A364E)
val qrink = 0xFF14131A.toInt()
val qrpaper = 0xFFFFFFFF.toInt()

private val lightcolors = lightColorScheme(
    primary = Color(0xFF3A364E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E1F5),
    onPrimaryContainer = Color(0xFF1A172B),
    secondary = Color(0xFF5D5B6B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E4EE),
    onSecondaryContainer = Color(0xFF1C1B26),
    background = Color(0xFFFAF9FC),
    onBackground = Color(0xFF19181D),
    surface = Color(0xFFFAF9FC),
    onSurface = Color(0xFF19181D),
    surfaceVariant = Color(0xFFEAE8F0),
    onSurfaceVariant = Color(0xFF585664),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F2F7),
    surfaceContainer = Color(0xFFEDECF3),
    surfaceContainerHigh = Color(0xFFE7E6EE),
    surfaceContainerHighest = Color(0xFFE1DFE8),
    outline = Color(0xFF747280),
    outlineVariant = Color(0xFFCAC7D4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private val darkcolors = darkColorScheme(
    primary = Color(0xFFCEC8E8),
    onPrimary = Color(0xFF231F36),
    primaryContainer = Color(0xFF38344E),
    onPrimaryContainer = Color(0xFFEBE7FA),
    secondary = Color(0xFFB8B5C6),
    onSecondary = Color(0xFF262432),
    secondaryContainer = Color(0xFF312F3D),
    onSecondaryContainer = Color(0xFFE6E4EE),
    background = Color(0xFF121216),
    onBackground = Color(0xFFEAE9EF),
    surface = Color(0xFF121216),
    onSurface = Color(0xFFEAE9EF),
    surfaceVariant = Color(0xFF282730),
    onSurfaceVariant = Color(0xFFABA9B6),
    surfaceContainerLowest = Color(0xFF0D0D10),
    surfaceContainerLow = Color(0xFF18181D),
    surfaceContainer = Color(0xFF1E1E25),
    surfaceContainerHigh = Color(0xFF272730),
    surfaceContainerHighest = Color(0xFF31303B),
    outline = Color(0xFF848291),
    outlineVariant = Color(0xFF3F3D4A),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

private val apptypography = Typography(
    displayLarge = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 44.sp, lineHeight = 50.sp),
    displayMedium = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 42.sp),
    displaySmall = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineLarge = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = googlesans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
)

@Composable
fun resolvedark(pref: themepref): Boolean {
    return when (pref) {
        themepref.system -> isSystemInDarkTheme()
        themepref.light -> false
        themepref.dark -> true
    }
}

@Composable
fun apptheme(darktheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darktheme) darkcolors else lightcolors,
        typography = apptypography,
        content = content
    )
}
