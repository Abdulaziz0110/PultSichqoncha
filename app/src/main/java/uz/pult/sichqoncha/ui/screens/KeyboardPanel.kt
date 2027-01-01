package uz.pult.sichqoncha.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.KeyAction
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.SectionTitle

private val MAIN_KEYS = listOf(
    KeyAction(R.string.key_esc, 0, Keys.ESCAPE),
    KeyAction(R.string.key_tab, 0, Keys.TAB),
    KeyAction(R.string.key_backspace, 0, Keys.BACKSPACE, icon = R.drawable.ic_backspace),
    KeyAction(R.string.key_enter, 0, Keys.ENTER, icon = R.drawable.ic_enter),
    KeyAction(R.string.key_delete, 0, Keys.DELETE),
    KeyAction(R.string.key_home, 0, Keys.HOME),
    KeyAction(R.string.key_up, 0, Keys.UP, icon = R.drawable.ic_arrow_up),
    KeyAction(R.string.key_end, 0, Keys.END),
    KeyAction(R.string.key_win, Modifiers.GUI, Keys.NONE),
    KeyAction(R.string.key_left, 0, Keys.LEFT, icon = R.drawable.ic_arrow_left),
    KeyAction(R.string.key_down, 0, Keys.DOWN, icon = R.drawable.ic_arrow_down),
    KeyAction(R.string.key_right, 0, Keys.RIGHT, icon = R.drawable.ic_arrow_right)
)

private val EDIT_KEYS = listOf(
    KeyAction(R.string.key_copy, Modifiers.CTRL, Keys.C),
    KeyAction(R.string.key_paste, Modifiers.CTRL, Keys.V),
    KeyAction(R.string.key_cut, Modifiers.CTRL, Keys.X),
    KeyAction(R.string.key_selectall, Modifiers.CTRL, Keys.A),
    KeyAction(R.string.key_undo, Modifiers.CTRL, Keys.Z),
    KeyAction(R.string.key_redo, Modifiers.CTRL, Keys.Y),
    KeyAction(R.string.key_save, Modifiers.CTRL, Keys.S),
    KeyAction(R.string.key_find, Modifiers.CTRL, Keys.F),
    KeyAction(R.string.key_language, Modifiers.ALT or Modifiers.SHIFT, Keys.NONE)
)

private val BROWSER_KEYS = listOf(
    KeyAction(R.string.key_newtab, Modifiers.CTRL, Keys.T),
    KeyAction(R.string.key_closetab, Modifiers.CTRL, Keys.W),
    KeyAction(R.string.key_reopen, Modifiers.CTRL or Modifiers.SHIFT, Keys.T),
    KeyAction(R.string.key_page_back, Modifiers.ALT, Keys.LEFT),
    KeyAction(R.string.key_refresh, 0, Keys.F5),
    KeyAction(R.string.key_fullscreen, 0, Keys.F11)
)

private val NUMBER_KEYS: List<KeyAction> = listOf(
    R.string.num_7 to Keys.ONE + 6, R.string.num_8 to Keys.ONE + 7, R.string.num_9 to Keys.ONE + 8, R.string.key_backspace to Keys.BACKSPACE,
    R.string.num_4 to Keys.ONE + 3, R.string.num_5 to Keys.ONE + 4, R.string.num_6 to Keys.ONE + 5, R.string.num_minus to 0x2D,
    R.string.num_1 to Keys.ONE, R.string.num_2 to Keys.ONE + 1, R.string.num_3 to Keys.ONE + 2, R.string.key_tab to Keys.TAB,
    R.string.num_comma to 0x36, R.string.num_0 to Keys.ONE + 9, R.string.num_dot to 0x37, R.string.key_enter to Keys.ENTER
).map { (label, usage) ->
    KeyAction(
        label, 0, usage,
        icon = when (usage) {
            Keys.BACKSPACE -> R.drawable.ic_backspace
            Keys.ENTER -> R.drawable.ic_enter
            else -> null
        }
    )
}

