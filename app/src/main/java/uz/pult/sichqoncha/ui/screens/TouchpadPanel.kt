package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uz.pult.engine.MouseButton
import uz.pult.engine.TouchPoint
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.theme.LocalExtra

@Composable
fun TouchpadPanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (typing) LiveTextField(vm, autoFocus = true)
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TouchSurface(
                onFrame = { points, timeMs -> vm.onTouch(points, timeMs) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            Column(
                modifier = Modifier
                    .width(52.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoundToggle(typing, { typing = !typing })
                ScrollStrip(
                    onScroll = { notches -> vm.scrollBy(notches) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
        MouseButtons(
            vm,
            haptics,
            Modifier
                .fillMaxWidth()
                .height(68.dp)
        )
    }
}

/** Left, middle and right mouse button; each can be held. */
@Composable
fun MouseButtons(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier, middle: Boolean = true) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HoldButton(
            label = stringResource(R.string.btn_left),
            haptics = haptics,
            onDown = { vm.buttonDown(MouseButton.LEFT) },
            onUp = { vm.buttonUp(MouseButton.LEFT) },
            modifier = Modifier
                .weight(2f)
                .fillMaxHeight()
        )
        if (middle) {
            HoldButton(
                label = stringResource(R.string.btn_middle),
                haptics = haptics,
                onDown = { vm.buttonDown(MouseButton.MIDDLE) },
                onUp = { vm.buttonUp(MouseButton.MIDDLE) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
        HoldButton(
            label = stringResource(R.string.btn_right),
            haptics = haptics,
            onDown = { vm.buttonDown(MouseButton.RIGHT) },
            onUp = { vm.buttonUp(MouseButton.RIGHT) },
            modifier = Modifier
                .weight(2f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun RoundToggle(on: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.size(52.dp),
        shape = MaterialTheme.shapes.small,
        color = if (on) scheme.primary else scheme.secondaryContainer,
        contentColor = if (on) scheme.onPrimary else scheme.onSecondaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_keyboard),
                contentDescription = stringResource(if (on) R.string.typing_hide else R.string.typing_show),
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
fun TouchSurface(onFrame: (List<TouchPoint>, Long) -> Unit, modifier: Modifier = Modifier, hint: Int = R.string.touchpad_hint) {
    val currentOnFrame by rememberUpdatedState(onFrame)
    var used by rememberSaveable { mutableStateOf(false) }
    val dot = MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val active = ArrayList<TouchPoint>(event.changes.size)
                    for (change in event.changes) {
                        if (change.pressed) {
                            active.add(TouchPoint(change.id.value.toInt(), change.position.x, change.position.y))
                        }
                    }
                    if (active.isNotEmpty()) used = true
                    val time = event.changes.firstOrNull()?.uptimeMillis ?: 0L
                    currentOnFrame(active, time)
                    for (change in event.changes) change.consume()
                }
            }
        },
        shape = MaterialTheme.shapes.large,
        color = LocalExtra.current.card
    ) {
        Box(contentAlignment = Alignment.Center) {
            DotField(dot, Modifier.fillMaxSize())
            // The explanation leaves after the first touch: from then on the surface is just a touchpad.
            if (!used) {
                Text(
                    text = stringResource(hint),
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Fine dots like the mat under a mouse: shows at once which part of the screen is the touchpad. */
@Composable
private fun DotField(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val step = 26.dp.toPx()
        val radius = 1.3.dp.toPx()
        val columns = (size.width / step).toInt()
        val rows = (size.height / step).toInt()
        val startX = (size.width - (columns - 1) * step) / 2f
        val startY = (size.height - (rows - 1) * step) / 2f
        for (row in 0 until rows) {
            for (column in 0 until columns) drawCircle(color, radius, Offset(startX + column * step, startY + row * step))
        }
    }
}

/** Vertical strip at the edge: drag up/down to scroll (like the edge of a laptop touchpad). */
@Composable
private fun ScrollStrip(onScroll: (Int) -> Unit, modifier: Modifier = Modifier) {
    val currentOnScroll by rememberUpdatedState(onScroll)
    val stepPx = with(LocalDensity.current) { 18.dp.toPx() }
    var rest by remember { mutableFloatStateOf(0f) }
    Surface(
        modifier = modifier.pointerInput(stepPx) {
            detectVerticalDragGestures(
                onDragEnd = { rest = 0f },
                onDragCancel = { rest = 0f }
            ) { change, dragAmount ->
                change.consume()
                rest += dragAmount
                val notches = (rest / stepPx).toInt()
                if (notches != 0) {
                    rest -= notches * stepPx
                    currentOnScroll(notches)
                }
            }
        },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_scroll), contentDescription = stringResource(R.string.scroll_strip), modifier = Modifier.size(26.dp))
        }
    }
}

/** A button that stays pressed on the computer as long as the finger is down. Several can be held together. */
@Composable
fun HoldButton(
    label: String,
    haptics: Boolean,
    onDown: () -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null
) {
    val currentDown by rememberUpdatedState(onDown)
    val currentUp by rememberUpdatedState(onUp)
    val feedback = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.pointerInput(haptics) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false).consume()
                pressed = true
                if (haptics) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                currentDown()
                try {
                    waitForUpOrCancellation()
                } finally {
                    pressed = false
                    currentUp()
                }
            }
        },
        shape = MaterialTheme.shapes.small,
        color = if (pressed) scheme.primary else scheme.secondaryContainer,
        contentColor = if (pressed) scheme.onPrimary else scheme.onSecondaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(28.dp))
            } else {
                Text(text = label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
        }
    }
}
