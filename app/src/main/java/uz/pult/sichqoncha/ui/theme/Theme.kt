package uz.pult.sichqoncha.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import uz.pult.sichqoncha.data.ThemeMode

/** Colours of the app icon: a navy remote with an amber pointer. They stay the same in both themes. */
object Brand {
    val Navy = Color(0xFF151B3D)
    val NavyRaised = Color(0xFF242C5A)
    val OnNavy = Color(0xFFFFFFFF)
    val OnNavySoft = Color(0xFFB4BCE6)
    val Amber = Color(0xFFFFB52E)
    val OnAmber = Color(0xFF2A1A00)
    val Green = Color(0xFF5FD38A)
}

/** Colours that Material has no place for. */
data class Extra(val good: Color, val waiting: Color, val card: Color)

private val LightExtra = Extra(good = Color(0xFF1C7A3B), waiting = Color(0xFF9A6300), card = Color.White)
private val DarkExtra = Extra(good = Color(0xFF6FDB97), waiting = Color(0xFFFFC65C), card = Color(0xFF1A2036))

val LocalExtra = staticCompositionLocalOf { LightExtra }

private val Light = lightColorScheme(
    primary = Color(0xFF3446B8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFE3FF),
    onPrimaryContainer = Color(0xFF0B1557),
    secondary = Color(0xFF555B78),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E8F5),
    onSecondaryContainer = Color(0xFF1B2033),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEBC4),
    onTertiaryContainer = Color(0xFF3A2600),
    background = Color(0xFFF3F4F9),
    onBackground = Color(0xFF1B2033),
    surface = Color(0xFFF3F4F9),
    onSurface = Color(0xFF1B2033),
    surfaceVariant = Color(0xFFE5E8F2),
    onSurfaceVariant = Color(0xFF545A74),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE5E8F2),
    outline = Color(0xFF7A8099),
    outlineVariant = Color(0xFFD6DAE8),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFCE1DE),
    onErrorContainer = Color(0xFF5A0F0A)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB9C3FF),
    onPrimary = Color(0xFF14205E),
    primaryContainer = Color(0xFF303F9A),
    onPrimaryContainer = Color(0xFFE2E6FF),
    secondary = Color(0xFFC1C6DE),
    onSecondary = Color(0xFF2A3048),
    secondaryContainer = Color(0xFF2B3250),
    onSecondaryContainer = Color(0xFFE4E7F6),
    tertiary = Color(0xFFFFC65C),
    onTertiary = Color(0xFF3F2B00),
    tertiaryContainer = Color(0xFF4B3808),
    onTertiaryContainer = Color(0xFFFFE6B4),
    background = Color(0xFF0E1222),
    onBackground = Color(0xFFE6E8F3),
    surface = Color(0xFF0E1222),
    onSurface = Color(0xFFE6E8F3),
    surfaceVariant = Color(0xFF262D47),
    onSurfaceVariant = Color(0xFFB3B9D1),
    surfaceContainerLowest = Color(0xFF0A0D1A),
    surfaceContainerLow = Color(0xFF1A2036),
    surfaceContainer = Color(0xFF1A2036),
    surfaceContainerHigh = Color(0xFF20273F),
    surfaceContainerHighest = Color(0xFF262D47),
    outline = Color(0xFF858CA8),
    outlineVariant = Color(0xFF333B58),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F130C),
    errorContainer = Color(0xFF6B1E17),
    onErrorContainer = Color(0xFFFFDAD5)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val Base = Typography()
private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em),
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.copy(letterSpacing = 0.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun PultTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
    }
    CompositionLocalProvider(LocalExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, typography = AppTypography, content = content)
    }
}
