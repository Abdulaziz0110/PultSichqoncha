package uz.pult.sichqoncha.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlin.math.roundToInt
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.PcProtocol
import uz.pult.engine.PowerAction
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.MyButton
import uz.pult.sichqoncha.data.Step
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Field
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
import uz.pult.sichqoncha.ui.look.Slide
import uz.pult.sichqoncha.ui.look.Tile
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

/** Ready buttons: one touch and they can be used or changed. */
private class Ready(val name: Int, val icon: Int, val steps: List<Step>)

private val READY = listOf(
    Ready(R.string.ready_film, 2, listOf(Step.Open("https://www.youtube.com"), Step.Wait(4), Step.Press(0, Keys.F11), Step.Volume(60))),
    Ready(R.string.ready_lesson, 1, listOf(Step.Open("powerpnt"), Step.Volume(40))),
    Ready(R.string.ready_music, 3, listOf(Step.Open("https://music.youtube.com"), Step.Volume(30))),
    Ready(R.string.ready_leave, 6, listOf(Step.Press(Modifiers.CTRL, Keys.S), Step.Wait(1), Step.Media(ConsumerKeys.MUTE), Step.Power(PowerAction.LOCK)))
)

/** Makes or changes a button that does several things at once. */
@Composable
fun ButtonPage(vm: MainViewModel, id: String, onBack: () -> Unit) {
    val buttons by vm.buttons.collectAsStateWithLifecycle()
    val old = remember(id) { buttons.firstOrNull { it.id == id } }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var icon by rememberSaveable { mutableIntStateOf(old?.icon ?: 0) }
    val steps = remember { mutableStateListOf<Step>().apply { addAll(old?.steps.orEmpty()) } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val usual = stringResource(R.string.my_usual_name)
    androidx.compose.foundation.layout.Box {
        Page(stringResource(if (old == null) R.string.my_new else R.string.my_change), onBack) {
            if (old == null && steps.isEmpty()) {
                Heading(stringResource(R.string.ready))
                Grid(READY, 2) { r ->
                    val readyName = stringResource(r.name)
                    Tile(BUTTON_ICONS[r.icon], readyName, {
                        name = readyName
                        icon = r.icon
                        steps.addAll(r.steps)
                    }, Modifier.weight(1f))
                }
            }
            Heading(stringResource(R.string.my_steps))
            steps.forEachIndexed { i, step ->
                Line(describe(step), icon = signOf(step)) {
                    if (i > 0) SignKey(R.drawable.ic_up, stringResource(R.string.step_up), { steps.add(i - 1, steps.removeAt(i)) }, Modifier.size(44.dp), size = 18.dp)
                    androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                    SignKey(R.drawable.ic_trash, stringResource(R.string.remove), { steps.removeAt(i) }, Modifier.size(44.dp), size = 20.dp)
                }
            }
            if (steps.size < MyButton.MAX_STEPS) WordKey(
                stringResource(R.string.step_add), { adding = true }, Modifier.fillMaxWidth(), if (steps.isEmpty()) KeyKind.MAIN else KeyKind.PLAIN, R.drawable.ic_add, minHeight = 52.dp
            )
            if (steps.isNotEmpty()) {
                Heading(stringResource(R.string.my_name))
                Field(name, { name = it.take(24) }, usual, Modifier.fillMaxWidth())
                Grid(BUTTON_ICONS.indices.toList(), 6) { i ->
                    SignKey(BUTTON_ICONS[i], stringResource(R.string.my_sign, i + 1), { icon = i }, Modifier.weight(1f).height(50.dp), if (i == icon) KeyKind.MAIN else KeyKind.PLAIN)
                }
                MainKey(stringResource(R.string.save), {
                    vm.saveButton(MyButton(old?.id ?: UUID.randomUUID().toString(), name.trim().ifBlank { usual }, icon, steps.toList()))
                    onBack()
                })
            }
            if (old != null) WordKey(stringResource(R.string.my_remove), { asking = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_trash)
        }
        AddStep(adding, { adding = false }) { steps.add(it) }
        Question(asking, stringResource(R.string.my_remove_question, old?.name.orEmpty()), stringResource(R.string.remove), {
            old?.let { vm.removeButton(it) }
            onBack()
        }, { asking = false })
    }
}

private fun signOf(step: Step): Int = when (step) {
    is Step.Press -> R.drawable.ic_keyboard
    is Step.Media -> R.drawable.ic_player
    is Step.Open -> if (step.target.startsWith("http")) R.drawable.ic_globe else R.drawable.ic_apps
    is Step.Type -> R.drawable.ic_text
    is Step.Wait -> R.drawable.ic_wait
    is Step.Volume -> R.drawable.ic_volume_up
    is Step.Power -> R.drawable.ic_power
}

/** Keys offered as steps. */
private val STEP_KEYS = listOf(
    Face(R.string.k_enter, 0, Keys.ENTER), Face(R.string.k_esc, 0, Keys.ESCAPE), Face(R.string.k_space, 0, Keys.SPACE), Face(R.string.k_tab, 0, Keys.TAB),
    Face(R.string.f5, 0, Keys.F5), Face(R.string.f11, 0, Keys.F11), Face(R.string.key_f, 0, Keys.F), Face(R.string.k_alt_tab, Modifiers.ALT, Keys.TAB),
    Face(R.string.k_save, Modifiers.CTRL, Keys.S), Face(R.string.k_copy, Modifiers.CTRL, Keys.C), Face(R.string.k_paste, Modifiers.CTRL, Keys.V), Face(R.string.k_close, Modifiers.ALT, Keys.F4),
    Face(R.string.k_desktop, Modifiers.GUI, Keys.D), Face(R.string.k_new_tab, Modifiers.CTRL, Keys.T), Face(R.string.k_close_tab, Modifiers.CTRL, Keys.W), Face(R.string.k_language_short, Modifiers.ALT or Modifiers.SHIFT, Keys.NONE)
)
private val STEP_MEDIA = listOf(
    Face(R.string.k_play, 0, ConsumerKeys.PLAY_PAUSE, media = true), Face(R.string.p_next, 0, ConsumerKeys.NEXT_TRACK, media = true),
    Face(R.string.p_previous, 0, ConsumerKeys.PREV_TRACK, media = true), Face(R.string.k_mute, 0, ConsumerKeys.MUTE, media = true)
)
private val STEP_POWER = listOf(
    PowerAction.LOCK to R.string.power_lock, PowerAction.SCREEN_OFF to R.string.power_screen, PowerAction.SLEEP to R.string.power_sleep, PowerAction.SHUTDOWN to R.string.power_off
)

@Composable
private fun describe(step: Step): String = when (step) {
    is Step.Press -> STEP_KEYS.firstOrNull { it.modifiers == step.modifiers && it.usage == step.usage }?.let { stringResource(it.name) } ?: stringResource(R.string.step_key)
    is Step.Media -> STEP_MEDIA.firstOrNull { it.usage == step.usage }?.let { stringResource(it.name) } ?: stringResource(R.string.step_key)
    is Step.Open -> stringResource(R.string.step_open_what, step.target.removePrefix("https://").removePrefix("www."))
    is Step.Type -> stringResource(R.string.step_type_what, step.text)
    is Step.Wait -> stringResource(R.string.step_wait_what, step.seconds)
    is Step.Volume -> stringResource(R.string.step_volume_what, step.level)
    is Step.Power -> stringResource(STEP_POWER.firstOrNull { it.first == step.action }?.second ?: R.string.power)
}

private enum class StepKind(val title: Int) { OPEN(R.string.step_open), KEY(R.string.step_key), TYPE(R.string.step_type), OTHER(R.string.step_other) }

@Composable
private fun AddStep(open: Boolean, onClose: () -> Unit, onAdd: (Step) -> Unit) {
    val look = LocalLook.current
    Sheet(open, onClose, stringResource(R.string.step_add)) {
        var kind by rememberSaveable { mutableStateOf(StepKind.OPEN) }
        val add: (Step) -> Unit = {
            onAdd(it)
            onClose()
        }
        Choice(StepKind.entries.map { it to stringResource(it.title) }, kind, { kind = it })
        when (kind) {
            StepKind.OPEN -> {
                var text by rememberSaveable { mutableStateOf("") }
                var wrong by rememberSaveable { mutableStateOf(false) }
                Field(text, { text = it; wrong = false }, stringResource(R.string.link_target), Modifier.fillMaxWidth(), KeyboardOptions(keyboardType = KeyboardType.Uri), wrong = wrong)
                if (wrong) Note(stringResource(R.string.link_wrong), color = look.bad)
                MainKey(stringResource(R.string.add), { PcProtocol.normalizeTarget(text)?.let { add(Step.Open(it)) } ?: run { wrong = true } }, enabled = text.isNotBlank())
            }
            StepKind.KEY -> Grid(STEP_KEYS + STEP_MEDIA, 4) { face ->
                WordKey(stringResource(face.name), { add(if (face.media) Step.Media(face.usage) else Step.Press(face.modifiers, face.usage)) }, Modifier.weight(1f), minHeight = 52.dp, style = Words.tiny)
            }
            StepKind.TYPE -> {
                var text by rememberSaveable { mutableStateOf("") }
                Field(text, { text = it.take(MyButton.MAX_TEXT) }, stringResource(R.string.step_type_hint), Modifier.fillMaxWidth(), single = false)
                MainKey(stringResource(R.string.add), { add(Step.Type(text)) }, enabled = text.isNotEmpty())
            }
            StepKind.OTHER -> {
                var level by rememberSaveable { mutableIntStateOf(40) }
                var seconds by rememberSaveable { mutableIntStateOf(2) }
                WordKey(stringResource(R.string.step_volume_what, level), { add(Step.Volume(level)) }, Modifier.fillMaxWidth(), KeyKind.MAIN, R.drawable.ic_volume_up)
                Slide(level.toFloat(), { level = it.roundToInt() }, stringResource(R.string.volume), range = 0f..100f)
                WordKey(stringResource(R.string.step_wait_what, seconds), { add(Step.Wait(seconds)) }, Modifier.fillMaxWidth(), KeyKind.MAIN, R.drawable.ic_wait)
                Slide(seconds.toFloat(), { seconds = it.roundToInt().coerceAtLeast(1) }, stringResource(R.string.step_wait), range = 1f..MyButton.MAX_WAIT.toFloat())
                Grid(STEP_POWER, 2) { (action, name) -> WordKey(stringResource(name), { add(Step.Power(action)) }, Modifier.weight(1f)) }
            }
        }
    }
}
