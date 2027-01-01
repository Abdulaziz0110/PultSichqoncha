package uz.pult.sichqoncha.ui.look

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What a key is made of. */
enum class KeyKind {
    /** Light rubber (dark rubber at night): most keys. */
    PLAIN,

    /** Orange: the one main key of a screen, or the chosen one of several. */
    MAIN,

    /** Graphite, for keys that lie on the mat. */
    DARK,

    /** Switches something off for good. */
    DANGER
}

private val LIP = 3.dp

/** Vibration on key presses, switched in the settings. */
val LocalTouch = androidx.compose.runtime.staticCompositionLocalOf { true }

@Composable
fun touch(): () -> Unit {
    val feedback = LocalHapticFeedback.current
    val on = LocalTouch.current
    return remember(feedback, on) { { if (on) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
}

@Composable
private fun faces(kind: KeyKind): Triple<Color, Color, Color> {
    val look = LocalLook.current
    return when (kind) {
        KeyKind.PLAIN -> Triple(look.key, look.keyEdge, look.ink)
        KeyKind.MAIN -> Triple(look.strip, look.stripEdge, look.onStrip)
        KeyKind.DARK -> Triple(if (look.dark) Color(0xFF2F353B) else Color(0xFF3B4147), look.matEdge, look.onMat)
        KeyKind.DANGER -> Triple(look.bad, if (look.dark) Color(0xFF7A2A24) else Color(0xFF7E1210), look.onBad)
    }
}

/** Draws the face of a key above its lip; the face sinks while the key is [down]. */
private fun Modifier.rubber(face: Color, edge: Color, sink: Dp, radius: Dp): Modifier = drawBehind {
    val r = CornerRadius(radius.toPx())
    val lip = LIP.toPx()
    drawRoundRect(edge, Offset(0f, lip), Size(size.width, size.height - lip), r)
    drawRoundRect(face, Offset(0f, sink.toPx()), Size(size.width, size.height - lip), r)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Key(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: KeyKind = KeyKind.PLAIN,
    enabled: Boolean = true,
    label: String? = null,
    onLongClick: (() -> Unit)? = null,
    radius: Dp = 10.dp,
    role: Role = Role.Button,
    state: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val sink by animateDpAsState(if (down) LIP else 0.dp, if (down) snap() else spring(stiffness = 900f), label = "key")
    val (face, edge, ink) = faces(kind)
    val tick = touch()
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .rubber(face, edge, sink, radius)
            .combinedClickable(
                interactionSource = source, indication = null, enabled = enabled, role = role,
                onLongClick = onLongClick?.let { { tick(); it() } },
                onClick = { tick(); onClick() }
            )
            .semantics {
                if (label != null) contentDescription = label
                if (state != null) stateDescription = state
            }
            .offset(y = sink)
            .padding(bottom = LIP),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) { content() }
    }
}

/** A key that stays pressed on the other device as long as the finger is down. Several can be held together. */
@Composable
fun HoldKey(
    onDown: () -> Unit,
    onUp: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    kind: KeyKind = KeyKind.PLAIN,
    radius: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val start by rememberUpdatedState(onDown)
    val end by rememberUpdatedState(onUp)
    var down by remember { mutableStateOf(false) }
    val sink by animateDpAsState(if (down) LIP else 0.dp, if (down) snap() else spring(stiffness = 900f), label = "hold")
    val (face, edge, ink) = faces(if (down) KeyKind.MAIN else kind)
    val tick = touch()
    Box(
        modifier = modifier
            .rubber(face, edge, sink, radius)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                // Screen readers can not hold a key: they press it once.
                onClick {
                    start()
                    end()
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    down = true
                    tick()
                    start()
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        down = false
                        end()
                    }
                }
            }
            .offset(y = sink)
            .padding(bottom = LIP),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) { content() }
    }
}

@Composable
fun Sign(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current, label: String? = null) {
    Icon(painterResource(icon), contentDescription = label, modifier = modifier.size(size), tint = tint)
}

/** A key with a symbol, its name under it. */
@Composable
fun Tile(
    @DrawableRes icon: Int,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: KeyKind = KeyKind.PLAIN,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    minHeight: Dp = 84.dp
) {
    Key(onClick, modifier, kind, enabled, onLongClick = onLongClick) {
        Column(
            modifier = Modifier
                .heightIn(min = minHeight)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
        ) {
            Sign(icon, size = 28.dp)
            Text(text, style = Words.small.copy(fontWeight = Words.tiny.fontWeight), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A key with words, perhaps a symbol in front of them. */
@Composable
fun WordKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: KeyKind = KeyKind.PLAIN,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    minHeight: Dp = 48.dp,
    style: TextStyle = Words.label
) {
    Key(onClick, modifier, kind, enabled) {
        Row(
            modifier = Modifier
                .heightIn(min = minHeight)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Sign(icon, size = 22.dp)
                Spacer(Modifier.size(10.dp))
            }
            Text(text, style = style, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The main key of a screen. */
@Composable
fun MainKey(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true) =
    WordKey(text, onClick, modifier.fillMaxWidth(), KeyKind.MAIN, icon, enabled, minHeight = 54.dp, style = Words.name)

/** A key with only a symbol; [label] is read aloud. */
@Composable
fun SignKey(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: KeyKind = KeyKind.PLAIN,
    size: Dp = 26.dp,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    radius: Dp = 10.dp
) = Key(onClick, modifier, kind, enabled, label, onLongClick, radius) { Sign(icon, size = size) }

/** Lays out [items] in rows of [columns] equal cells. */
@Composable
fun <T> Grid(items: List<T>, columns: Int, modifier: Modifier = Modifier, gap: Dp = 8.dp, cell: @Composable RowScope.(T) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in items.chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (item in row) cell(item)
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Keys that belong together: exactly one is chosen. */
@Composable
fun <T> Choice(items: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier, icons: List<Int>? = null) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { i, (value, text) ->
            val on = value == chosen
            Key(
                onClick = { onChoose(value) }, modifier = Modifier.weight(1f), kind = if (on) KeyKind.MAIN else KeyKind.PLAIN,
                role = Role.RadioButton, state = if (on) "✓" else null
            ) {
                ChoiceText(text, icons?.getOrNull(i))
            }
        }
    }
}

@Composable
private fun ColumnScope.ChoiceLabel(text: String) = Text(text, style = Words.tiny.copy(fontSize = Words.small.fontSize), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)

@Composable
private fun ChoiceText(text: String, icon: Int?) {
    Column(
        Modifier
            .heightIn(min = 46.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        if (icon != null) Sign(icon, size = 22.dp)
        ChoiceLabel(text)
    }
}
