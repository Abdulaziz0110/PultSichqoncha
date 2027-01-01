package uz.pult.sichqoncha.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import uz.pult.engine.PcProtocol
import uz.pult.sichqoncha.BuildConfig
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.data.ThemeMode
import uz.pult.sichqoncha.data.VolumeKeysMode
import uz.pult.sichqoncha.outside.PultWidget
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.ProgramUpdate
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.look.Chevron
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Flash
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.Look
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Notice
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Progress
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.Slide
import uz.pult.sichqoncha.ui.look.SwitchLine
import uz.pult.sichqoncha.ui.look.Tone
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.startActivitySafely
import uz.pult.sichqoncha.update.UpdateState

@Composable
fun SettingsPage(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val manager = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf<String?>(null) }
    var news by remember { mutableStateOf(false) }
    val done = stringResource(R.string.problem_copied)
    Box {
        Page(stringResource(R.string.settings), onBack) {
            UpdatePlate(vm)
            if (link.connected && info != null) ComputerPart(vm, onNavigate)
            Heading(stringResource(R.string.set_pointer))
            Plate(gap = 2.dp) {
                Row { Text(stringResource(R.string.set_speed), Modifier.weight(1f), color = LocalLook.current.ink, style = Words.label); Text(times(s.sensitivity), color = LocalLook.current.ink, style = Words.label) }
                Slide(s.sensitivity, { v -> vm.updateSettings { it.copy(sensitivity = v) } }, stringResource(R.string.set_speed), range = SettingsStore.MIN_SENSITIVITY..SettingsStore.MAX_SENSITIVITY)
                Row { Text(stringResource(R.string.set_scroll), Modifier.weight(1f), color = LocalLook.current.ink, style = Words.label); Text(times(s.scrollSpeed), color = LocalLook.current.ink, style = Words.label) }
                Slide(s.scrollSpeed, { v -> vm.updateSettings { it.copy(scrollSpeed = v) } }, stringResource(R.string.set_scroll), range = SettingsStore.MIN_SCROLL..SettingsStore.MAX_SCROLL)
            }
            SwitchLine(stringResource(R.string.set_tap), s.tapToClick, { on -> vm.updateSettings { it.copy(tapToClick = on) } })
            SwitchLine(stringResource(R.string.set_gestures), s.gestures, { on -> vm.updateSettings { it.copy(gestures = on) } })
            SwitchLine(stringResource(R.string.set_natural), s.naturalScroll, { on -> vm.updateSettings { it.copy(naturalScroll = on) } })
            SwitchLine(stringResource(R.string.set_acceleration), s.acceleration, { on -> vm.updateSettings { it.copy(acceleration = on) } })
            Line(stringResource(R.string.gestures), icon = R.drawable.ic_tap, onClick = { onNavigate(Routes.GESTURES) }) { Chevron() }
            Heading(stringResource(R.string.set_phone))
            Plate {
                Text(stringResource(R.string.set_volume_keys), color = LocalLook.current.ink, style = Words.label)
                Choice(
                    listOf(VolumeKeysMode.VOLUME to stringResource(R.string.volume), VolumeKeysMode.SLIDES to stringResource(R.string.slides), VolumeKeysMode.OFF to stringResource(R.string.set_phone_itself)),
                    s.volumeKeys, { mode -> vm.updateSettings { it.copy(volumeKeys = mode) } }
                )
                Text(stringResource(R.string.set_theme), color = LocalLook.current.ink, style = Words.label)
                Choice(
                    listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_phone), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
                    s.theme, { mode -> vm.updateSettings { it.copy(theme = mode) } }
                )
            }
            if (PultWidget.canPin(context)) Line(stringResource(R.string.widget_add), icon = R.drawable.ic_home, onClick = { PultWidget.pin(context) }) { Chevron() }
            SwitchLine(stringResource(R.string.set_haptics), s.haptics, { on -> vm.updateSettings { it.copy(haptics = on) } })
            SwitchLine(stringResource(R.string.set_keep_on), s.keepScreenOn, { on -> vm.updateSettings { it.copy(keepScreenOn = on) } })
            SwitchLine(stringResource(R.string.set_auto), s.autoReconnect, { on -> vm.updateSettings { it.copy(autoReconnect = on) } })
            Heading(stringResource(R.string.about))
            Line(stringResource(R.string.news), icon = R.drawable.ic_news, note = stringResource(R.string.version, BuildConfig.VERSION_NAME), onClick = { news = true }) { Chevron() }
            Line(stringResource(R.string.update_check), icon = R.drawable.ic_update, onClick = { vm.updater.check(manual = true) })
            Line(stringResource(R.string.problem), icon = R.drawable.ic_bug, note = stringResource(R.string.problem_note), onClick = {
                manager.setText(AnnotatedString(vm.report()))
                copied = done
            })
        }
        Flash(copied, { copied = null }, Modifier.align(Alignment.BottomCenter))
        NewsSheet(news) { news = false }
    }
}

