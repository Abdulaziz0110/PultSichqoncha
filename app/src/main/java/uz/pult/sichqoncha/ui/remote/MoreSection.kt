package uz.pult.sichqoncha.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uz.pult.engine.PowerAction
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.QuickLink
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Flash
import uz.pult.sichqoncha.ui.look.Grid
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Question
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Tile
import uz.pult.sichqoncha.ui.look.WordKey

/** Signs the user can give to an own button. */
val BUTTON_ICONS = listOf(
    R.drawable.ic_star, R.drawable.ic_study, R.drawable.ic_slate, R.drawable.ic_music, R.drawable.ic_book, R.drawable.ic_cup, R.drawable.ic_moon,
    R.drawable.ic_bulb, R.drawable.ic_rocket, R.drawable.ic_heart, R.drawable.ic_globe, R.drawable.ic_game
)

/** Own buttons and everything that is not needed every minute. */
@Composable
fun MoreSection(vm: MainViewModel, onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val link by vm.link.collectAsStateWithLifecycle()
    val buttons by vm.buttons.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf("") }
    val tv = link.kind == LinkKind.TV
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!tv) {
            Heading(stringResource(R.string.my_buttons), Modifier.padding(top = 0.dp))
            Grid(buttons.map { it } + listOf(null), 3) { button ->
                if (button == null) Tile(R.drawable.ic_add, stringResource(R.string.my_new), { onNavigate(Routes.button("new")) }, Modifier.weight(1f), KeyKind.DARK)
                else Tile(
                    BUTTON_ICONS[button.icon.coerceIn(BUTTON_ICONS.indices)], button.name, { vm.run(button) }, Modifier.weight(1f), KeyKind.MAIN,
                    onLongClick = { onNavigate(Routes.button(button.id)) }
                )
            }
            if (buttons.isNotEmpty()) Note(stringResource(R.string.my_hint))
            Spacer(Modifier.size(6.dp))
        }
        class Item(val icon: Int, val name: Int, val open: () -> Unit)

        val items = buildList {
            if (!tv) {
                add(Item(R.drawable.ic_slides, R.string.slides) { onNavigate(Routes.SLIDES) })
                add(Item(R.drawable.ic_apps, R.string.programs) { onNavigate(Routes.PROGRAMS) })
                if (info?.hasWindows == true) add(Item(R.drawable.ic_window, R.string.windows) { sheet = "windows" })
            }
            add(Item(R.drawable.ic_files, R.string.files) { onNavigate(Routes.FILES) })
            add(Item(R.drawable.ic_cast, R.string.cast) { onNavigate(Routes.CAST) })
            if (!tv) {
                add(Item(R.drawable.ic_power, R.string.power) { sheet = "power" })
                add(Item(R.drawable.ic_game, R.string.game) { onNavigate(Routes.GAME) })
                if (info != null) add(Item(R.drawable.ic_clipboard, R.string.clipboard) { sheet = "clipboard" })
            }
            add(Item(R.drawable.ic_settings, R.string.settings) { onNavigate(Routes.SETTINGS) })
        }
        Grid(items, 3) { item -> Tile(item.icon, stringResource(item.name), item.open, Modifier.weight(1f)) }
    }
    WindowsSheet(vm, sheet == "windows") { sheet = "" }
    PowerSheet(vm, sheet == "power") { sheet = "" }
    ClipboardSheet(vm, sheet == "clipboard") { sheet = "" }
}

