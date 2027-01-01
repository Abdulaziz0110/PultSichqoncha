package uz.pult.sichqoncha.ui.remote

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Grid
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.WordKey

private val VOICES = listOf("uz-UZ" to R.string.voice_uz, "ru-RU" to R.string.voice_ru, "en-US" to R.string.voice_en)

/** Keys that stay above the phone keyboard. */
private val NARROW = listOf(
    Face(R.string.k_esc, 0, Keys.ESCAPE), Face(R.string.k_tab, 0, Keys.TAB), Face(R.string.k_left, 0, Keys.LEFT, R.drawable.ic_left),
    Face(R.string.k_up, 0, Keys.UP, R.drawable.ic_up), Face(R.string.k_down, 0, Keys.DOWN, R.drawable.ic_down), Face(R.string.k_right, 0, Keys.RIGHT, R.drawable.ic_right)
)

/** Corrections while the phone keyboard is open. */
private val NARROW_EDIT = listOf(
    Face(R.string.k_select_all, Modifiers.CTRL, Keys.A, R.drawable.ic_text), Face(R.string.k_copy, Modifiers.CTRL, Keys.C, R.drawable.ic_copy),
    Face(R.string.k_paste, Modifiers.CTRL, Keys.V, R.drawable.ic_clipboard), Face(R.string.k_undo_short, Modifiers.CTRL, Keys.Z, R.drawable.ic_undo)
)

/** Text that appears on the other device while it is written, speech, and all the keys of a keyboard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TypeSection(vm: MainViewModel, modifier: Modifier = Modifier) {
    val link by vm.link.collectAsStateWithLifecycle()
    val skipped by vm.skippedChars.collectAsStateWithLifecycle()
    val look = LocalLook.current
    val narrow = WindowInsets.isImeVisible
    var group by rememberSaveable { mutableStateOf(KeyGroup.MAIN) }
    val tv = link.kind == LinkKind.TV
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        TypingField(vm, autoFocus = false)
        if (skipped > 0) Note(stringResource(R.string.typing_skipped, skipped), color = look.bad)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceKeys(vm)
            SignKey(R.drawable.ic_backspace, stringResource(R.string.k_backspace), { vm.stroke(0, Keys.BACKSPACE) }, Modifier.weight(1f).height(54.dp))
            SignKey(R.drawable.ic_enter, stringResource(R.string.k_enter), { if (tv) vm.tvKey(TvKey.ENTER) else vm.stroke(0, Keys.ENTER) }, Modifier.weight(1f).height(54.dp), KeyKind.MAIN)
        }
        if (tv) {
            Note(stringResource(R.string.typing_tv_hint))
            return@Column
        }
        if (narrow) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (face in NARROW) FaceKey(face, vm, Modifier.weight(1f).height(48.dp))
            }
            Grid(NARROW_EDIT, NARROW_EDIT.size, gap = 6.dp) { face -> CaptionKey(face.icon ?: R.drawable.ic_text, stringResource(face.name), { face.press(vm) }, height = 62.dp) }
            return@Column
        }
        Choice(KeyGroup.entries.map { it to stringResource(it.title) }, group, { group = it })
        Grid(group.keys, group.columns) { face -> FaceKey(face, vm, Modifier.height(if (group.columns == 3) 57.dp else 54.dp)) }
    }
}

/** What is typed here appears on the other device at once, corrections included. */
@Composable
fun TypingField(vm: MainViewModel, autoFocus: Boolean, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val link by vm.link.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    Field(
        value = text,
        onChange = {
            vm.liveEdit(text, it)
            text = it
        },
        hint = stringResource(R.string.typing_hint),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus),
        // Automatic corrections would rewrite words that are already on the other device.
        options = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send),
        actions = KeyboardActions(onSend = {
            if (link.kind == LinkKind.TV) vm.tvKey(TvKey.ENTER) else vm.stroke(0, Keys.ENTER)
            text = ""
        }),
        end = {
            if (text.isNotEmpty()) SignKey(
                R.drawable.ic_close, stringResource(R.string.typing_clear),
                {
                    text = ""
                    vm.clearSkipped()
                }, Modifier.size(42.dp), size = 18.dp
            )
        }
    )
}

/** Speech is written in the chosen language by the speech service of the phone. */
@Composable
private fun VoiceKeys(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var missing by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) vm.typeText("$said ")
        }
    }
    val prompt = stringResource(R.string.voice_prompt)
    val at = VOICES.indexOfFirst { it.first == settings.voice }.coerceAtLeast(0)
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        SignKey(
            if (missing) R.drawable.ic_warning else R.drawable.ic_mic, stringResource(if (missing) R.string.voice_missing else R.string.voice_say),
            onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, VOICES[at].first)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
                try {
                    launcher.launch(intent)
                } catch (e: ActivityNotFoundException) {
                    missing = true
                }
            },
            modifier = Modifier.width(70.dp).height(54.dp)
        )
        // The code of the language fits on the key; its name is read aloud.
        WordKey(VOICES[at].first.take(2).uppercase(), { vm.updateSettings { it.copy(voice = VOICES[(at + 1) % VOICES.size].first) } }, Modifier.width(54.dp), minHeight = 51.dp, label = stringResource(VOICES[at].second))
    }
}
