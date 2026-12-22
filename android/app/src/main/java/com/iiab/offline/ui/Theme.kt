package com.iiab.offline.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iiab.offline.R

// EVA-UI inspired tokens: zinc ground, hairline rules, amber live data, vermilion alarm.
val Ground = Color(0xFF09090B)
val Surface = Color(0xFF0F0F12)
val Surface2 = Color(0xFF18181B)
val CardHover = Color(0xFF141418)
val Line = Color(0x26FFFFFF)
val Line2 = Color(0x3DFFFFFF)
val Ink = Color(0xFFFAFAFA)
val Muted = Color(0xFF9F9FA9)
val Dim = Color(0xFF71717B)
val Amber = Color(0xFFD5B465)
val AmberDim = Color(0xFF8A733F)
val AmberDeep = Color(0xFF3A3120)
val Red = Color(0xFFE0361C)
val BlueLit = Color(0xFF8F9BDC)

val HostGrotesk = FontFamily(
    Font(R.font.host_grotesk, FontWeight.Normal),
    Font(R.font.host_grotesk, FontWeight.Medium),
    Font(R.font.host_grotesk, FontWeight.SemiBold),
    Font(R.font.host_grotesk, FontWeight.Bold)
)

val MonoFamily = FontFamily.Monospace

private val IiabColors = darkColorScheme(
    primary = Amber,
    onPrimary = Ground,
    secondary = Amber,
    onSecondary = Ground,
    background = Ground,
    onBackground = Ink,
    surface = Surface,
    onSurface = Ink,
    surfaceVariant = Surface2,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Red,
    onError = Ink
)

private val IiabTypography = Typography(
    bodyLarge = TextStyle(fontFamily = HostGrotesk, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = HostGrotesk, fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = HostGrotesk, fontSize = 11.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = HostGrotesk, fontSize = 10.sp, letterSpacing = 1.1.sp),
    titleLarge = TextStyle(fontFamily = HostGrotesk, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = HostGrotesk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
)

private val Zero = RoundedCornerShape(0.dp)
private val IiabShapes = Shapes(
    extraSmall = Zero,
    small = Zero,
    medium = Zero,
    large = Zero,
    extraLarge = Zero
)

@Composable
fun IiabTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IiabColors,
        typography = IiabTypography,
        shapes = IiabShapes,
        content = content
    )
}
