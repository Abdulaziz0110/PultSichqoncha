package uz.pult.sichqoncha.ui.devices

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.pult.engine.NetProtocol
import uz.pult.engine.TransferKind
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.net.NetError
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.share.ShareError
import uz.pult.sichqoncha.share.ShareUiState
import uz.pult.sichqoncha.ui.MainActivity
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SystemScreens
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Notice
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Progress
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.Tone
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.startActivitySafely

private const val EXE_TYPE = "application/octet-stream"

/** Keeps the shown address right while the phone changes networks. */
@Composable
fun KeepAddressesFresh(vm: MainViewModel, running: Boolean) {
    LaunchedEffect(running) {
        while (running) {
            vm.refreshAddresses()
            delay(3000)
        }
    }
}

/** The program gets to the computer by any handy way, is opened there once and connects to the phone by itself. */
@Composable
fun AddPcPage(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit, onNavigate: (String) -> Unit) {
    val share by vm.shareState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var way by rememberSaveable { mutableIntStateOf(0) }
    val download = share.transfers.firstOrNull { it.kind == TransferKind.PROGRAM }
    // The page of the phone is opened only for this and closed when the page is left.
    val openedHere = remember { !vm.shareState.value.running }
    LaunchedEffect(Unit) { vm.startQuick() }
    DisposableEffect(Unit) { onDispose { if (openedHere) vm.stopSharing() } }
    KeepAddressesFresh(vm, share.running)
    LeaveWhenConnected(vm, setOf(DeviceKind.PC), onDone)
    Page(stringResource(R.string.add_pc), onBack) {
        if (share.error == ShareError.CANNOT_START) Notice(stringResource(R.string.share_cannot_start), Tone.BAD) { WordKey(stringResource(R.string.again), { vm.startQuick() }) }
        if (!share.hasProgram) Notice(stringResource(R.string.pc_no_program), Tone.BAD)
        val networked = share.addresses.isNotEmpty()
        StepPlate(1, stringResource(R.string.pc_step1), done = networked) {
            if (share.running && !networked) NoNetwork() else Note(stringResource(R.string.pc_step1_note))
        }
        StepPlate(2, stringResource(R.string.pc_step2), done = download?.finished == true && !download.failed) {
            Choice(
                listOf(0 to "Telegram", 1 to stringResource(R.string.way_browser), 2 to stringResource(R.string.way_usb)), way, { way = it },
                icons = listOf(R.drawable.ic_send, R.drawable.ic_globe, R.drawable.ic_usb)
            )
            when (way) {
                0 -> SendProgram(vm, share.hasProgram)
                1 -> {
                    Note(stringResource(R.string.way_browser_note))
                    Addresses(share)
                    if (download != null && !download.finished && download.total > 0) Progress(download.done.toFloat() / download.total, text = stringResource(R.string.pc_sending))
                }
                else -> SaveProgram(vm, share.hasProgram)
            }
        }
        StepPlate(3, stringResource(R.string.pc_step3)) { Note(stringResource(R.string.pc_step3_note)) }
        Plate {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator(Modifier.size(26.dp), color = LocalLook.current.strip, trackColor = LocalLook.current.line, strokeWidth = 4.dp)
                Text(stringResource(R.string.pc_waiting), color = LocalLook.current.ink, style = Words.label)
            }
        }
        Heading(stringResource(R.string.other_ways))
        Line(stringResource(R.string.pc_by_code), icon = R.drawable.ic_numpad, note = stringResource(R.string.pc_by_code_note), onClick = { onNavigate(Routes.ADD_PC_CODE) })
        Line(stringResource(R.string.pc_by_bluetooth), icon = R.drawable.ic_bluetooth, note = stringResource(R.string.pc_by_bluetooth_note), onClick = { onNavigate(Routes.ADD_PC_BT) })
        WordKey(stringResource(R.string.open_hotspot), { SystemScreens.tethering(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_wifi)
    }
}

@Composable
fun NoNetwork() {
    val context = LocalContext.current
    Note(stringResource(R.string.no_network), color = LocalLook.current.bad)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WordKey(stringResource(R.string.open_wifi), { SystemScreens.wifi(context) }, Modifier.weight(1f), icon = R.drawable.ic_wifi)
        WordKey(stringResource(R.string.open_hotspot), { SystemScreens.tethering(context) }, Modifier.weight(1f))
    }
}

