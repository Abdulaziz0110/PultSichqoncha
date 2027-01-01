package uz.pult.sichqoncha.ui.look

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import uz.pult.sichqoncha.R

/** A page over the remote: a short strip with its name, the content under it. */
@Composable
fun Page(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, scroll: Boolean = true, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    Column(
        modifier
            .fillMaxSize()
            .background(look.body)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(look.strip, Shapes.strip)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroovedButton(R.drawable.ic_back, stringResource(R.string.back), onBack)
            Spacer(Modifier.size(12.dp))
            Text(
                title, Modifier
                    .weight(1f)
                    .semantics { heading() },
                color = look.onStrip, style = Words.title, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            actions()
        }
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxSize()
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

/** A round button sunk into the strip. */
@Composable
fun GroovedButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp) {
    val look = LocalLook.current
    val tick = touch()
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(look.stripDeep)
            .clickable(role = Role.Button, onClickLabel = label) { tick(); onClick() },
        contentAlignment = Alignment.Center
    ) { Sign(icon, size = 24.dp, tint = look.onStrip, label = label) }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 2.dp, top = 10.dp, bottom = 2.dp).semantics { heading() }, color = LocalLook.current.ink, style = Words.name)
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = LocalLook.current.muted) {
    Text(text, modifier, color = color, style = Words.small)
}

/** A plate that holds rows or other content. */
@Composable
fun Plate(modifier: Modifier = Modifier, color: Color = LocalLook.current.key, padding: Dp = 14.dp, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Shapes.key)
            .background(color)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) { CompositionLocalProvider(LocalOnPlate provides true) { content() } }
}

/** One line of a list. */
@Composable
fun Line(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    note: String? = null,
    noteColor: Color = LocalLook.current.muted,
    onClick: (() -> Unit)? = null,
    iconOn: Boolean = false,
    end: @Composable () -> Unit = {}
) {
    val look = LocalLook.current
    val tick = touch()
    Row(
        modifier
            .fillMaxWidth()
            .clip(Shapes.key)
            .background(look.key)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button) { tick(); onClick() } else Modifier)
            .heightIn(min = 62.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(42.dp)
                    .background(if (iconOn) look.strip else look.mat, CircleShape),
                contentAlignment = Alignment.Center
            ) { Sign(icon, size = 24.dp, tint = if (iconOn) look.onStrip else look.onMat) }
            Spacer(Modifier.size(12.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = look.ink, style = Words.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, color = noteColor, style = Words.small, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.size(8.dp))
        CompositionLocalProvider(LocalOnPlate provides true) { end() }
    }
}

@Composable
fun Chevron() = Sign(R.drawable.ic_chevron, size = 20.dp, tint = LocalLook.current.muted)

/** The switch of a power strip: the pressed half is the state, the lamp behind it glows while it is on. */
@Composable
fun Rocker(on: Boolean, modifier: Modifier = Modifier, width: Dp = 58.dp) {
    val look = LocalLook.current
    val lit by animateFloatAsState(if (on) 1f else 0f, tween(140), label = "rocker")
    Box(
        modifier
            .size(width, 32.dp)
            .drawBehind {
                val r = CornerRadius(8.dp.toPx())
                drawRoundRect(look.matEdge, cornerRadius = r)
                val pad = 3.dp.toPx()
                val half = (size.width - 2 * pad) / 2
                val inner = CornerRadius(5.dp.toPx())
                // The raised half is lighter, the pressed one lies deeper.
                val off = if (look.dark) Color(0xFF3A4047) else Color(0xFF4A5158)
                drawRoundRect(if (on) look.strip else off, Offset(pad, pad), Size(size.width - 2 * pad, size.height - 2 * pad), inner)
                drawRoundRect(Color.Black.copy(alpha = 0.28f), Offset(pad + half * lit, pad), Size(half, size.height - 2 * pad), inner)
                val mark = if (on) look.onStrip else look.onMat
                drawLine(mark, Offset(pad + half * 1.5f, size.height * 0.34f), Offset(pad + half * 1.5f, size.height * 0.66f), 2.4.dp.toPx())
                drawCircle(mark, 4.6.dp.toPx(), Offset(pad + half * 0.5f, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx()))
            }
    )
}

