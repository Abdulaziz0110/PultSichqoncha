package uz.pult.sichqoncha.ui.devices

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.link.LinkPhase
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.look.Chevron
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.LocalOnPlate
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.remote.WithoutDevice

fun iconOf(kind: DeviceKind): Int = when (kind) {
    DeviceKind.PC -> R.drawable.ic_laptop
    DeviceKind.BLUETOOTH -> R.drawable.ic_bluetooth
    DeviceKind.ANDROID_TV, DeviceKind.SAMSUNG_TV, DeviceKind.LG_TV -> R.drawable.ic_tv
}

@Composable
fun kindName(kind: DeviceKind): String = stringResource(
    when (kind) {
        DeviceKind.PC -> R.string.kind_pc
        DeviceKind.BLUETOOTH -> R.string.kind_bluetooth
        DeviceKind.ANDROID_TV -> R.string.kind_android_tv
        DeviceKind.SAMSUNG_TV -> R.string.kind_samsung
        DeviceKind.LG_TV -> R.string.kind_lg
    }
)

/** All sockets of the strip: a touch puts the plug into one of them. */
@Composable
fun DevicesSheet(vm: MainViewModel, open: Boolean, onClose: () -> Unit, onNavigate: (String) -> Unit) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    val changed = devices.firstOrNull { it.id == changing }
    Sheet(open && changed == null, onClose, stringResource(R.string.devices)) {
        for (device in devices) {
            val on = device.id == link.deviceId && link.connected
            val word = when {
                on -> stringResource(R.string.state_on)
                device.id == link.deviceId && link.phase != LinkPhase.OFF -> stringResource(R.string.state_coming)
                else -> kindName(device.kind)
            }
            Line(device.name, icon = iconOf(device.kind), note = word, noteColor = if (on) LocalLook.current.good else LocalLook.current.muted, iconOn = on, onClick = {
                if (!on) vm.use(device)
                onClose()
            }) { SignKey(R.drawable.ic_edit, stringResource(R.string.change_named, device.name), { changing = device.id }, Modifier.size(46.dp), size = 20.dp) }
        }
        WordKey(stringResource(R.string.add_device), { onClose(); onNavigate(Routes.ADD) }, Modifier.fillMaxWidth(), if (devices.isEmpty()) KeyKind.MAIN else KeyKind.PLAIN, R.drawable.ic_add, minHeight = 54.dp, style = Words.name)
    }
    Sheet(open && changed != null, { changing = null }, stringResource(R.string.change)) {
        val device = changed ?: return@Sheet
        ChangeDevice(vm, device, { changing = null }) {
            // Back to the remote: there the removal can be undone.
            changing = null
            onClose()
        }
    }
}

@Composable
private fun ChangeDevice(vm: MainViewModel, device: Device, onDone: () -> Unit, onForgotten: () -> Unit) {
    var name by rememberSaveable(device.id) { mutableStateOf(device.name) }
    // Computers are recognised by their own name, so only other devices can get a new one.
    if (device.kind != DeviceKind.PC) {
        Field(name, { name = it.take(40) }, stringResource(R.string.device_name), Modifier.fillMaxWidth())
        MainKey(stringResource(R.string.save), {
            vm.rename(device, name)
            onDone()
        }, enabled = name.isNotBlank() && name != device.name)
    } else Text(device.name, color = LocalLook.current.ink, style = Words.name)
    if (device.canWake) WordKey(stringResource(if (device.kind == DeviceKind.PC) R.string.wake_pc else R.string.wake_tv), {
        vm.wake(device)
        onDone()
    }, Modifier.fillMaxWidth(), icon = R.drawable.ic_wake)
    WordKey(stringResource(R.string.forget_device), {
        vm.forget(device)
        onForgotten()
    }, Modifier.fillMaxWidth(), KeyKind.DANGER, R.drawable.ic_trash)
}

