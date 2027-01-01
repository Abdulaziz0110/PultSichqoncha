package uz.pult.sichqoncha.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import uz.pult.engine.MouseButton
import uz.pult.engine.ScreenView
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.theme.Brand

private const val LONG_PRESS_MS = 480L
private const val PINCH_START = 0.06f
private const val SHARP_WIDTH = 1920
private const val DEFAULT_RATIO = 16f / 9f

/** The computer screen on the phone: touch works where the finger lands. */
@Composable
fun ScreenPanel(vm: MainViewModel, haptics: Boolean, immersive: Boolean, onImmersive: () -> Unit, modifier: Modifier = Modifier) {
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    if (info?.hasScreen != true) {
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val old = link.connected && link.kind != LinkKind.BLUETOOTH && info == null
            NoteCard(stringResource(if (old) R.string.screen_old_program else R.string.screen_needs_program), Tone.WAIT)
            if (old) SendWay(vm, hasProgram = true)
        }
        return
    }
    var typing by rememberSaveable { mutableStateOf(false) }
    if (immersive) {
        Box(modifier) {
            LiveScreen(vm, haptics, Modifier.fillMaxSize())
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverlayButton(R.drawable.ic_keyboard, stringResource(if (typing) R.string.typing_hide else R.string.typing_show)) { typing = !typing }
                OverlayButton(R.drawable.ic_fullscreen_exit, stringResource(R.string.screen_exit_full), onImmersive)
            }
            if (typing) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .imePadding(),
                    color = MaterialTheme.colorScheme.background
                ) { LiveTextField(vm, autoFocus = true, modifier = Modifier.padding(8.dp)) }
            }
        }
        return
    }
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Box(modifier.padding(8.dp)) {
            LiveScreen(vm, haptics, Modifier.fillMaxSize().clip(MaterialTheme.shapes.small))
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                OverlayButton(R.drawable.ic_fullscreen, stringResource(R.string.screen_full), onImmersive)
            }
        }
        return
    }
    Column(
        modifier = modifier
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val picture = vm.screen.collectAsStateWithLifecycle().value.bitmap
        LiveScreen(
            vm,
            haptics,
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (picture == null) DEFAULT_RATIO else (picture.width.toFloat() / picture.height).coerceIn(1f, 2.4f))
                .clip(MaterialTheme.shapes.small)
        )
        if (typing) LiveTextField(vm, autoFocus = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton(
                stringResource(if (typing) R.string.typing_hide_short else R.string.typing_short),
                { typing = !typing },
                Modifier.weight(1f),
                R.drawable.ic_keyboard
            )
            SoftButton(stringResource(R.string.screen_full), onImmersive, Modifier.weight(1f), R.drawable.ic_fullscreen)
        }
        // Exact work is easier with the touchpad below the picture; the pointer is visible in the picture.
        TouchSurface(
            onFrame = { points, timeMs -> vm.onTouch(points, timeMs) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            hint = R.string.screen_hint
        )
        MouseButtons(
            vm,
            haptics,
            Modifier
                .fillMaxWidth()
                .height(56.dp),
            middle = false
        )
    }
}

@Composable
private fun OverlayButton(icon: Int, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.small, color = Brand.Navy.copy(alpha = 0.78f), contentColor = Brand.OnNavy) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            modifier = Modifier
                .padding(12.dp)
                .size(24.dp)
        )
    }
}

