package uz.pult.sichqoncha.ui.remote

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uz.pult.engine.MouseButton
import uz.pult.engine.TouchPoint
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.QuickKey
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Fit
import uz.pult.sichqoncha.ui.look.Grid
import uz.pult.sichqoncha.ui.look.HoldKey
import uz.pult.sichqoncha.ui.look.Key
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Words

/** The touchpad with a wheel, five keys of the user's choice and the two mouse buttons. */
@Composable
fun MouseSection(vm: MainViewModel, modifier: Modifier = Modifier, compact: Boolean = false) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    var typing by rememberSaveable { mutableStateOf(false) }
    var changing by remember { mutableIntStateOf(-1) }
    val tv = link.kind == LinkKind.TV
    BoxWithConstraints(modifier) {
        // A small phone with its keyboard open has room only for the mat; a tap on it is a click.
        val tight = typing && maxHeight < 250.dp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (typing) TypingField(vm, autoFocus = true)
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Mat(
                    onFrame = vm::onTouch, hint = stringResource(if (tv) R.string.mouse_hint_tv else R.string.mouse_hint),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Column(
                    Modifier
                        .width(54.dp)
                        .fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SignKey(
                        R.drawable.ic_keyboard, stringResource(if (typing) R.string.typing_hide else R.string.typing_show), { typing = !typing },
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp), if (typing) KeyKind.MAIN else KeyKind.PLAIN
                    )
                    if (!tight) Wheel(
                        onScroll = vm::scrollBy, onPress = { vm.click(MouseButton.MIDDLE) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    if (!tight) AirKey(vm)
                }
            }
            if (!compact && !typing) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    settings.quickKeys.forEachIndexed { i, key ->
                        FaceKey(
                            key.face(), vm, Modifier
                                .weight(1f)
                                .height(51.dp), onLongClick = { changing = i }
                        )
                    }
                }
            }
            if (!tight) MouseButtons(
                vm, Modifier
                    .fillMaxWidth()
                    .height(if (compact) 52.dp else 64.dp)
            )
        }
    }
    Sheet(changing >= 0, { changing = -1 }, stringResource(R.string.quick_change)) {
        Grid(QuickKey.entries, 4) { key ->
            val face = key.face()
            Key(
                onClick = {
                    val at = changing
                    vm.updateSettings { s -> s.copy(quickKeys = s.quickKeys.mapIndexed { i, old -> if (i == at) key else old }) }
                    changing = -1
                },
                modifier = Modifier
                    .heightIn(min = 72.dp),
                kind = if (settings.quickKeys.getOrNull(changing) == key) KeyKind.MAIN else KeyKind.PLAIN,
                label = stringResource(face.name)
            ) { FaceContent(face, caption = true) }
        }
    }
}

/** A key with the sign or the name printed on it. */
@Composable
fun FaceKey(face: Face, vm: MainViewModel, modifier: Modifier = Modifier, kind: KeyKind = KeyKind.PLAIN, onLongClick: (() -> Unit)? = null, caption: Boolean = false) {
    Key({ face.press(vm) }, modifier, kind, label = stringResource(face.name), onLongClick = onLongClick) { FaceContent(face, caption) }
}

@Composable
private fun BoxScope.FaceContent(face: Face, caption: Boolean) {
    val name = stringResource(face.name)
    when {
        face.icon == null -> Fit(name, if (name.length > 7) Words.tiny else Words.label, Modifier.padding(horizontal = 3.dp), lines = 2)
        caption -> Column(Modifier.padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Sign(face.icon, size = 22.dp)
            Fit(name, Words.tiny, lines = 2)
        }
        else -> Sign(face.icon)
    }
}

/** Left and right mouse button; each can be held. */
@Composable
fun MouseButtons(vm: MainViewModel, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((button, name, weight) in listOf(Triple(MouseButton.LEFT, R.string.btn_left, 3f), Triple(MouseButton.RIGHT, R.string.btn_right, 2f))) {
            val text = stringResource(name)
            HoldKey(
                { vm.buttonDown(button) }, { vm.buttonUp(button) }, text, Modifier
                    .weight(weight)
                    .fillMaxHeight()
            ) { Text(text, style = Words.name) }
        }
    }
}