/** Windows that are open on the computer: a touch brings one to the front. */
@Composable
private fun WindowsSheet(vm: MainViewModel, open: Boolean, onClose: () -> Unit) {
    val windows by vm.pcWindows.collectAsStateWithLifecycle()
    LaunchedEffect(open) {
        while (open) {
            vm.askWindows()
            delay(2000)
        }
    }
    Sheet(open, onClose, stringResource(R.string.windows)) {
        val list = windows
        if (list != null && list.isEmpty()) Note(stringResource(R.string.windows_empty))
        for (window in list.orEmpty()) Line(window.title, icon = R.drawable.ic_window, onClick = { vm.window(window, close = false); onClose() }) {
            SignKey(R.drawable.ic_close, stringResource(R.string.window_close, window.title), { vm.window(window, close = true) }, Modifier.size(46.dp), size = 18.dp)
        }
        WordKey(stringResource(R.string.windows_desktop), { vm.stroke(uz.pult.engine.Modifiers.GUI, uz.pult.engine.Keys.D); onClose() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_desktop)
    }
}

private val TIMES = listOf(15, 30, 60, 120)

/** Seconds Windows waits before it restarts or shuts down, so that a mistake can be cancelled. */
private const val GRACE_SECONDS = 10

@Composable
fun PowerSheet(vm: MainViewModel, open: Boolean, onClose: () -> Unit) {
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var planned by rememberSaveable { mutableIntStateOf(0) }
    Sheet(open && asking == null, onClose, stringResource(R.string.power)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.drawable.ic_lock, stringResource(R.string.power_lock), { vm.power(PowerAction.LOCK); onClose() }, Modifier.weight(1f))
            if (info != null) Tile(R.drawable.ic_screen_off, stringResource(R.string.power_screen), { vm.power(PowerAction.SCREEN_OFF); onClose() }, Modifier.weight(1f))
            Tile(R.drawable.ic_moon, stringResource(R.string.power_sleep), { vm.power(PowerAction.SLEEP); onClose() }, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.drawable.ic_restart, stringResource(R.string.power_restart), { asking = PowerAction.RESTART }, Modifier.weight(1f))
            Tile(R.drawable.ic_power, stringResource(R.string.power_off), { asking = PowerAction.SHUTDOWN }, Modifier.weight(1f), KeyKind.DANGER)
        }
        Heading(stringResource(R.string.power_timer))
        Choice(TIMES.map { it to stringResource(if (it < 60) R.string.power_minutes else R.string.power_hours, if (it < 60) it else it / 60) }, minutes, { minutes = it })
        if (planned == 0) WordKey(stringResource(R.string.power_timer_start), {
            planned = minutes
            vm.power(PowerAction.SHUTDOWN, minutes * 60)
        }, Modifier.fillMaxWidth(), icon = R.drawable.ic_timer, minHeight = 52.dp) else {
            Note(stringResource(R.string.power_planned, planned))
            WordKey(stringResource(R.string.power_cancel), {
                planned = 0
                vm.power(PowerAction.CANCEL)
            }, Modifier.fillMaxWidth(), KeyKind.MAIN, R.drawable.ic_undo, minHeight = 52.dp)
        }
    }
    val action = asking
    Question(
        open = action != null, title = stringResource(if (action == PowerAction.RESTART) R.string.power_restart_question else R.string.power_off_question),
        yes = stringResource(if (action == PowerAction.RESTART) R.string.power_restart else R.string.power_off),
        onYes = {
            if (action != null) vm.power(action, GRACE_SECONDS)
            asking = null
            onClose()
        },
        onNo = { asking = null }, text = stringResource(R.string.power_question_text, GRACE_SECONDS)
    )
}

@Composable
private fun ClipboardSheet(vm: MainViewModel, open: Boolean, onClose: () -> Unit) {
    val manager = LocalClipboardManager.current
    val look = LocalLook.current
    var received by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.clipboard.collect { text ->
            received = text
            sent = false
            if (text.isNotEmpty()) manager.setText(AnnotatedString(text))
        }
    }
    LaunchedEffect(open) {
        received = null
        sent = false
    }
    Sheet(open, onClose, stringResource(R.string.clipboard)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.drawable.ic_laptop, stringResource(R.string.clip_to_pc), {
                val text = manager.getText()?.text.orEmpty()
                received = null
                sent = text.isNotEmpty() && vm.sendClipboard(text)
            }, Modifier.weight(1f), minHeight = 96.dp)
            Tile(R.drawable.ic_phone, stringResource(R.string.clip_to_phone), { vm.requestClipboard() }, Modifier.weight(1f), minHeight = 96.dp)
        }
        val text = received
        when {
            sent -> Note(stringResource(R.string.clip_sent), color = look.good)
            text != null && text.isEmpty() -> Note(stringResource(R.string.clip_empty))
            text != null -> Note(stringResource(R.string.clip_received, text.take(120)), color = look.good)
        }
    }
}