@Composable
fun SwitchLine(title: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    val look = LocalLook.current
    val tick = touch()
    Row(
        modifier
            .fillMaxWidth()
            .clip(Shapes.key)
            .background(look.key)
            .toggleable(on, role = Role.Switch) { tick(); onChange(it) }
            .heightIn(min = 58.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = look.ink, style = Words.label)
            if (note != null) Note(note)
        }
        Spacer(Modifier.size(12.dp))
        Rocker(on)
    }
}

/** A value chosen by sliding; the number stands next to it. */
@Composable
fun Slide(
    value: Float,
    onChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    onDone: () -> Unit = {},
    dark: Boolean = false,
    enabled: Boolean = true
) {
    val look = LocalLook.current
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val share = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress { to ->
                    change(to.coerceIn(range.start, range.endInclusive))
                    done()
                    true
                }
            }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                val edge = 15.dp.toPx()
                fun at(x: Float) = range.start + ((x - edge) / (size.width - 2 * edge)).coerceIn(0f, 1f) * (range.endInclusive - range.start)
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    change(at(first.position.x))
                    while (true) {
                        val event = awaitPointerEvent()
                        val finger = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (!finger.pressed) break
                        finger.consume()
                        change(at(finger.position.x))
                    }
                    done()
                }
            }
            .drawBehind {
                val edge = 15.dp.toPx()
                val y = size.height / 2
                val thick = 10.dp.toPx()
                val x = edge + share * (size.width - 2 * edge)
                val r = CornerRadius(thick / 2)
                drawRoundRect(if (dark) look.matDot else look.line, Offset(0f, y - thick / 2), Size(size.width, thick), r)
                drawRoundRect(look.strip, Offset(0f, y - thick / 2), Size(x, thick), r)
                val w = 30.dp.toPx()
                val h = 32.dp.toPx()
                val k = CornerRadius(8.dp.toPx())
                drawRoundRect(look.stripEdge, Offset(x - w / 2, y - h / 2 + 3.dp.toPx()), Size(w, h), k)
                drawRoundRect(look.strip, Offset(x - w / 2, y - h / 2), Size(w, h), k)
                for (i in -1..1) {
                    val gx = x + i * 5.dp.toPx()
                    drawLine(look.onStrip, Offset(gx, y - 6.dp.toPx()), Offset(gx, y + 6.dp.toPx()), 1.8.dp.toPx())
                }
            }
    )
}

/** A bar that fills up, with its real percentage. */
@Composable
fun Progress(share: Float, modifier: Modifier = Modifier, text: String? = null) {
    val look = LocalLook.current
    val shown by animateFloatAsState(share.coerceIn(0f, 1f), tween(250), label = "progress")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            if (text != null) Text(text, Modifier.weight(1f), color = look.ink, style = Words.small, maxLines = 1, overflow = TextOverflow.Ellipsis) else Spacer(Modifier.weight(1f))
            Text("${(share * 100).roundToInt()}%", color = look.ink, style = Words.label)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(share, 0f..1f) }
                .drawBehind {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(look.line, cornerRadius = r)
                    drawRoundRect(look.strip, size = Size(size.width * shown, size.height), cornerRadius = r)
                }
        )
    }
}

enum class Tone { GOOD, BAD, PLAIN }

/** A message that stays in the page. */
@Composable
fun Notice(text: String, tone: Tone = Tone.PLAIN, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit = {}) {
    val look = LocalLook.current
    val (back, front, icon) = when (tone) {
        Tone.GOOD -> Triple(look.good, look.onGood, R.drawable.ic_check)
        Tone.BAD -> Triple(look.badSoft, look.onBadSoft, R.drawable.ic_warning)
        Tone.PLAIN -> Triple(look.key, look.ink, R.drawable.ic_info)
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(Shapes.key)
            .background(back)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sign(icon, size = 24.dp, tint = front)
            Spacer(Modifier.size(12.dp))
            Text(text, color = front, style = Words.body)
        }
        CompositionLocalProvider(LocalOnPlate provides true) { content() }
    }
}

/** A field to write into. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    options: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
    single: Boolean = true,
    wrong: Boolean = false,
    style: TextStyle = Words.body,
    transformation: VisualTransformation = VisualTransformation.None,
    end: @Composable () -> Unit = {}
) {
    val look = LocalLook.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    BasicTextField(
        value = value, onValueChange = onChange, modifier = modifier, textStyle = style.copy(color = look.ink), singleLine = single,
        maxLines = if (single) 1 else 4, keyboardOptions = options, keyboardActions = actions, interactionSource = source,
        cursorBrush = SolidColor(look.strip), visualTransformation = transformation,
        decorationBox = { inner ->
            Row(
                Modifier
                    .clip(Shapes.key)
                    .background(look.key)
                    .border(2.dp, if (wrong) look.bad else if (focused) look.strip else look.line, Shapes.key)
                    .heightIn(min = 52.dp)
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, color = look.muted, style = Words.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                CompositionLocalProvider(LocalOnPlate provides true) { end() }
            }
        }
    )
}

/** One panel that lies over the whole window. */
internal class Layer(val content: @Composable () -> Unit)

