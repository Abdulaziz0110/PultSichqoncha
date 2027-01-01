package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uz.pult.engine.Keys
import uz.pult.engine.MouseButton
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Segments
import uz.pult.sichqoncha.ui.SoftButton

/** A key of the game pad; [usage] stays pressed as long as the finger is down. */
private class GameKey(val label: Int, val usage: Int, val icon: Int? = null)

private class Directions(val up: GameKey, val left: GameKey, val down: GameKey, val right: GameKey)

private val WASD = Directions(
    GameKey(R.string.game_w, Keys.W), GameKey(R.string.game_a, Keys.A), GameKey(R.string.game_s, Keys.S), GameKey(R.string.game_d, Keys.D)
)
private val ARROWS = Directions(
    GameKey(R.string.key_up, Keys.UP, R.drawable.ic_arrow_up),
    GameKey(R.string.key_left, Keys.LEFT, R.drawable.ic_arrow_left),
    GameKey(R.string.key_down, Keys.DOWN, R.drawable.ic_arrow_down),
    GameKey(R.string.key_right, Keys.RIGHT, R.drawable.ic_arrow_right)
)
private val LETTERS = listOf(
    GameKey(R.string.game_q, Keys.Q), GameKey(R.string.game_e, Keys.E), GameKey(R.string.game_r, Keys.R), GameKey(R.string.game_f, Keys.F)
)
private val CONTROLS = listOf(
    GameKey(R.string.game_shift, Keys.LEFT_SHIFT), GameKey(R.string.game_ctrl, Keys.LEFT_CTRL),
    GameKey(R.string.key_enter, Keys.ENTER, R.drawable.ic_enter), GameKey(R.string.key_esc, Keys.ESCAPE)
)
private val JUMP = GameKey(R.string.game_space, Keys.SPACE)

/** Direction keys, action keys and a look area for games on the computer. */
@Composable
fun GamePanel(vm: MainViewModel, haptics: Boolean, immersive: Boolean, onImmersive: () -> Unit, modifier: Modifier = Modifier) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val directions = if (mode == 0) WASD else ARROWS
    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    KeyLine(CONTROLS.take(2), vm, haptics, Modifier.width(DPAD_CELL * 3 + 16.dp))
                    DirectionPad(directions, vm, haptics, DPAD_CELL)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookArea(vm, Modifier.weight(1f).fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton(
                            stringResource(if (mode == 0) R.string.game_wasd else R.string.game_arrows),
                            { mode = 1 - mode },
                            Modifier.weight(1f)
                        )
                        SoftButton(
                            stringResource(if (immersive) R.string.screen_exit_full else R.string.screen_full),
                            onImmersive,
                            Modifier.weight(1f)
                        )
                    }
                }
                Column(Modifier.width(196.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyLine(CONTROLS.drop(2), vm, haptics)
                    KeyLine(LETTERS.take(2), vm, haptics)
                    KeyLine(LETTERS.drop(2), vm, haptics)
                    FireButtons(vm, haptics, Modifier.fillMaxWidth().height(60.dp))
                    GameButton(JUMP, vm, haptics, Modifier.fillMaxWidth().weight(1f))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segments(
                        listOf(stringResource(R.string.game_wasd) to null, stringResource(R.string.game_arrows) to null),
                        mode,
                        { mode = it },
                        Modifier.weight(1f)
                    )
                }
                LookArea(vm, Modifier.weight(1f).fillMaxWidth())
                KeyLine(CONTROLS, vm, haptics)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                    DirectionPad(directions, vm, haptics, 62.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KeyLine(LETTERS.take(2), vm, haptics)
                        KeyLine(LETTERS.drop(2), vm, haptics)
                        FireButtons(vm, haptics, Modifier.fillMaxWidth().height(54.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GameButton(JUMP, vm, haptics, Modifier.weight(1f).height(60.dp))
                    Key(
                        stringResource(R.string.game_sideways),
                        onImmersive,
                        Modifier.width(76.dp).height(60.dp),
                        R.drawable.ic_fullscreen
                    )
                }
            }
        }
    }
}

private val DPAD_CELL = 68.dp

@Composable
private fun DirectionPad(directions: Directions, vm: MainViewModel, haptics: Boolean, cell: Dp) {
    val side = Modifier.size(cell)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GameButton(directions.up, vm, haptics, side)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GameButton(directions.left, vm, haptics, side)
            GameButton(directions.down, vm, haptics, side)
            GameButton(directions.right, vm, haptics, side)
        }
    }
}

@Composable
private fun KeyLine(keys: List<GameKey>, vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (key in keys) {
            GameButton(
                key,
                vm,
                haptics,
                Modifier
                    .weight(1f)
                    .height(54.dp)
            )
        }
    }
}

@Composable
private fun GameButton(key: GameKey, vm: MainViewModel, haptics: Boolean, modifier: Modifier) {
    HoldButton(
        label = stringResource(key.label),
        haptics = haptics,
        onDown = { vm.holdKey(key.usage, true) },
        onUp = { vm.holdKey(key.usage, false) },
        modifier = modifier,
        icon = key.icon
    )
}

@Composable
private fun FireButtons(vm: MainViewModel, haptics: Boolean, modifier: Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, button) in listOf(R.string.game_mouse_left to MouseButton.LEFT, R.string.game_mouse_right to MouseButton.RIGHT)) {
            HoldButton(
                label = stringResource(label),
                haptics = haptics,
                onDown = { vm.buttonDown(button) },
                onUp = { vm.buttonUp(button) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun LookArea(vm: MainViewModel, modifier: Modifier) {
    TouchSurface(onFrame = { points, timeMs -> vm.onTouch(points, timeMs) }, modifier = modifier, hint = R.string.game_look)
}