private fun times(value: Float): String = String.format(Locale.ROOT, "%.1f×", value)

/** The program on the connected computer: its version and its own start. */
@Composable
private fun ComputerPart(vm: MainViewModel, onNavigate: (String) -> Unit) {
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val update by vm.programUpdate.collectAsStateWithLifecycle()
    val share by vm.shareState.collectAsStateWithLifecycle()
    val now = info ?: return
    Heading(stringResource(R.string.set_computer))
    if (now.version < PcProtocol.PROGRAM_VERSION && share.hasProgram) Notice(stringResource(R.string.program_old), Tone.BAD) {
        if (!now.canUpdate) MainKey(stringResource(R.string.pc_send_again), { onNavigate(Routes.ADD_PC) }, icon = R.drawable.ic_send) else {
            val sending = share.transfers.firstOrNull { !it.finished && it.total > 0 }
            if (update == ProgramUpdate.RUNNING && sending != null) Progress(sending.done.toFloat() / sending.total, text = stringResource(R.string.program_sending))
            else MainKey(stringResource(if (update == ProgramUpdate.RUNNING) R.string.state_coming else R.string.program_update), { vm.updateProgram() }, icon = R.drawable.ic_update, enabled = update != ProgramUpdate.RUNNING)
        }
    }
    when (update) {
        ProgramUpdate.DONE -> Notice(stringResource(R.string.program_updated), Tone.GOOD)
        ProgramUpdate.FAILED -> Notice(stringResource(R.string.program_failed), Tone.BAD)
        else -> Unit
    }
    SwitchLine(stringResource(R.string.set_pc_start), now.autostart, { vm.setPcAutostart(it) })
}

/** Shown only while there is something to do or to wait for. */
@Composable
fun UpdatePlate(vm: MainViewModel) {
    val state by vm.updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val go: () -> Unit = {
        if (vm.updater.canInstall()) vm.updater.update() else {
            asked = true
            startActivitySafely(context, vm.updater.permissionSettings())
        }
    }
    when (val now = state) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> Notice(stringResource(R.string.update_checking))
        UpdateState.UpToDate -> Notice(stringResource(R.string.update_none), Tone.GOOD)
        is UpdateState.Available -> Notice(stringResource(R.string.update_available, now.release.name)) { Notes(now.release.notes); MainKey(stringResource(R.string.update), go, icon = R.drawable.ic_download) }
        is UpdateState.Downloading -> Plate { Progress(now.progress, text = stringResource(R.string.update_loading, now.release.name)) }
        is UpdateState.Ready -> Notice(stringResource(R.string.update_ready, now.release.name)) {
            Notes(now.release.notes)
            if (asked && !vm.updater.canInstall()) Note(stringResource(R.string.update_permission))
            MainKey(stringResource(R.string.update), go, icon = R.drawable.ic_download)
        }
        is UpdateState.Installing -> Notice(stringResource(R.string.update_installing))
        is UpdateState.Failed -> Notice(
            stringResource(
                when (now.reason) {
                    UpdateState.Reason.NETWORK -> R.string.update_no_network
                    UpdateState.Reason.DAMAGED -> R.string.update_damaged
                    UpdateState.Reason.INSTALL -> R.string.update_not_installed
                }
            ), Tone.BAD
        ) { WordKey(stringResource(R.string.again), { vm.updater.check(manual = true) }, icon = R.drawable.ic_restart) }
    }
}

@Composable
private fun Notes(notes: List<String>) {
    for (note in notes) if (note.isNotBlank()) Note("• $note")
}

