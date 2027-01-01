package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.net.NetError
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.IconBadge
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.StatusLine
import uz.pult.sichqoncha.ui.StepCard
import uz.pult.sichqoncha.ui.SystemScreens
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.theme.LocalExtra

/** The phone calls the computer: the user picks it from the list (or types the address) and enters the code. */
@Composable
fun NetScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.netState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var host by remember { mutableStateOf(vm.savedHost()) }
    var code by remember { mutableStateOf(vm.savedCode()) }

    LaunchedEffect(Unit) { vm.discoverComputers() }

    val (statusText, tone) = when (state.status) {
        NetStatus.IDLE -> stringResource(R.string.status_not_connected) to Tone.INFO
        NetStatus.SEARCHING -> stringResource(R.string.net_searching) to Tone.WAIT
        NetStatus.CONNECTING -> stringResource(R.string.connecting_to, state.hostName ?: "") to Tone.WAIT
        NetStatus.CONNECTED -> stringResource(R.string.status_connected_to, state.hostName ?: stringResource(R.string.unknown_computer)) to Tone.GOOD
    }
    val errorText = when (state.error) {
        NetError.NONE -> null
        NetError.WRONG_CODE -> stringResource(R.string.net_err_code)
        NetError.UNREACHABLE -> stringResource(R.string.net_err_unreachable)
        NetError.BAD_ANSWER -> stringResource(R.string.net_err_answer)
        NetError.LOST -> stringResource(R.string.net_err_lost)
        NetError.BAD_CODE_FORMAT -> stringResource(R.string.net_err_code_format)
        NetError.BAD_ADDRESS -> stringResource(R.string.net_err_address)
    }

    Page(stringResource(R.string.connect_manual_title), onBack) {
        StatusLine(statusText, tone)
        if (state.status == NetStatus.SEARCHING || state.status == NetStatus.CONNECTING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (errorText != null) NoteCard(errorText, Tone.BAD)
        if (state.status == NetStatus.CONNECTED) {
            MainButton(stringResource(R.string.open_control), { onNavigate(Routes.CONTROL) })
            SoftButton(stringResource(R.string.disconnect), { vm.disconnectNetwork() }, Modifier.fillMaxWidth())
        }

        StepCard(1, stringResource(R.string.net_step2)) {
            Hint(stringResource(R.string.net_step2_text))
            SoftButton(stringResource(R.string.get_program_from_phone), { onNavigate(Routes.QUICK) }, Modifier.fillMaxWidth(), R.drawable.ic_download)
        }

        StepCard(2, stringResource(R.string.net_step3), done = state.status == NetStatus.CONNECTED) {
            for (found in state.found) {
                val address = found.address + ":" + found.port
                Panel(
                    onClick = { host = address },
                    color = if (host == address) MaterialTheme.colorScheme.primaryContainer else LocalExtra.current.card
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(R.drawable.ic_laptop)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(found.name, style = MaterialTheme.typography.titleMedium)
                            Hint(found.address)
                        }
                        if (host == address) Text(stringResource(R.string.net_picked), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (state.found.isEmpty() && state.status == NetStatus.IDLE) Hint(stringResource(R.string.net_found_none))
            SoftButton(
                stringResource(R.string.net_search),
                { vm.discoverComputers() },
                Modifier.fillMaxWidth(),
                R.drawable.ic_search,
                enabled = state.status == NetStatus.IDLE
            )
            OutlinedTextField(
                value = host,
                onValueChange = { host = it.trim() },
                label = { Text(stringResource(R.string.net_address)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            OutlinedTextField(
                value = code,
                onValueChange = { value -> code = value.filter { it.isDigit() }.take(6) },
                label = { Text(stringResource(R.string.net_code)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            MainButton(
                stringResource(R.string.connect),
                { vm.connectNetwork(host, code) },
                enabled = host.isNotBlank() && code.length == 6 && state.status != NetStatus.CONNECTING
            )
        }
        NoteCard(stringResource(R.string.net_troubleshoot)) {
            SoftButton(stringResource(R.string.open_hotspot_settings), { SystemScreens.tethering(context) })
        }
    }
}
