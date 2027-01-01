package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.IconBadge
import uz.pult.sichqoncha.ui.KeyAction
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.SoftButton

/** Something Windows can open by name. */
private class Launch(val label: Int, val icon: Int, val target: String)

private val LAUNCHES = listOf(
    Launch(R.string.open_browser, R.drawable.ic_globe, "https://www.google.com"),
    Launch(R.string.open_youtube, R.drawable.ic_video, "https://www.youtube.com"),
    Launch(R.string.open_telegram, R.drawable.ic_send, "https://web.telegram.org"),
    Launch(R.string.open_explorer, R.drawable.ic_folder, "explorer"),
    Launch(R.string.open_word, R.drawable.ic_note, "winword"),
    Launch(R.string.open_excel, R.drawable.ic_apps, "excel"),
    Launch(R.string.open_powerpoint, R.drawable.ic_slides, "powerpnt"),
    Launch(R.string.open_calc, R.drawable.ic_calculator, "calc"),
    Launch(R.string.open_notepad, R.drawable.ic_clipboard, "notepad"),
    Launch(R.string.open_settings, R.drawable.ic_sliders, "ms-settings:"),
    Launch(R.string.open_taskmgr, R.drawable.ic_activity, "taskmgr"),
    // The last tile adds the user's own site or program.
    Launch(R.string.link_save, R.drawable.ic_add, "")
)

private val WINDOWS = listOf(
    KeyAction(R.string.win_all, Modifiers.GUI, Keys.TAB, icon = R.drawable.ic_windows, caption = true),
    KeyAction(R.string.win_next, Modifiers.ALT, Keys.TAB, icon = R.drawable.ic_restart, caption = true),
    KeyAction(R.string.win_desktop, Modifiers.GUI, Keys.D, icon = R.drawable.ic_screen, caption = true),
    KeyAction(R.string.win_left, Modifiers.GUI, Keys.LEFT, icon = R.drawable.ic_arrow_left, caption = true),
    KeyAction(R.string.win_max, Modifiers.GUI, Keys.UP, icon = R.drawable.ic_fullscreen, caption = true),
    KeyAction(R.string.win_right, Modifiers.GUI, Keys.RIGHT, icon = R.drawable.ic_arrow_right, caption = true),
    KeyAction(R.string.win_min, Modifiers.GUI, Keys.DOWN, icon = R.drawable.ic_arrow_down, caption = true),
    KeyAction(R.string.win_shot, Modifiers.GUI or Modifiers.SHIFT, Keys.S, icon = R.drawable.ic_copy, caption = true),
    KeyAction(R.string.win_close, Modifiers.ALT, Keys.F4, icon = R.drawable.ic_close, caption = true)
)

/** Programs, sites, windows and the shared clipboard. */
@Composable
fun QuickPanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    val links by vm.links.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val feedback = LocalHapticFeedback.current
    var adding by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { target ->
        if (haptics) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        vm.open(target)
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle(stringResource(R.string.quick_open))
        Grid(LAUNCHES, 3) { item, cell ->
            Key(stringResource(item.label), { if (item.target.isEmpty()) adding = true else open(item.target) }, cell.heightIn(min = 76.dp), item.icon, caption = true)
        }
        if (info == null) Hint(stringResource(R.string.quick_typed_note))
        for (link in links) {
            Panel(onClick = { open(link.target) }, padding = PaddingValues(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(R.drawable.ic_link, size = 38.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(link.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            link.target,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.removeLink(link) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.link_remove, link.name))
                    }
                }
            }
        }

        SectionTitle(stringResource(R.string.quick_windows))
        KeyActionGrid(actions = WINDOWS, vm = vm, columns = 3, haptics = haptics, keyHeight = 76.dp)

        SectionTitle(stringResource(R.string.quick_clipboard))
        ClipboardPart(vm, available = info != null)
    }
    if (adding) {
        AddLinkDialog(
            onAdd = { name, target ->
                val ok = vm.addLink(name, target)
                if (ok) adding = false
                ok
            },
            onCancel = { adding = false }
        )
    }
}

@Composable
private fun ClipboardPart(vm: MainViewModel, available: Boolean) {
    val manager = LocalClipboardManager.current
    var received by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.clipboard.collect { text ->
            received = text
            sent = false
            if (text.isNotEmpty()) manager.setText(AnnotatedString(text))
        }
    }
    if (!available) {
        Hint(stringResource(R.string.clip_needs_program))
        return
    }
    SoftButton(
        stringResource(R.string.clip_to_pc),
        onClick = {
            val text = manager.getText()?.text.orEmpty()
            received = null
            sent = text.isNotEmpty() && vm.sendClipboard(text)
        },
        modifier = Modifier.fillMaxWidth(),
        icon = R.drawable.ic_laptop
    )
    SoftButton(stringResource(R.string.clip_to_phone), { vm.requestClipboard() }, Modifier.fillMaxWidth(), R.drawable.ic_clipboard)
    val text = received
    when {
        sent -> Hint(stringResource(R.string.clip_sent), color = MaterialTheme.colorScheme.primary)
        text == null -> Hint(stringResource(R.string.clip_hint))
        text.isEmpty() -> Hint(stringResource(R.string.clip_empty))
        else -> Hint(stringResource(R.string.clip_received, text.take(80)), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun AddLinkDialog(onAdd: (String, String) -> Boolean, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.link_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = target,
                    onValueChange = {
                        target = it
                        wrong = false
                    },
                    label = { Text(stringResource(R.string.link_target)) },
                    singleLine = true,
                    isError = wrong,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.link_name)) }, singleLine = true)
                Hint(
                    stringResource(if (wrong) R.string.link_wrong else R.string.link_hint),
                    color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = { wrong = !onAdd(name, target) }) { Text(stringResource(R.string.link_save)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } }
    )
}