/** Something Windows can open by name. */
private class Program(val icon: Int, val name: Int, val target: String)

private val PROGRAMS = listOf(
    Program(R.drawable.ic_globe, R.string.open_browser, "https://www.google.com"),
    Program(R.drawable.ic_film, R.string.open_youtube, "https://www.youtube.com"),
    Program(R.drawable.ic_send, R.string.open_telegram, "https://web.telegram.org"),
    Program(R.drawable.ic_folder, R.string.open_explorer, "explorer"),
    Program(R.drawable.ic_document, R.string.open_word, "winword"),
    Program(R.drawable.ic_table, R.string.open_excel, "excel"),
    Program(R.drawable.ic_slides, R.string.open_powerpoint, "powerpnt"),
    Program(R.drawable.ic_calculator, R.string.open_calc, "calc"),
    Program(R.drawable.ic_note, R.string.open_notepad, "notepad"),
    Program(R.drawable.ic_chart, R.string.open_taskmgr, "taskmgr"),
    Program(R.drawable.ic_sliders, R.string.open_settings, "ms-settings:"),
    Program(R.drawable.ic_camera, R.string.open_camera, "microsoft.windows.camera:")
)

/** Programs and sites: one touch opens them on the computer. */
@Composable
fun ProgramsPage(vm: MainViewModel, onBack: () -> Unit) {
    val links by vm.links.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var removed by remember { mutableStateOf<QuickLink?>(null) }
    androidx.compose.foundation.layout.Box {
        Page(stringResource(R.string.programs), onBack) {
            for (link in links) Line(link.name, icon = R.drawable.ic_link, note = link.target.removePrefix("https://"), onClick = { vm.open(link.target) }, iconOn = true) {
                SignKey(R.drawable.ic_trash, stringResource(R.string.remove_named, link.name), {
                    vm.removeLink(link)
                    removed = link
                }, Modifier.size(46.dp), size = 20.dp)
            }
            WordKey(stringResource(R.string.link_add), { adding = true }, Modifier.fillMaxWidth(), KeyKind.MAIN, R.drawable.ic_add, minHeight = 52.dp)
            Grid(PROGRAMS, 3) { p -> Tile(p.icon, stringResource(p.name), { vm.open(p.target) }, Modifier.weight(1f)) }
        }
        AddLink(vm, adding) { adding = false }
        Flash(
            removed?.let { stringResource(R.string.removed_named, it.name) }, { removed = null }, Modifier.align(Alignment.BottomCenter), stringResource(R.string.undo)
        ) {
            removed?.let { vm.restoreLink(it) }
            removed = null
        }
    }
}

@Composable
private fun AddLink(vm: MainViewModel, open: Boolean, onClose: () -> Unit) {
    Sheet(open, onClose, stringResource(R.string.link_add)) {
        var target by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var wrong by rememberSaveable { mutableStateOf(false) }
        Field(target, { target = it; wrong = false }, stringResource(R.string.link_target), Modifier.fillMaxWidth(), KeyboardOptions(keyboardType = KeyboardType.Uri), wrong = wrong)
        if (wrong) Note(stringResource(R.string.link_wrong), color = LocalLook.current.bad)
        Field(name, { name = it }, stringResource(R.string.link_name), Modifier.fillMaxWidth())
        MainKey(stringResource(R.string.save), { if (vm.addLink(name, target)) onClose() else wrong = true }, enabled = target.isNotBlank())
    }
}
