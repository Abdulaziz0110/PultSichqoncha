package uz.pult.sichqoncha.ui.remote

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import uz.pult.engine.Keys
import uz.pult.engine.MouseButton
import uz.pult.engine.ScreenView
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.LocalTouch
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

private const val LONG_PRESS_MS = 480L
private const val PINCH_START = 0.06f
private const val SHARP_WIDTH = 1920
private const val DEFAULT_RATIO = 16f / 9f

/** The computer screen on the phone: touch works where the finger lands. */
@Composable
fun ScreenSection(vm: MainViewModel, onFull: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    var typing by rememberSaveable { mutableStateOf(false) }
    if (compact) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (typing) TypingField(vm, autoFocus = true)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveScreen(vm, Modifier.weight(1f).fillMaxHeight().clip(Shapes.key))
                Column(Modifier.width(62.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SignKey(R.drawable.ic_full, stringResource(R.string.screen_full), onFull, Modifier.fillMaxWidth().weight(1f))
                    SignKey(
                        R.drawable.ic_keyboard, stringResource(if (typing) R.string.typing_hide else R.string.typing_show), { typing = !typing },
                        Modifier.fillMaxWidth().weight(1f), if (typing) KeyKind.MAIN else KeyKind.PLAIN
                    )
                    SignKey(R.drawable.ic_enter, stringResource(R.string.k_enter), { vm.stroke(0, Keys.ENTER) }, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        val picture = vm.screen.collectAsStateWithLifecycle().value.bitmap
        LiveScreen(
            vm, Modifier
                .fillMaxWidth()
                .aspectRatio(if (picture == null) DEFAULT_RATIO else (picture.width.toFloat() / picture.height).coerceIn(1f, 2.4f))
                .clip(Shapes.key)
        )
        if (typing) TypingField(vm, autoFocus = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WordKey(stringResource(R.string.screen_type), { typing = !typing }, Modifier.weight(1f), if (typing) KeyKind.MAIN else KeyKind.PLAIN, R.drawable.ic_keyboard)
            WordKey(stringResource(R.string.screen_full), onFull, Modifier.weight(1f), icon = R.drawable.ic_full)
        }
        // Exact work is easier with the mat below the picture; the pointer is visible in the picture.
        Mat(vm::onTouch, stringResource(R.string.screen_hint), Modifier.weight(1f).fillMaxWidth())
        MouseButtons(vm, Modifier.fillMaxWidth().height(56.dp))
    }
}

/** Only the picture, over the whole phone held sideways. */
@Composable
fun FullScreen(vm: MainViewModel, onExit: () -> Unit, modifier: Modifier = Modifier) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Box(modifier.background(Color.Black)) {
        LiveScreen(vm, Modifier.fillMaxSize())
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SignKey(R.drawable.ic_keyboard, stringResource(if (typing) R.string.typing_hide else R.string.typing_show), { typing = !typing }, Modifier.size(50.dp), if (typing) KeyKind.MAIN else KeyKind.DARK)
            SignKey(R.drawable.ic_full_exit, stringResource(R.string.screen_exit_full), onExit, Modifier.size(50.dp), KeyKind.DARK)
        }
        if (typing) Box(
            Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .padding(8.dp)
        ) { TypingField(vm, autoFocus = true) }
    }
}

@Composable
private fun LiveScreen(vm: MainViewModel, modifier: Modifier) {
    val look = LocalLook.current
    val state by vm.screen.collectAsStateWithLifecycle()
    val feedback = LocalHapticFeedback.current
    val buzz = LocalTouch.current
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
    DisposableEffect(Unit) { onDispose { vm.screenClosed() } }
    LaunchedEffect(viewWidth > 0, wantedWidth) { if (viewWidth > 0) vm.watchScreen(wantedWidth) }
    var scrollRest by remember { mutableFloatStateOf(0f) }
    val name = stringResource(R.string.sec_screen)
    Box(
        modifier
            .background(Color.Black)
            .semantics { contentDescription = name }
            .onSizeChanged { size -> view = view.copy(viewWidth = size.width.toFloat(), viewHeight = size.height.toFloat()).transform(0f, 0f, 1f, 0f, 0f) }
            .pointerInput(buzz) {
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
                        var answer: Boolean? = null
                        while (answer == null) {
                            val pressed = awaitPointerEvent().changes.filter { it.pressed }
                            if (pressed.isEmpty()) answer = true else {
                                fingers = pressed.size
                                last = pressed[0].position
                                if (fingers > 1 || (last - start).getDistance() > slop) answer = false
                            }
                        }
                        answer
                    }
                    if (quick == true) {
                        current.toScreen(start.x, start.y)?.let { vm.clickAt(it, MouseButton.LEFT) }
                        finished = true
                    } else if (quick == null) {
                        current.toScreen(start.x, start.y)?.let {
                            if (buzz) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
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
        if (image != null) Canvas(
            Modifier
                .fillMaxSize()
                .clip(RectangleShape)
        ) {
            drawImage(
                image = image, dstOffset = IntOffset(view.left.roundToInt(), view.top.roundToInt()),
                dstSize = IntSize(view.shownWidth.roundToInt(), view.shownHeight.roundToInt()), filterQuality = FilterQuality.Medium
            )
        }
        val words = if (state.blocked) R.string.screen_blocked else if (image == null) R.string.screen_loading else null
        if (words != null) Text(
            stringResource(words), Modifier
                .padding(16.dp)
                .clip(Shapes.key)
                .background(look.matEdge.copy(alpha = 0.92f))
                .padding(14.dp),
            color = look.onMat, style = Words.body, textAlign = TextAlign.Center
        )
    }
}

/** Eats the rest of a gesture that is already answered. */
private suspend fun AwaitPointerEventScope.waitUntilAllUp() {
    do {
        val event = awaitPointerEvent()
        for (change in event.changes) change.consume()
    } while (event.changes.any { it.pressed })
}