@Composable
fun NewsSheet(open: Boolean, onClose: () -> Unit) {
    val look = LocalLook.current
    Sheet(open, onClose, stringResource(R.string.news)) {
        for (text in stringArrayResource(R.array.news)) Row {
            Box(
                Modifier
                    .size(26.dp, 24.dp)
                    .drawBehind { drawCircle(look.strip, 4.5.dp.toPx(), Offset(7.dp.toPx(), 11.dp.toPx())) })
            Text(text, Modifier.weight(1f), color = look.ink, style = Words.body)
        }
        MainKey(stringResource(R.string.news_ok), onClose)
    }
}

private enum class Move { MOVE, TAP, TWO_TAP, TWO_SCROLL, PINCH, DRAG, THREE }

/** What fingers can do on the mat, as pictures. */
@Composable
fun GesturesPage(onBack: () -> Unit) {
    val look = LocalLook.current
    Page(stringResource(R.string.gestures), onBack) {
        for ((move, text) in listOf(
            Move.MOVE to R.string.g_move, Move.TAP to R.string.g_tap, Move.TWO_TAP to R.string.g_two_tap, Move.TWO_SCROLL to R.string.g_scroll,
            Move.DRAG to R.string.g_drag, Move.PINCH to R.string.g_pinch, Move.THREE to R.string.g_three
        )) Plate(padding = 10.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(104.dp, 72.dp)
                        .drawBehind {
                            drawRoundRect(look.mat, cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
                            fingers(move, look)
                        })
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(stringResource(text), color = look.ink, style = Words.body) }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

private fun DrawScope.fingers(move: Move, look: Look) {
    val c = center
    val r = 9.dp.toPx()
    fun finger(at: Offset) = drawCircle(look.strip, r, at)
    fun ring(at: Offset) = drawCircle(look.strip.copy(alpha = 0.55f), r + 6.dp.toPx(), at, style = Stroke(2.4.dp.toPx()))
    fun arrow(from: Offset, to: Offset) {
        drawLine(look.onMat, from, to, 2.6.dp.toPx(), StrokeCap.Round)
        val d = to - from
        val len = d.getDistance()
        if (len < 1f) return
        val u = d / len
        val side = Offset(-u.y, u.x)
        val k = 6.dp.toPx()
        drawLine(look.onMat, to, to - u * k + side * k * 0.7f, 2.6.dp.toPx(), StrokeCap.Round)
        drawLine(look.onMat, to, to - u * k - side * k * 0.7f, 2.6.dp.toPx(), StrokeCap.Round)
    }

    val x = 13.dp.toPx()
    val long = 27.dp.toPx()
    when (move) {
        Move.MOVE -> {
            arrow(c + Offset(-x, 6.dp.toPx()), c + Offset(long, -12.dp.toPx()))
            finger(c + Offset(-x - 8.dp.toPx(), 9.dp.toPx()))
        }
        Move.TAP -> {
            ring(c)
            finger(c)
        }
        Move.TWO_TAP -> for (s in listOf(-1, 1)) {
            ring(c + Offset(s * 17.dp.toPx(), 0f))
            finger(c + Offset(s * 17.dp.toPx(), 0f))
        }
        Move.TWO_SCROLL -> for (s in listOf(-1, 1)) {
            finger(c + Offset(s * x, 12.dp.toPx()))
            arrow(c + Offset(s * x, 0f), c + Offset(s * x, -22.dp.toPx()))
        }
        Move.DRAG -> {
            ring(c + Offset(-26.dp.toPx(), 0f))
            finger(c + Offset(-26.dp.toPx(), 0f))
            arrow(c + Offset(-6.dp.toPx(), 0f), c + Offset(32.dp.toPx(), 0f))
        }
        Move.PINCH -> for (s in listOf(-1, 1)) {
            finger(c + Offset(s * 12.dp.toPx(), s * 6.dp.toPx()))
            arrow(c + Offset(s * 24.dp.toPx(), s * 12.dp.toPx()), c + Offset(s * 40.dp.toPx(), s * 20.dp.toPx()))
        }
        Move.THREE -> {
            for (i in -1..1) finger(c + Offset(i * 22.dp.toPx(), 12.dp.toPx()))
            arrow(c, c + Offset(0f, -22.dp.toPx()))
        }
    }
}
