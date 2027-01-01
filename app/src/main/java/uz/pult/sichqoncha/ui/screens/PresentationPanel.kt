package uz.pult.sichqoncha.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.KeyAction
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.SoftButton

private val PREV_SLIDE = KeyAction(R.string.present_prev, 0, Keys.LEFT, icon = R.drawable.ic_arrow_left)
private val NEXT_SLIDE = KeyAction(R.string.present_next, 0, Keys.RIGHT, icon = R.drawable.ic_arrow_right)

private val PRESENT_ACTIONS = listOf(
    KeyAction(R.string.present_start, 0, Keys.F5),
    KeyAction(R.string.present_current, Modifiers.SHIFT, Keys.F5),
    KeyAction(R.string.present_end, 0, Keys.ESCAPE),
    KeyAction(R.string.present_black, 0, Keys.B),
    KeyAction(R.string.present_white, 0, Keys.W),
    KeyAction(R.string.present_laser, Modifiers.CTRL, Keys.L),
    KeyAction(R.string.present_first, 0, Keys.HOME),
    KeyAction(R.string.present_last, 0, Keys.END)
)

@Composable
fun PresentationPanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TalkTimer()
        // Forward is pressed far more often than back, so it is the larger one.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SlideKey(PREV_SLIDE, vm, haptics, primary = false, modifier = Modifier.weight(1f))
            SlideKey(NEXT_SLIDE, vm, haptics, primary = true, modifier = Modifier.weight(2f))
        }
        Hint(stringResource(R.string.present_volume_hint))
        KeyActionGrid(actions = PRESENT_ACTIONS, vm = vm, columns = 2, haptics = haptics, keyHeight = 52.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VolumeKeys(vm, haptics)
        }
    }
}

@Composable
private fun SlideKey(action: KeyAction, vm: MainViewModel, haptics: Boolean, primary: Boolean, modifier: Modifier) {
    val feedback = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = {
            if (haptics) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.sendAction(action)
        },
        modifier = modifier.height(220.dp),
        shape = MaterialTheme.shapes.large,
        color = if (primary) scheme.primary else scheme.secondaryContainer,
        contentColor = if (primary) scheme.onPrimary else scheme.onSecondaryContainer
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            Icon(painterResource(action.icon ?: R.drawable.ic_arrow_right), contentDescription = null, modifier = Modifier.size(if (primary) 56.dp else 40.dp))
            Text(stringResource(action.label), style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** How long the talk has been going on. */
@Composable
private fun TalkTimer() {
    var startedAt by rememberSaveable { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt) {
        while (startedAt != 0L) {
            now = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    val seconds = if (startedAt == 0L) 0L else ((now - startedAt) / 1000).coerceAtLeast(0L)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Hint(stringResource(R.string.present_timer))
                Text(
                    if (seconds >= 3600) {
                        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                    } else {
                        String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace
                )
            }
            SoftButton(
                stringResource(if (startedAt == 0L) R.string.present_timer_start else R.string.present_timer_reset),
                { startedAt = if (startedAt == 0L) SystemClock.elapsedRealtime() else 0L },
                icon = R.drawable.ic_timer
            )
        }
    }
}
