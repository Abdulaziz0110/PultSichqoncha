package uz.pult.sichqoncha.ui.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.tv.AndroidTvPairing
import uz.pult.engine.tv.TvError
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.tv.TvStatus
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Notice
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Tone
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

/** TVs in the same Wi-Fi are found by themselves; a new one asks for a code or for permission once. */
@Composable
fun AddTvPage(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.tvState.collectAsStateWithLifecycle()
    val look = LocalLook.current
    var address by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.searchTvs() }
    LeaveWhenConnected(vm, setOf(DeviceKind.ANDROID_TV, DeviceKind.SAMSUNG_TV, DeviceKind.LG_TV), onDone)
    val name = state.device?.name.orEmpty()
    Page(stringResource(R.string.add_tv), {
        if (state.status != TvStatus.CONNECTED) vm.cancelTv()
        onBack()
    }) {
        when (state.status) {
            TvStatus.NEEDS_CODE, TvStatus.CHECKING_CODE -> {
                CodePlate(state.status == TvStatus.CHECKING_CODE, state.error == TvError.WRONG_CODE, vm::enterTvCode)
                WordKey(stringResource(R.string.cancel), { vm.cancelTv() }, Modifier.fillMaxWidth())
                return@Page
            }
            TvStatus.NEEDS_PERMISSION -> {
                Waiting(stringResource(R.string.tv_allow))
                WordKey(stringResource(R.string.cancel), { vm.cancelTv() }, Modifier.fillMaxWidth())
                return@Page
            }
            TvStatus.CONNECTING -> {
                Waiting(stringResource(R.string.tv_connecting, name))
                WordKey(stringResource(R.string.cancel), { vm.cancelTv() }, Modifier.fillMaxWidth())
                return@Page
            }
            TvStatus.IDLE, TvStatus.CONNECTED -> Unit
        }
        val error = when (state.error) {
            TvError.NONE -> null
            TvError.REFUSED -> R.string.tv_refused
            TvError.NOT_PAIRED, TvError.CHANGED -> R.string.reconnect_tv_pair
            TvError.WRONG_CODE -> R.string.tv_wrong_code
            TvError.UNREACHABLE, TvError.LOST -> R.string.tv_unreachable
        }
        if (error != null) Notice(stringResource(error), Tone.BAD)
        if (state.searching) Waiting(stringResource(R.string.tv_searching))
        for (tv in state.found) Line(tv.name, icon = R.drawable.ic_tv, note = kindName(DeviceKind.of(tv.kind)), onClick = { vm.connectTv(tv) }, iconOn = true)
        if (state.searched && !state.searching) {
            if (state.found.isEmpty()) Notice(stringResource(R.string.tv_none))
            WordKey(stringResource(R.string.search_again), { vm.searchTvs() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_search)
        }
        Heading(stringResource(R.string.other_ways))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(address, { address = it.trim() }, stringResource(R.string.tv_address), Modifier.weight(1f), KeyboardOptions(keyboardType = KeyboardType.Uri))
            WordKey(stringResource(R.string.connect), { vm.connectTvAt(address) }, enabled = address.count { it == '.' } == 3, minHeight = 50.dp)
        }
        Line(stringResource(R.string.add_bt), icon = R.drawable.ic_bluetooth, note = stringResource(R.string.tv_bluetooth_note), onClick = { onNavigate(Routes.ADD_BT) })
        Note(stringResource(R.string.tv_kinds), color = look.muted)
    }
}

@Composable
private fun Waiting(text: String) {
    val look = LocalLook.current
    Plate {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(Modifier.size(28.dp), color = look.strip, trackColor = look.line, strokeWidth = 4.dp)
            Text(text, color = look.ink, style = Words.label)
        }
    }
}

/** The six characters the TV shows. */
@Composable
private fun CodePlate(busy: Boolean, wrong: Boolean, onCode: (String) -> Unit) {
    val look = LocalLook.current
    var code by remember(wrong, busy) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(busy) { if (!busy) focus.requestFocus() }
    Plate(gap = 12.dp) {
        Text(stringResource(R.string.tv_code), color = look.ink, style = Words.name)
        Field(
            code, { text ->
                code = text.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(AndroidTvPairing.CODE_LENGTH).uppercase()
                if (code.length == AndroidTvPairing.CODE_LENGTH && !busy) onCode(code)
            }, "", Modifier.fillMaxWidth().focusRequester(focus),
            KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            KeyboardActions(onDone = { if (code.length == AndroidTvPairing.CODE_LENGTH) onCode(code) }), wrong = wrong, style = Words.code
        )
        if (wrong) Note(stringResource(R.string.tv_wrong_code), color = look.bad)
        MainKey(stringResource(if (busy) R.string.state_coming else R.string.connect), { onCode(code) }, enabled = code.length == AndroidTvPairing.CODE_LENGTH && !busy)
    }
}
