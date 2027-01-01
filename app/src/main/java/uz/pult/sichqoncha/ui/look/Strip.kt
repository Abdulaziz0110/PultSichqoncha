package uz.pult.sichqoncha.ui.look

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import uz.pult.sichqoncha.R

/** How the plug of the phone stands to the socket of the device. */
enum class PlugState { OUT, COMING, IN }

/** A device in the strip. */
data class Socket(val id: String, val icon: Int, val name: String)

/**
 * The power strip at the top of the remote. The first socket is the device that is controlled; the plug under it sits
 * in the socket only while the device is connected, and a spark runs through the cord for everything that is sent.
 */
@Composable
fun Strip(
    device: Socket?,
    state: PlugState,
    word: String,
    others: List<Socket>,
    onDevices: () -> Unit,
    onOther: (Socket) -> Unit,
    onSwitch: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    sent: Flow<Unit> = emptyFlow()
) {
    val look = LocalLook.current
    val tick = touch()
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(look.strip, Shapes.strip)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.devices)) { tick(); onDevices() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                SocketFace(device?.icon ?: R.drawable.ic_add, used = state == PlugState.IN)
                Spacer(Modifier.size(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(device?.name ?: stringResource(R.string.strip_nothing), color = look.onStrip, style = Words.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Fit(word, Words.small, color = look.onStrip, align = TextAlign.Start)
                }
            }
            for (other in others) {
                Spacer(Modifier.size(8.dp))
                GroovedButton(other.icon, other.name, { onOther(other) }, size = 44.dp)
            }
            if (device != null) {
                Spacer(Modifier.size(10.dp))
                val on = state != PlugState.OUT
                val label = stringResource(R.string.strip_switch)
                Box(
                    Modifier
                        .clip(Shapes.key)
                        .toggleable(on, role = Role.Switch) { tick(); onSwitch(it) }
                        .semantics { contentDescription = label }
                        .padding(vertical = 7.dp)
                ) { Rocker(on, width = 52.dp) }
            }
        }
        Cord(state, sent)
    }
}

/** A socket with the sign of its device; the plug covers the holes while it is used. */
@Composable
fun SocketFace(icon: Int, used: Boolean, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    Box(
        modifier
            .size(48.dp)
            .background(if (used) look.matEdge else look.stripDeep, CircleShape),
        contentAlignment = Alignment.Center
    ) { Sign(icon, size = 27.dp, tint = if (used) look.strip else look.onStrip) }
}

/** Plug and cord between the strip and the keys. */
@Composable
private fun Cord(state: PlugState, sent: Flow<Unit>) {
    val look = LocalLook.current
    val seat = remember { Animatable(if (state == PlugState.IN) 1f else 0f) }
    val spark = remember { Animatable(0f) }
    LaunchedEffect(state) { seat.animateTo(if (state == PlugState.IN) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 500f)) }
    LaunchedEffect(sent) {
        sent.collect {
            if (!spark.isRunning) launch {
                spark.snapTo(0f)
                spark.animateTo(1f, tween(320, easing = LinearEasing))
                spark.snapTo(0f)
            }
        }
    }
    val reach = if (state == PlugState.COMING) {
        val t = rememberInfiniteTransition(label = "coming")
        t.animateFloat(0f, 0.55f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "reach").value
    } else 0f
    val cord = if (look.dark) Color(0xFF6B747D) else look.mat
    Box(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .drawBehind { cord(cord, look, maxOf(seat.value, reach), spark.value) }
    )
}

private fun DrawScope.cord(color: Color, look: Look, seat: Float, spark: Float) {
    val x = (14 + 24).dp.toPx()
    val wide = 20.dp.toPx()
    val high = 11.dp.toPx()
    // Unplugged, the plug hangs lower and a little to the side.
    val top = (1f - seat) * 9.dp.toPx() + 2.dp.toPx()
    val shift = (1f - seat) * 5.dp.toPx()
    val left = x - wide / 2 + shift
    for (i in 0..1) {
        val px = left + wide * (if (i == 0) 0.3f else 0.7f)
        drawLine(color, Offset(px, top - 5.dp.toPx()), Offset(px, top + 2.dp.toPx()), 2.6.dp.toPx(), StrokeCap.Round)
    }
    drawRoundRect(color, Offset(left, top), Size(wide, high), CornerRadius(4.dp.toPx()))
    val from = Offset(left + wide / 2, top + high - 1)
    val end = Offset(size.width / 2, size.height + 3.dp.toPx())
    val path = Path().apply {
        moveTo(from.x, from.y)
        cubicTo(from.x, size.height + 6.dp.toPx(), from.x + 40.dp.toPx(), size.height - 2.dp.toPx(), from.x + 70.dp.toPx(), size.height * 0.62f)
        cubicTo(from.x + 104.dp.toPx(), size.height * 0.18f, end.x, size.height * 0.1f, end.x, end.y)
    }
    drawPath(path, color, style = Stroke(4.6.dp.toPx(), cap = StrokeCap.Round))
    if (spark > 0f && seat > 0.9f) {
        val line = PathMeasure().apply { setPath(path, false) }
        // From the keys up to the plug.
        val at = line.getPosition(line.length * (1f - spark))
        drawCircle(look.strip.copy(alpha = 0.35f), 7.dp.toPx(), at)
        drawCircle(if (look.dark) Color(0xFFFFE2C9) else look.strip, 3.6.dp.toPx(), at)
    }
}
