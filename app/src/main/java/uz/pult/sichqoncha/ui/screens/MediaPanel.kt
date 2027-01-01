package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.delay
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.Keys
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.KeyAction
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.SectionTitle

private val PREV = KeyAction(R.string.media_prev, 0, ConsumerKeys.PREV_TRACK, consumer = true, icon = R.drawable.ic_prev_track)
private val PLAY = KeyAction(R.string.media_play, 0, ConsumerKeys.PLAY_PAUSE, consumer = true, icon = R.drawable.ic_play_pause)
private val NEXT = KeyAction(R.string.media_next, 0, ConsumerKeys.NEXT_TRACK, consumer = true, icon = R.drawable.ic_next_track)
private val VOLUME_DOWN = KeyAction(R.string.media_vol_down, 0, ConsumerKeys.VOLUME_DOWN, consumer = true, icon = R.drawable.ic_volume_down)
private val VOLUME_UP = KeyAction(R.string.media_vol_up, 0, ConsumerKeys.VOLUME_UP, consumer = true, icon = R.drawable.ic_volume_up)
private val MUTE = KeyAction(R.string.media_mute, 0, ConsumerKeys.MUTE, consumer = true, icon = R.drawable.ic_volume_mute)

/** Keys of video players (YouTube and most desktop players). */
private val PLAYER = listOf(
    KeyAction(R.string.player_back, 0, Keys.LEFT, icon = R.drawable.ic_arrow_left, caption = true),
    KeyAction(R.string.player_space, 0, Keys.SPACE, icon = R.drawable.ic_play_pause, caption = true),
    KeyAction(R.string.player_forward, 0, Keys.RIGHT, icon = R.drawable.ic_arrow_right, caption = true),
    KeyAction(R.string.player_fullscreen, 0, Keys.F, icon = R.drawable.ic_fullscreen, caption = true),
    KeyAction(R.string.player_exit, 0, Keys.ESCAPE, icon = R.drawable.ic_fullscreen_exit, caption = true),
    KeyAction(R.string.media_stop, 0, ConsumerKeys.STOP, consumer = true, icon = R.drawable.ic_stop, caption = true)
)

private const val REPEAT_START_MS = 400L
private const val REPEAT_MS = 90L

@Composable
fun MediaPanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundKey(PREV, vm, haptics, 76.dp)
            RoundKey(PLAY, vm, haptics, 116.dp, primary = true)
            RoundKey(NEXT, vm, haptics, 76.dp)
        }
        Row(
            modifier = Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .height(72.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VolumeKeys(vm, haptics)
        }
        Hint(stringResource(R.string.media_hold_hint))
        SectionTitle(stringResource(R.string.player_title))
        KeyActionGrid(actions = PLAYER, vm = vm, columns = 3, haptics = haptics, keyHeight = 76.dp)
    }
}

/** Volume down, mute, volume up; the outer ones repeat while they are held. */
@Composable
fun RowScope.VolumeKeys(vm: MainViewModel, haptics: Boolean) {
    for (action in listOf(VOLUME_DOWN, MUTE, VOLUME_UP)) {
        RepeatKey(action, vm, haptics, repeat = action != MUTE, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RepeatKey(action: KeyAction, vm: MainViewModel, haptics: Boolean, repeat: Boolean, modifier: Modifier) {
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect
        vm.sendAction(action)
        if (!repeat) return@LaunchedEffect
        delay(REPEAT_START_MS)
        while (true) {
            vm.sendAction(action)
            delay(REPEAT_MS)
        }
    }
    HoldButton(
        label = stringResource(action.label),
        haptics = haptics,
        onDown = { held = true },
        onUp = { held = false },
        modifier = modifier.height(72.dp),
        icon = action.icon
    )
}

@Composable
private fun RoundKey(action: KeyAction, vm: MainViewModel, haptics: Boolean, side: Dp, primary: Boolean = false) {
    val feedback = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = {
            if (haptics) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.sendAction(action)
        },
        modifier = Modifier.size(side),
        shape = CircleShape,
        color = if (primary) scheme.primary else scheme.secondaryContainer,
        contentColor = if (primary) scheme.onPrimary else scheme.onSecondaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(action.icon ?: R.drawable.ic_play), contentDescription = stringResource(action.label), modifier = Modifier.size(side * 0.42f))
        }
    }
}
