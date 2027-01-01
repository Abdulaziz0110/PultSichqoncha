package uz.pult.sichqoncha.ui.screens

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import uz.pult.engine.PcInfo
import uz.pult.engine.TransferKind
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.share.ShareError
import uz.pult.sichqoncha.share.ShareUiState
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainActivity
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.Segments
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.StepCard
import uz.pult.sichqoncha.ui.SystemScreens
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.startActivitySafely
import uz.pult.sichqoncha.ui.theme.Brand

private const val EXE_TYPE = "application/octet-stream"

private enum class SaveResult { NONE, SAVED, FAILED }

/** The program gets to the computer by any handy way, is opened there once and connects to the phone by itself. */
@Composable
fun QuickScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val net by vm.netState.collectAsStateWithLifecycle()
    val share by vm.shareState.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val connected = net.status == NetStatus.CONNECTED

    // The page of the phone is opened only for the first connection and closed once the program is connected.
    var openedHere by remember { mutableStateOf(false) }
    LaunchedEffect(connected) {
        if (!connected) {
            openedHere = !share.running
            vm.startQuick()
        } else if (openedHere) {
            openedHere = false
            vm.stopSharing()
        }
    }
    KeepAddressesFresh(vm, share.running)

    Page(stringResource(R.string.connect_windows_title), onBack) {
        if (connected) {
            ConnectedPart(vm, net.hostName ?: stringResource(R.string.unknown_computer), info, onNavigate)
        } else {
            WaitingPart(vm, share, net.listening)
        }
    }
}

@Composable
private fun ConnectedPart(vm: MainViewModel, name: String, info: PcInfo?, onNavigate: (String) -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Brand.Navy, contentColor = Brand.OnNavy) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LinkPicture(
                connected = true,
                waiting = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            )
            Text(stringResource(R.string.quick_connected, name), style = MaterialTheme.typography.headlineSmall)
            MainButton(stringResource(R.string.open_control), { onNavigate(Routes.CONTROL) }, onNavy = true)
        }
    }
    if (info != null) AutostartRow(info.autostart) { vm.setPcAutostart(it) }
    NoteCard(stringResource(if (info?.autostart == true) R.string.quick_next_time_auto else R.string.quick_next_time))
}

@Composable
fun AutostartRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.autostart_title), style = MaterialTheme.typography.titleSmall)
                Hint(stringResource(R.string.autostart_text))
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun WaitingPart(vm: MainViewModel, share: ShareUiState, listening: Boolean) {
    val context = LocalContext.current
    val link by vm.link.collectAsStateWithLifecycle()
    var way by rememberSaveable { mutableIntStateOf(0) }
    val download = share.transfers.firstOrNull { it.kind == TransferKind.PROGRAM }
    val ready = share.running && listening

    if (share.error == ShareError.CANNOT_START) {
        NoteCard(stringResource(R.string.share_cannot_start), Tone.BAD) {
            SoftButton(stringResource(R.string.try_again), { vm.startQuick() })
        }
    } else if (!ready) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    if (!share.hasProgram) NoteCard(stringResource(R.string.quick_no_program), Tone.BAD)

    StepCard(1, stringResource(R.string.quick_step1)) {
        if (share.running && share.addresses.isEmpty()) {
            NoNetwork()
        } else {
            Hint(stringResource(R.string.quick_step1_text))
            SoftButton(stringResource(R.string.quick_no_wifi), { SystemScreens.tethering(context) })
        }
    }

    StepCard(2, stringResource(R.string.quick_step2), done = download?.finished == true && !download.failed) {
        Segments(
            listOf(
                stringResource(R.string.way_telegram) to R.drawable.ic_send,
                stringResource(R.string.way_browser) to R.drawable.ic_globe,
                stringResource(R.string.way_usb) to R.drawable.ic_usb
            ),
            way,
            { way = it }
        )
        when (way) {
            0 -> SendWay(vm, share.hasProgram)
            1 -> {
                Hint(stringResource(R.string.way_browser_text))
                AddressBlock(share)
                val address = share.addresses.firstOrNull()
                if (link.connected && link.kind != LinkKind.NETWORK && address != null) {
                    val url = stringResource(R.string.share_address, address, share.port)
                    MainButton(stringResource(R.string.quick_open_page), { vm.openPageOnComputer(url) })
                    Hint(stringResource(R.string.quick_open_page_hint))
                }
                if (download != null) TransferRow(download)
            }
            else -> SaveWay(vm, share.hasProgram)
        }
    }

    StepCard(3, stringResource(R.string.quick_step3)) {
        Text(stringResource(R.string.quick_step3_text), style = MaterialTheme.typography.bodyMedium)
        Hint(stringResource(R.string.quick_step3_blue))
    }

    if (ready) {
        Panel {
            Text(stringResource(R.string.quick_waiting), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Hint(stringResource(R.string.quick_trouble))
        }
    }
}

@Composable
fun SendWay(vm: MainViewModel, hasProgram: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val chooserTitle = stringResource(R.string.way_telegram_button)
    Hint(stringResource(R.string.way_telegram_text))
    MainButton(
        chooserTitle,
        onClick = {
            busy = true
            scope.launch {
                val uri = vm.programForSharing()
                if (uri != null) shareFile(context, uri, chooserTitle)
                busy = false
            }
        },
        icon = R.drawable.ic_send,
        enabled = hasProgram && !busy
    )
}

private fun shareFile(context: Context, uri: Uri, title: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(EXE_TYPE)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // This app also receives shared files; offering it here would only confuse.
    val own = arrayOf(ComponentName(context, MainActivity::class.java))
    startActivitySafely(context, Intent.createChooser(send, title).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own))
}

@Composable
private fun SaveWay(vm: MainViewModel, hasProgram: Boolean) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf(SaveResult.NONE) }
    var noPicker by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EXE_TYPE)) { uri ->
        if (uri != null) {
            scope.launch { result = if (vm.saveProgram(uri)) SaveResult.SAVED else SaveResult.FAILED }
        }
    }
    Hint(stringResource(R.string.way_usb_text))
    MainButton(
        stringResource(R.string.way_usb_button),
        onClick = {
            try {
                saveLauncher.launch(vm.programFileName())
            } catch (e: ActivityNotFoundException) {
                noPicker = true
            }
        },
        icon = R.drawable.ic_download,
        enabled = hasProgram
    )
    if (noPicker) NoteCard(stringResource(R.string.files_no_picker), Tone.BAD)
    when (result) {
        SaveResult.SAVED -> Hint(stringResource(R.string.way_usb_saved), color = MaterialTheme.colorScheme.primary)
        SaveResult.FAILED -> Hint(stringResource(R.string.way_usb_failed), color = MaterialTheme.colorScheme.error)
        SaveResult.NONE -> Unit
    }
}