/** One question: what should be controlled? The first start shows it instead of the remote. */
@Composable
fun AddPage(onBack: (() -> Unit)?, onNavigate: (String) -> Unit) {
    val choices: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Line(stringResource(R.string.add_pc), icon = R.drawable.ic_laptop, note = stringResource(R.string.add_pc_note), onClick = { onNavigate(Routes.ADD_PC) }, iconOn = true) { Chevron() }
            Line(stringResource(R.string.add_tv), icon = R.drawable.ic_tv, note = stringResource(R.string.add_tv_note), onClick = { onNavigate(Routes.ADD_TV) }, iconOn = true) { Chevron() }
            Line(stringResource(R.string.add_bt), icon = R.drawable.ic_bluetooth, note = stringResource(R.string.add_bt_note), onClick = { onNavigate(Routes.ADD_BT) }, iconOn = true) { Chevron() }
        }
    }
    if (onBack != null) {
        Page(stringResource(R.string.add_device), onBack) { choices() }
        return
    }
    val look = LocalLook.current
    val title: @Composable ColumnScope.() -> Unit = {
        LoosePlug(Modifier.fillMaxWidth().weight(1f))
        Text(stringResource(R.string.welcome_title), color = look.onStrip, style = Words.title.copy(fontSize = Words.code.fontSize, lineHeight = Words.code.lineHeight))
        Text(stringResource(R.string.welcome_text), color = look.onStrip, style = Words.body)
        Spacer(Modifier.height(4.dp))
    }
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) Row(Modifier.fillMaxSize().background(look.body)) {
        Column(
            Modifier
                .weight(0.8f)
                .fillMaxHeight()
                .background(look.strip, RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                .padding(horizontal = 22.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom), content = title
        )
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                .verticalScroll(rememberScrollState())
                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            choices()
            WithoutDevice(onNavigate)
        }
    } else Column(
        Modifier
            .fillMaxSize()
            .background(look.body)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(look.strip, Shapes.strip)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom), content = title
        )
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .widthIn(max = 620.dp)
                .align(Alignment.CenterHorizontally)
                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            choices()
            WithoutDevice(onNavigate)
        }
    }
}

/** A big plug on its cord in front of an empty socket. */
@Composable
private fun LoosePlug(modifier: Modifier) {
    val look = LocalLook.current
    Box(modifier.drawBehind {
        val w = size.width
        val h = size.height
        val unit = minOf(w / 320f, h / 190f)
        // A phone held sideways has no room for it.
        if (h < 90.dp.toPx()) return@drawBehind
        val cy = h * 0.52f
        val dark = look.onStrip
        // The socket waits at the right, the plug comes from the left.
        val socket = Offset(w - 62f * unit, cy)
        drawCircle(look.stripDeep, 52f * unit, socket)
        drawCircle(dark, 5.5f * unit, socket + Offset(0f, -15f * unit))
        drawCircle(dark, 5.5f * unit, socket + Offset(0f, 15f * unit))
        val x = w - 218f * unit
        for (dy in listOf(-15f, 15f)) drawLine(dark, Offset(x + 50f * unit, cy + dy * unit), Offset(x + 82f * unit, cy + dy * unit), 8f * unit, StrokeCap.Round)
        drawRoundRect(dark, Offset(x, cy - 33f * unit), androidx.compose.ui.geometry.Size(54f * unit, 66f * unit), androidx.compose.ui.geometry.CornerRadius(14f * unit))
        val cord = Path().apply {
            moveTo(x + 4f * unit, cy)
            cubicTo(x - 60f * unit, cy, x - 40f * unit, cy + 62f * unit, -40.dp.toPx(), cy + 30f * unit)
        }
        drawPath(cord, dark, style = Stroke(13f * unit, cap = StrokeCap.Round))
    })
}

/** A numbered step; what is done gets a check mark. */
@Composable
fun StepPlate(number: Int, title: String, done: Boolean = false, active: Boolean = true, content: @Composable () -> Unit) {
    val look = LocalLook.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(look.key, Shapes.key)
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(if (done) look.good else if (active) look.strip else look.line, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (done) Sign(R.drawable.ic_check, size = 20.dp, tint = look.onGood)
                else Text(number.toString(), color = if (active) look.onStrip else look.muted, style = Words.name, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.size(12.dp))
            Text(title, color = if (active || done) look.ink else look.muted, style = Words.name)
        }
        CompositionLocalProvider(LocalOnPlate provides true) { content() }
    }
}

/** Goes back to the remote as soon as the new device is connected. */
@Composable
internal fun LeaveWhenConnected(vm: MainViewModel, kind: Set<DeviceKind>, onDone: () -> Unit) {
    val link by vm.link.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val before = remember { link.deviceId.takeIf { link.connected } }
    LaunchedEffect(link.connected, link.deviceId, devices) {
        val now = devices.firstOrNull { it.id == link.deviceId }
        if (link.connected && now != null && now.kind in kind && now.id != before) onDone()
    }
}