/** The address to type into the browser of the computer or screen. */
@Composable
fun Addresses(state: ShareUiState) {
    val look = LocalLook.current
    for (address in state.addresses) Text(
        "$address:${state.port}",
        Modifier
            .fillMaxWidth()
            .background(look.mat, Shapes.key)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        color = look.onMat, style = Words.title, textAlign = TextAlign.Center, maxLines = 1
    )
    if (state.running && state.addresses.isNotEmpty()) Note(stringResource(R.string.share_pin, state.pin))
}

@Composable
private fun SendProgram(vm: MainViewModel, hasProgram: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val title = stringResource(R.string.way_telegram_send)
    Note(stringResource(R.string.way_telegram_note))
    MainKey(title, {
        busy = true
        scope.launch {
            vm.programForSharing()?.let { shareFile(context, it, title) }
            busy = false
        }
    }, icon = R.drawable.ic_send, enabled = hasProgram && !busy)
}

private fun shareFile(context: Context, uri: Uri, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType(EXE_TYPE).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // This app also receives shared files; offering it here would only confuse.
    val own = arrayOf(ComponentName(context, MainActivity::class.java))
    startActivitySafely(context, Intent.createChooser(send, title).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own))
}

@Composable
private fun SaveProgram(vm: MainViewModel, hasProgram: Boolean) {
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EXE_TYPE)) { uri ->
        if (uri != null) scope.launch { saved = vm.saveProgram(uri) }
    }
    Note(stringResource(R.string.way_usb_note))
    MainKey(stringResource(R.string.way_usb_save), {
        try {
            launcher.launch(vm.programFileName())
        } catch (e: ActivityNotFoundException) {
            saved = false
        }
    }, icon = R.drawable.ic_download, enabled = hasProgram)
    when (saved) {
        true -> Note(stringResource(R.string.way_usb_saved), color = look.good)
        false -> Note(stringResource(R.string.way_usb_failed), color = look.bad)
        null -> Unit
    }
}

/** The phone calls the computer: the user picks it from the list (or types the address) and enters the code. */
@Composable
fun PcCodePage(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val state by vm.netState.collectAsStateWithLifecycle()
    var host by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.discoverComputers() }
    LeaveWhenConnected(vm, setOf(DeviceKind.PC), onDone)
    val error = when (state.error) {
        NetError.NONE -> null
        NetError.WRONG_CODE, NetError.BAD_CODE_FORMAT -> R.string.net_err_code
        NetError.UNREACHABLE -> R.string.net_err_unreachable
        NetError.BAD_ANSWER -> R.string.net_err_answer
        NetError.OLD_PROGRAM -> R.string.reconnect_pc_old
        NetError.LOST -> R.string.net_err_lost
        NetError.BAD_ADDRESS -> R.string.net_err_address
    }
    Page(stringResource(R.string.pc_by_code), onBack) {
        Note(stringResource(R.string.pc_code_note))
        for (found in state.found) {
            val address = found.address + if (found.port == NetProtocol.TCP_PORT) "" else ":" + found.port
            Line(found.name, icon = R.drawable.ic_laptop, note = address, onClick = { host = address }, iconOn = host == address)
        }
        if (state.found.isEmpty()) WordKey(
            stringResource(if (state.searching) R.string.searching else R.string.search_again), { vm.discoverComputers() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_search, enabled = !state.searching
        )
        Field(host, { host = it.trim() }, stringResource(R.string.pc_address), Modifier.fillMaxWidth(), KeyboardOptions(keyboardType = KeyboardType.Uri))
        Field(code, { text -> code = text.filter { it.isDigit() }.take(NetProtocol.CODE_LENGTH) }, stringResource(R.string.pc_code), Modifier.fillMaxWidth(), KeyboardOptions(keyboardType = KeyboardType.NumberPassword), style = Words.code)
        if (error != null) Notice(stringResource(error), Tone.BAD)
        val busy = state.status == NetStatus.CONNECTING
        MainKey(stringResource(if (busy) R.string.state_coming else R.string.connect), { vm.connectNetwork(host, code) }, icon = R.drawable.ic_plugs, enabled = host.isNotBlank() && code.length == NetProtocol.CODE_LENGTH && !busy)
    }
}
