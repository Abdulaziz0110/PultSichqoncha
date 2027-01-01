package uz.pult.sichqoncha.ui.remote

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Cells
import uz.pult.sichqoncha.ui.look.Fit
import uz.pult.sichqoncha.ui.look.HoldKey
import uz.pult.sichqoncha.ui.look.Key
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

private val LIMITS = listOf(0, 5, 10, 15, 20, 45)

/** The next slide is pressed without looking, so it takes half of the page. */
@Composable
fun SlidesPage(vm: MainViewModel, onBack: () -> Unit) {
    var laser by remember { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(Unit) {
        vm.setControlVisible(true)
        view.keepScreenOn = true
        onDispose {
            vm.setControlVisible(false)
            view.keepScreenOn = false
        }
    }
    Page(stringResource(R.string.slides), onBack, scroll = false) {
        TalkClock()
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (laser) Mat(
                { points, time -> vm.onTouch(points, time) }, stringResource(R.string.slides_laser_hint), Modifier.weight(1f).fillMaxHeight()
            ) else {
                SlideKey(R.drawable.ic_left, R.string.slides_back, { vm.stroke(0, Keys.LEFT) }, Modifier.weight(1f).fillMaxHeight(), KeyKind.PLAIN)
                SlideKey(R.drawable.ic_right, R.string.slides_next, { vm.stroke(0, Keys.RIGHT) }, Modifier.weight(2.1f).fillMaxHeight(), KeyKind.MAIN)
            }
        }
        Cells(3, gap = 8.dp) {
            CaptionKey(R.drawable.ic_play, stringResource(R.string.slides_start), { vm.stroke(0, Keys.F5) })
            CaptionKey(R.drawable.ic_slides, stringResource(R.string.slides_here), { vm.stroke(Modifiers.SHIFT, Keys.F5) })
            CaptionKey(R.drawable.ic_stop, stringResource(R.string.slides_end), { vm.stroke(0, Keys.ESCAPE) })
            CaptionKey(R.drawable.ic_laser, stringResource(R.string.slides_laser), {
                // PowerPoint switches its laser pointer with Ctrl+L; the mat then moves it.
                laser = !laser
                vm.stroke(Modifiers.CTRL, Keys.L)
            }, kind = if (laser) KeyKind.MAIN else KeyKind.PLAIN)
            CaptionKey(R.drawable.ic_moon, stringResource(R.string.slides_black), { vm.stroke(0, Keys.B) })
            CaptionKey(R.drawable.ic_theme, stringResource(R.string.slides_white), { vm.stroke(0, Keys.W) })
        }
    }
}

@Composable
private fun SlideKey(icon: Int, name: Int, onClick: () -> Unit, modifier: Modifier, kind: KeyKind) {
    Key(onClick, modifier, kind) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Sign(icon, size = if (kind == KeyKind.MAIN) 72.dp else 44.dp)
            Fit(stringResource(name), Words.title, Modifier.padding(horizontal = 4.dp))
        }
    }
}

/** How long the talk has been going on; the phone buzzes when the planned time is over. */
@Composable
private fun TalkClock() {
    val look = LocalLook.current
    val feedback = LocalHapticFeedback.current
    var startedAt by rememberSaveable { mutableLongStateOf(0L) }
    var limit by rememberSaveable { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val seconds = if (startedAt == 0L) 0L else ((now - startedAt) / 1000).coerceAtLeast(0L)
    val over = limit > 0 && seconds >= limit * 60L
    LaunchedEffect(startedAt) {
        while (startedAt != 0L) {
            now = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    LaunchedEffect(over) {
        if (over) repeat(3) {
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(350)
        }
    }
    Plate(padding = 10.dp, color = if (over) look.badSoft else look.key) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Fit(
                if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60),
                Words.number, Modifier.weight(1f), color = if (over) look.onBadSoft else look.ink, align = TextAlign.Start
            )
            WordKey(
                if (limit == 0) stringResource(R.string.slides_no_limit) else stringResource(R.string.power_minutes, limit),
                { limit = LIMITS[(LIMITS.indexOf(limit) + 1) % LIMITS.size] }, icon = R.drawable.ic_timer
            )
            SignKey(
                if (startedAt == 0L) R.drawable.ic_play else R.drawable.ic_stop, stringResource(if (startedAt == 0L) R.string.slides_clock_start else R.string.slides_clock_reset),
                {
                    now = SystemClock.elapsedRealtime()
                    startedAt = if (startedAt == 0L) now else 0L
                }, Modifier.size(56.dp, 51.dp), KeyKind.DARK
            )
        }
    }
}