private val MORE_KEYS = listOf(
    KeyAction(R.string.key_pgup, 0, Keys.PAGE_UP),
    KeyAction(R.string.key_pgdn, 0, Keys.PAGE_DOWN),
    KeyAction(R.string.key_insert, 0, Keys.INSERT),
    KeyAction(R.string.key_print, 0, Keys.PRINT_SCREEN),
    KeyAction(R.string.key_menu, 0, Keys.MENU),
    KeyAction(R.string.key_caps, 0, Keys.CAPS_LOCK)
)

private val FUNCTION_KEYS: List<KeyAction> = listOf(
    R.string.key_f1, R.string.key_f2, R.string.key_f3, R.string.key_f4, R.string.key_f5, R.string.key_f6,
    R.string.key_f7, R.string.key_f8, R.string.key_f9, R.string.key_f10, R.string.key_f11, R.string.key_f12
).mapIndexed { index, label -> KeyAction(label, 0, Keys.function(index + 1)) }

private class VoiceLanguage(val label: Int, val tag: String)

private val VOICE_LANGUAGES = listOf(
    VoiceLanguage(R.string.voice_uz, "uz-UZ"),
    VoiceLanguage(R.string.voice_ru, "ru-RU"),
    VoiceLanguage(R.string.voice_en, "en-US")
)

@Composable
fun KeyboardPanel(vm: MainViewModel, haptics: Boolean, modifier: Modifier = Modifier) {
    val skipped by vm.skippedChars.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LiveTextField(vm, autoFocus = false)
        if (skipped > 0) {
            Hint(stringResource(R.string.keyboard_skipped, skipped), color = MaterialTheme.colorScheme.error)
        } else if (link.kind == LinkKind.BLUETOOTH) {
            Hint(stringResource(R.string.keyboard_bt_note))
        }
        VoiceRow(vm)
        KeyActionGrid(actions = MAIN_KEYS, vm = vm, columns = 4, haptics = haptics, keyHeight = 52.dp)
        SectionTitle(stringResource(R.string.keyboard_edit))
        KeyActionGrid(actions = EDIT_KEYS, vm = vm, columns = 3, haptics = haptics)
        SectionTitle(stringResource(R.string.keyboard_numbers))
        KeyActionGrid(actions = NUMBER_KEYS, vm = vm, columns = 4, haptics = haptics, keyHeight = 52.dp)
        SectionTitle(stringResource(R.string.keyboard_browser))
        KeyActionGrid(actions = BROWSER_KEYS, vm = vm, columns = 3, haptics = haptics)
        SectionTitle(stringResource(R.string.keyboard_fkeys))
        KeyActionGrid(actions = FUNCTION_KEYS, vm = vm, columns = 6, haptics = haptics)
        KeyActionGrid(actions = MORE_KEYS, vm = vm, columns = 3, haptics = haptics)
    }
}

/** What is typed here appears on the computer at once, corrections included. */
@Composable
fun LiveTextField(vm: MainViewModel, autoFocus: Boolean, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = text,
        onValueChange = { newValue ->
            vm.liveEdit(text, newValue)
            text = newValue
        },
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus),
        placeholder = { Text(stringResource(R.string.keyboard_hint)) },
        shape = MaterialTheme.shapes.small,
        maxLines = 4,
        trailingIcon = {
            if (text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        text = ""
                        vm.clearSkipped()
                    }
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = stringResource(R.string.keyboard_clear),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        },
        // Automatic corrections would rewrite words that are already on the computer.
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
    )
}

/** Speech is written to the computer in the chosen language by the speech service of the phone. */
@Composable
private fun VoiceRow(vm: MainViewModel) {
    var missing by remember { mutableStateOf(false) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) vm.typeText("$said ")
        }
    }
    val prompt = stringResource(R.string.voice_prompt)
    Hint(stringResource(R.string.voice_title))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (language in VOICE_LANGUAGES) {
            Key(
                stringResource(language.label),
                onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
                    try {
                        voiceLauncher.launch(intent)
                    } catch (e: ActivityNotFoundException) {
                        missing = true
                    }
                },
                modifier = Modifier.weight(1f),
                icon = R.drawable.ic_mic,
                caption = true
            )
        }
    }
    if (missing) Hint(stringResource(R.string.voice_missing), color = MaterialTheme.colorScheme.error)
}
