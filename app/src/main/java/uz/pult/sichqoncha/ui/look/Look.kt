package uz.pult.sichqoncha.ui.look

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.ThemeMode

/**
 * The look comes from an orange extension cord and the rubber keys of a remote: the header is the power strip, every
 * device is a socket in it, and the plug of the phone sits in the socket that is controlled.
 */
@Immutable
class Look(
    val dark: Boolean,
    /** Orange plastic of the power strip, and what is printed on it. */
    val strip: Color,
    val onStrip: Color,
    /** Sockets and grooves of the strip. */
    val stripDeep: Color,
    val body: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    /** A rubber key and its lower lip. */
    val key: Color,
    val keyEdge: Color,
    /** The rubber mat of the touchpad, also the panel under the lower keys. */
    val mat: Color,
    val matDot: Color,
    val matEdge: Color,
    val onMat: Color,
    val onMatMuted: Color,
    val good: Color,
    val onGood: Color,
    val bad: Color,
    val onBad: Color,
    val badSoft: Color,
    val onBadSoft: Color
) {
    val stripEdge: Color get() = if (dark) Color(0xFF8F3600) else Color(0xFFC24A00)

    /** Keys that lie on a plate of their own colour: a shade apart from it. */
    val plateKey: Color get() = if (dark) Color(0xFF3D444B) else Color(0xFFE4E8EB)
    val plateKeyEdge: Color get() = if (dark) Color(0xFF16191C) else Color(0xFFAFB8C0)
}

private val Ink = Color(0xFF17181A)

val LightLook = Look(
    dark = false,
    strip = Color(0xFFFF6A13), onStrip = Ink, stripDeep = Color(0xFFE25500),
    body = Color(0xFFE4E8EB), ink = Ink, muted = Color(0xFF50575E), line = Color(0xFFCAD0D6),
    key = Color(0xFFFCFDFD), keyEdge = Color(0xFFB9C1C8),
    mat = Color(0xFF2A2E33), matDot = Color(0xFF444B52), matEdge = Color(0xFF17191C), onMat = Color(0xFFF3F5F7), onMatMuted = Color(0xFFB4BCC4),
    good = Color(0xFF0E6B36), onGood = Color.White, bad = Color(0xFFBC1F1B), onBad = Color.White,
    badSoft = Color(0xFFFFDCD8), onBadSoft = Color(0xFF6E0F0B)
)

val DarkLook = Look(
    dark = true,
    strip = Color(0xFFF2620D), onStrip = Ink, stripDeep = Color(0xFFDE5600),
    body = Color(0xFF0E1012), ink = Color(0xFFF0F2F4), muted = Color(0xFFA9B1B9), line = Color(0xFF30363C),
    key = Color(0xFF2B3036), keyEdge = Color(0xFF15181B),
    mat = Color(0xFF191C1F), matDot = Color(0xFF363C43), matEdge = Color(0xFF2B3036), onMat = Color(0xFFF0F2F4), onMatMuted = Color(0xFFA9B1B9),
    good = Color(0xFF5FD98D), onGood = Color(0xFF06220F), bad = Color(0xFFFF8A80), onBad = Color(0xFF3B0503),
    badSoft = Color(0xFF4A1613), onBadSoft = Color(0xFFFFDAD5)
)

val LocalLook = staticCompositionLocalOf { LightLook }

/** True inside a plate. */
val LocalOnPlate = staticCompositionLocalOf { false }

private val Play = FontFamily(Font(R.font.play_400, FontWeight.Normal), Font(R.font.play_700, FontWeight.Bold))

/** Play looks like the print on keys of devices; its digits are equally wide. */
object Words {
    val number = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp)
    val code = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = 2.sp)
    val title = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp)
    val name = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 23.sp)
    val label = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = Play, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
    val small = TextStyle(fontFamily = Play, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp)
    val tiny = TextStyle(fontFamily = Play, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp)
}

object Shapes {
    val key = RoundedCornerShape(10.dp)
    val small = RoundedCornerShape(7.dp)
    val mat = RoundedCornerShape(16.dp)
    val strip = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
    val sheet = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
}

@Composable
fun PultLook(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val look = if (dark) DarkLook else LightLook
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            // The clock stands on the orange strip, the gesture bar on the dark panel.
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = false
            }
            // Older systems put a white film under the white navigation keys: there the bar is a part of the dark panel.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                window.navigationBarColor = look.mat.toArgb()
            }
        }
    }
    // Material is used only for its behaviour (ripples, text selection): it gets the same colours.
    val scheme = if (dark) {
        darkColorScheme(primary = look.strip, onPrimary = look.onStrip, background = look.body, onBackground = look.ink, surface = look.key, onSurface = look.ink, error = look.bad)
    } else {
        lightColorScheme(primary = look.strip, onPrimary = look.onStrip, background = look.body, onBackground = look.ink, surface = look.key, onSurface = look.ink, error = look.bad)
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLook provides look, LocalContentColor provides look.ink, LocalTextStyle provides Words.body, content = content)
    }
}