/** A key of the game pad; it stays pressed as long as the finger is down. */
private class GameKey(val label: String, val usage: Int, val icon: Int? = null)

private class Directions(val up: GameKey, val left: GameKey, val down: GameKey, val right: GameKey)

private val WASD = Directions(GameKey("W", Keys.W), GameKey("A", Keys.A), GameKey("S", Keys.S), GameKey("D", Keys.D))
private val ARROWS = Directions(
    GameKey("↑", Keys.UP, R.drawable.ic_up), GameKey("←", Keys.LEFT, R.drawable.ic_left),
    GameKey("↓", Keys.DOWN, R.drawable.ic_down), GameKey("→", Keys.RIGHT, R.drawable.ic_right)
)
private val LETTERS = listOf(GameKey("Q", Keys.Q), GameKey("E", Keys.E), GameKey("R", Keys.R), GameKey("F", Keys.F))
private val CONTROLS = listOf(GameKey("Shift", Keys.LEFT_SHIFT), GameKey("Ctrl", Keys.LEFT_CTRL), GameKey("Enter", Keys.ENTER, R.drawable.ic_enter), GameKey("Esc", Keys.ESCAPE))

/** Direction keys, action keys and a mat to look around for games on the computer. Made for the phone held sideways. */
@Composable
fun GamePage(vm: MainViewModel, onBack: () -> Unit) {
    var arrows by rememberSaveable { mutableStateOf(false) }
    val directions = if (arrows) ARROWS else WASD
    val look = LocalLook.current
    Box(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .background(look.body)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(10.dp)
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in CONTROLS.take(2)) Held(key, vm, Modifier.weight(1f).fillMaxHeight())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f))
                        Held(directions.up, vm, Modifier.weight(1f).fillMaxHeight(), KeyKind.DARK)
                        Box(Modifier.weight(1f))
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (key in listOf(directions.left, directions.down, directions.right)) Held(key, vm, Modifier.weight(1f).fillMaxHeight(), KeyKind.DARK)
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SignKey(R.drawable.ic_back, stringResource(R.string.back), onBack, Modifier.weight(1f).fillMaxHeight())
                    Key({ arrows = !arrows }, Modifier.weight(1.6f).fillMaxHeight()) { Text(if (arrows) "WASD" else "↑←↓→", style = Words.label, maxLines = 1) }
                }
                Mat(vm::onTouch, stringResource(R.string.game_look), Modifier.weight(1f).fillMaxWidth())
            }
            Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in CONTROLS.drop(2)) Held(key, vm, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.fillMaxWidth().weight(0.8f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in LETTERS) Held(key, vm, Modifier.weight(1f).fillMaxHeight())
                }
                MouseButtons(vm, Modifier.fillMaxWidth().weight(0.9f))
                Held(GameKey(stringResource(R.string.k_space), Keys.SPACE), vm, Modifier.fillMaxWidth().weight(1f), KeyKind.DARK)
            }
        }
    }
}

@Composable
private fun Held(key: GameKey, vm: MainViewModel, modifier: Modifier, kind: KeyKind = KeyKind.PLAIN) {
    HoldKey({ vm.holdKey(key.usage, true) }, { vm.holdKey(key.usage, false) }, key.label, modifier, kind) {
        if (key.icon != null) Sign(key.icon, size = 28.dp) else Text(key.label, style = if (key.label.length == 1) Words.title else Words.label)
    }
}