/** The rubber mat: every finger on it goes to the touchpad engine. */
@Composable
fun Mat(onFrame: (List<TouchPoint>, Long) -> Unit, hint: String, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val look = LocalLook.current
    val frame by rememberUpdatedState(onFrame)
    var used by rememberSaveable { mutableStateOf(false) }
    Box(
        modifier
            .clip(Shapes.mat)
            .background(look.mat)
            .border(2.dp, look.matEdge, Shapes.mat)
            .drawBehind {
                // Fine dots show at once which part of the screen is the touchpad.
                val step = 24.dp.toPx()
                val columns = (size.width / step).toInt()
                val rows = (size.height / step).toInt()
                val x = (size.width - (columns - 1) * step) / 2f
                val y = (size.height - (rows - 1) * step) / 2f
                for (r in 0 until rows) for (c in 0 until columns) drawCircle(look.matDot, 1.5.dp.toPx(), Offset(x + c * step, y + r * step))
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = ArrayList<TouchPoint>(event.changes.size)
                        for (change in event.changes) if (change.pressed) fingers.add(TouchPoint(change.id.value.toInt(), change.position.x, change.position.y))
                        if (fingers.isNotEmpty()) used = true
                        frame(fingers, event.changes.firstOrNull()?.uptimeMillis ?: 0L)
                        for (change in event.changes) change.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // The words leave with the first touch: from then on the mat is just a mat.
        if (!used) Fit(hint, Words.body, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), lines = 2, color = look.onMatMuted)
        content()
    }
}

/** A ribbed wheel at the edge: rolling it scrolls, pressing it is the middle button. */
@Composable
fun Wheel(onScroll: (Int) -> Unit, onPress: () -> Unit, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val scroll by rememberUpdatedState(onScroll)
    val press by rememberUpdatedState(onPress)
    val step = with(LocalDensity.current) { 18.dp.toPx() }
    var rest by remember { mutableFloatStateOf(0f) }
    var turned by remember { mutableFloatStateOf(0f) }
    val name = stringResource(R.string.wheel)
    Box(
        modifier
            .semantics {
                contentDescription = name
                onClick {
                    press()
                    true
                }
            }
            .clip(Shapes.key)
            .background(look.mat)
            .border(2.dp, look.matEdge, Shapes.key)
            .pointerInput(Unit) { detectTapGestures { press() } }
            .pointerInput(step) {
                detectVerticalDragGestures(onDragEnd = { rest = 0f }, onDragCancel = { rest = 0f }) { change, amount ->
                    change.consume()
                    rest += amount
                    turned += amount
                    val notches = (rest / step).toInt()
                    if (notches != 0) {
                        rest -= notches * step
                        scroll(notches)
                    }
                }
            }
            .drawBehind {
                val pad = 9.dp.toPx()
                val gap = 13.dp.toPx()
                val h = 5.dp.toPx()
                clipRect(0f, pad, size.width, size.height - pad) {
                    var y = pad - gap + ((turned % gap) + gap) % gap
                    while (y < size.height) {
                        // Ribs near the ends turn away: they look narrower and darker.
                        val middle = 1f - kotlin.math.abs(y - size.height / 2) / (size.height / 2)
                        val inset = pad + (1f - middle).coerceIn(0f, 1f) * 5.dp.toPx()
                        drawRoundRect(
                            androidx.compose.ui.graphics.lerp(look.matDot, if (look.dark) Color(0xFF8C959E) else Color(0xFF9AA3AC), middle.coerceIn(0f, 1f)),
                            Offset(inset, y), Size(size.width - 2 * inset, h), CornerRadius(h / 2)
                        )
                        y += gap
                    }
                }
            }
    )
}

/** Hold it and wave the phone like a pointer. Phones without a gyroscope do not show it. */
@Composable
private fun AirKey(vm: MainViewModel) {
    val context = LocalContext.current
    val sensors = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val gyro = remember { sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } ?: return
    DisposableEffect(sensors, gyro) {
        var last = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (last != 0L) vm.onGyro(event.values[0], event.values[2], (event.timestamp - last) / 1_000_000_000f)
                last = event.timestamp
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors?.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            sensors?.unregisterListener(listener)
            vm.setAirActive(false)
        }
    }
    HoldKey(
        { vm.setAirActive(true) }, { vm.setAirActive(false) }, stringResource(R.string.air_hold), Modifier
            .fillMaxWidth()
            .height(74.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Sign(R.drawable.ic_air, size = 26.dp)
            Text(stringResource(R.string.air_short), style = Words.tiny, maxLines = 1)
        }
    }
}

/** A key that repeats while it is held, like the volume keys of a remote. */
@Composable
fun RepeatKey(onPress: () -> Unit, label: String, modifier: Modifier = Modifier, kind: KeyKind = KeyKind.PLAIN, content: @Composable BoxScope.() -> Unit) {
    val press by rememberUpdatedState(onPress)
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect
        delay(400)
        while (true) {
            press()
            delay(95)
        }
    }
    HoldKey({ press(); held = true }, { held = false }, label, modifier, kind, content = content)
}