/** Panels are drawn at the root of the window, wherever in the page they are written down. */
@Stable
class Layers {
    internal val shown = mutableStateListOf<Layer>()
}

private val LocalLayers = staticCompositionLocalOf<Layers?> { null }

/** The root of a window: [content], and over it the panels that are open. */
@Composable
fun Layered(content: @Composable () -> Unit) {
    val layers = remember { Layers() }
    CompositionLocalProvider(LocalLayers provides layers) {
        Box(Modifier.fillMaxSize()) {
            // While a panel is open, screen readers must not wander behind it.
            Box(if (layers.shown.isEmpty()) Modifier else Modifier.clearAndSetSemantics {}) { content() }
            for (layer in layers.shown) key(layer) { layer.content() }
        }
    }
}

/** A panel that comes up from below; everything else waits behind it. */
@Composable
fun Sheet(open: Boolean, onClose: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (!state.currentState && !state.targetState) return
    val layers = LocalLayers.current ?: return
    val close by rememberUpdatedState(onClose)
    val name by rememberUpdatedState(title)
    val body by rememberUpdatedState(content)
    DisposableEffect(layers) {
        val layer = Layer { Panel(state, { close() }, name) { body() } }
        layers.shown.add(layer)
        onDispose { layers.shown.remove(layer) }
    }
}

@Composable
private fun Panel(state: MutableTransitionState<Boolean>, onClose: () -> Unit, title: String?, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    BackHandler(enabled = state.targetState, onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(state, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = stringResource(R.string.close), onClick = onClose)
            )
        }
        AnimatedVisibility(
            state, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(220)) { it }, exit = slideOutVertically(tween(180)) { it }
        ) {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 24.dp)
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .clip(Shapes.sheet)
                    .background(look.body)
                    // Touches on the panel must not reach the dark background behind it.
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .verticalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (title != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f).semantics { heading() }, color = look.ink, style = Words.title)
                        SignKey(R.drawable.ic_close, stringResource(R.string.close), onClose, Modifier.size(46.dp), size = 20.dp)
                    }
                }
                content()
            }
        }
    }
}

/** A question before something that can not be undone. */
@Composable
fun Question(open: Boolean, title: String, yes: String, onYes: () -> Unit, onNo: () -> Unit, text: String? = null, danger: Boolean = true) {
    Sheet(open, onNo, title) {
        if (text != null) Text(text, color = LocalLook.current.ink, style = Words.body)
        WordKey(yes, onYes, Modifier.fillMaxWidth(), if (danger) KeyKind.DANGER else KeyKind.MAIN, minHeight = 54.dp, style = Words.name)
        WordKey(stringResource(R.string.cancel), onNo, Modifier.fillMaxWidth(), minHeight = 50.dp)
    }
}

/** A short word at the lower edge that goes away by itself, perhaps with a way back. */
@Composable
fun Flash(text: String?, onGone: () -> Unit, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val look = LocalLook.current
    var shown by remember { mutableStateOf("") }
    if (text != null && text != shown) shown = text
    LaunchedEffect(text) {
        if (text != null) {
            kotlinx.coroutines.delay(if (action != null) 5000 else 2600)
            onGone()
        }
    }
    AnimatedVisibility(text != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Row(
            Modifier
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(Shapes.key)
                .background(if (look.dark) look.ink else look.matEdge)
                .heightIn(min = 50.dp)
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(shown, Modifier.weight(1f).padding(vertical = 8.dp), color = if (look.dark) look.body else look.onMat, style = Words.body)
            if (action != null) WordKey(action, onAction, kind = KeyKind.MAIN, minHeight = 40.dp)
        }
    }
}

/** Keeps what the finger does on a slider until the other side confirms it. */
@Composable
fun rememberHeld(value: Float): Pair<Float, (Float?) -> Unit> {
    var held by remember { mutableFloatStateOf(Float.NaN) }
    return (if (held.isNaN()) value else held) to { held = it ?: Float.NaN }
}