@Composable
private fun LiveScreen(vm: MainViewModel, haptics: Boolean, modifier: Modifier) {
    val state by vm.screen.collectAsStateWithLifecycle()
    val feedback = LocalHapticFeedback.current
    val bitmap = state.bitmap
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    var view by remember { mutableStateOf(ScreenView(0f, 0f, 0, 0)) }
    val current by rememberUpdatedState(view)
    val viewWidth = view.viewWidth.toInt()
    // More detail is asked for only while the picture is enlarged.
    val wantedWidth = if (view.zoom > 1.4f) SHARP_WIDTH else viewWidth.coerceIn(640, 1280)

    LaunchedEffect(bitmap?.width, bitmap?.height) {
        if (bitmap != null) view = view.copy(pictureWidth = bitmap.width, pictureHeight = bitmap.height).transform(0f, 0f, 1f, 0f, 0f)
    }
    DisposableEffect(Unit) {
        onDispose { vm.screenClosed() }
    }
    LaunchedEffect(viewWidth > 0, wantedWidth) {
        if (viewWidth > 0) vm.watchScreen(wantedWidth)
    }

    var scrollRest by remember { mutableFloatStateOf(0f) }
    Box(
        modifier = modifier
            .background(Color.Black)
            .onSizeChanged { size ->
                view = view.copy(viewWidth = size.width.toFloat(), viewHeight = size.height.toFloat()).transform(0f, 0f, 1f, 0f, 0f)
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                val notch = 26.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val start = down.position
                    var last = start
                    var dragging = false
                    var fingers = 1
                    var pinched = false
                    var zoomed = 1f
                    var finished = false
                    // Until the finger moves or a second one lands it may become a tap or a long press.
                    val quick = withTimeoutOrNull(LONG_PRESS_MS) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) return@withTimeoutOrNull true
                            fingers = pressed.size
                            last = pressed[0].position
                            if (fingers > 1 || (last - start).getDistance() > slop) return@withTimeoutOrNull false
                        }
                        @Suppress("UNREACHABLE_CODE")
                        false
                    }
                    if (quick == true) {
                        current.toScreen(start.x, start.y)?.let { vm.clickAt(it, MouseButton.LEFT) }
                        finished = true
                    } else if (quick == null) {
                        current.toScreen(start.x, start.y)?.let {
                            if (haptics) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.clickAt(it, MouseButton.RIGHT)
                        }
                        finished = true
                        waitUntilAllUp()
                    } else if (fingers == 1) {
                        current.toScreen(start.x, start.y)?.let {
                            vm.moveTo(it)
                            vm.buttonDown(MouseButton.LEFT)
                            dragging = true
                        }
                    }
                    try {
                        while (!finished) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            for (change in event.changes) change.consume()
                            if (pressed.isEmpty()) break
                            if (pressed.size == 1 && dragging) {
                                current.toScreenClamped(pressed[0].position.x, pressed[0].position.y)?.let { vm.moveTo(it) }
                            } else if (pressed.size >= 2) {
                                if (dragging) {
                                    vm.buttonUp(MouseButton.LEFT)
                                    dragging = false
                                }
                                val factor = event.calculateZoom()
                                val pan = event.calculatePan()
                                val center = event.calculateCentroid(useCurrent = false)
                                zoomed *= factor
                                if (abs(zoomed - 1f) > PINCH_START) pinched = true
                                if (center != Offset.Unspecified && (pinched || current.zoom > 1f)) {
                                    view = current.transform(center.x, center.y, factor, pan.x, pan.y)
                                } else {
                                    scrollRest += pan.y / notch
                                    val notches = scrollRest.toInt()
                                    scrollRest -= notches
                                    vm.scrollBy(notches)
                                }
                            }
                        }
                    } finally {
                        if (dragging) vm.buttonUp(MouseButton.LEFT)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .clip(RectangleShape)
            ) {
                drawImage(
                    image = image,
                    dstOffset = IntOffset(view.left.roundToInt(), view.top.roundToInt()),
                    dstSize = IntSize(view.shownWidth.roundToInt(), view.shownHeight.roundToInt()),
                    filterQuality = FilterQuality.Medium
                )
            }
        }
        if (state.blocked) {
            Text(
                stringResource(R.string.screen_blocked),
                modifier = Modifier
                    .padding(16.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(Brand.Navy.copy(alpha = 0.9f))
                    .padding(14.dp),
                color = Brand.OnNavy,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        } else if (image == null) {
            CircularProgressIndicator(color = Brand.Amber)
        }
    }
}

/** Eats the rest of a gesture that is already answered. */
private suspend fun AwaitPointerEventScope.waitUntilAllUp() {
    do {
        val event = awaitPointerEvent()
        for (change in event.changes) change.consume()
    } while (event.changes.any { it.pressed })
}
