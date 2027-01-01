package uz.pult.sichqoncha.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.hid.HidEvent
import uz.pult.sichqoncha.hid.HidHint
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.hid.PairedDevice
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.StatusLine
import uz.pult.sichqoncha.ui.StepCard
import uz.pult.sichqoncha.ui.SystemScreens
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.runtimePermissions
import uz.pult.sichqoncha.ui.startActivitySafely

private const val DISCOVERABLE_SECONDS = 180

@Composable
fun hidStatusText(status: HidStatus): String = stringResource(
    when (status) {
        HidStatus.UNSUPPORTED -> R.string.hid_unsupported
        HidStatus.OLD_ANDROID -> R.string.hid_old_android
        HidStatus.NO_PERMISSION -> R.string.hid_no_permission
        HidStatus.BLUETOOTH_OFF -> R.string.hid_bt_off
        HidStatus.STOPPED -> R.string.hid_stopped
        HidStatus.STARTING -> R.string.hid_starting
        HidStatus.NOT_AVAILABLE -> R.string.hid_not_available
        HidStatus.REGISTER_FAILED -> R.string.hid_register_failed
        HidStatus.READY -> R.string.hid_ready
        HidStatus.CONNECTING -> R.string.hid_connecting
        HidStatus.CONNECTED -> R.string.hid_connected
    }
)

private fun toneOf(status: HidStatus): Tone = when (status) {
    HidStatus.CONNECTED -> Tone.GOOD
    HidStatus.READY, HidStatus.CONNECTING, HidStatus.STARTING -> Tone.WAIT
    else -> Tone.BAD
}

@Composable
private fun eventText(event: HidEvent, arg: String): String = when (event) {
    HidEvent.PROFILE_REQUEST -> stringResource(R.string.ev_profile_request)
    HidEvent.PROFILE_CONNECTED -> stringResource(R.string.ev_profile_connected)
    HidEvent.PROFILE_MISSING -> stringResource(R.string.ev_profile_missing)
    HidEvent.PROFILE_DISCONNECTED -> stringResource(R.string.ev_profile_disconnected)
    HidEvent.PROXY_REFUSED -> stringResource(R.string.ev_proxy_refused)
    HidEvent.PROXY_TIMEOUT -> stringResource(R.string.ev_proxy_timeout)
    HidEvent.REGISTER_ACCEPTED -> stringResource(R.string.ev_register_accepted)
    HidEvent.REGISTER_REJECTED -> stringResource(R.string.ev_register_rejected)
    HidEvent.REGISTERED -> stringResource(R.string.ev_registered)
    HidEvent.UNREGISTERED -> stringResource(R.string.ev_unregistered)
    HidEvent.AUTO_CONNECT -> stringResource(R.string.ev_auto_connect, arg)
    HidEvent.HOST_CONNECTING -> stringResource(R.string.ev_host_connecting, arg)
    HidEvent.HOST_CONNECTED -> stringResource(R.string.ev_host_connected, arg)
    HidEvent.HOST_DISCONNECTING -> stringResource(R.string.ev_host_disconnecting, arg)
    HidEvent.HOST_DISCONNECTED -> stringResource(R.string.ev_host_disconnected, arg)
    HidEvent.PROTOCOL_BOOT -> stringResource(R.string.ev_protocol_boot)
    HidEvent.PROTOCOL_REPORT -> stringResource(R.string.ev_protocol_report)
    HidEvent.CABLE_UNPLUG -> stringResource(R.string.ev_cable_unplug)
    HidEvent.TIMEOUT -> stringResource(R.string.ev_timeout)
    HidEvent.NEED_START -> stringResource(R.string.ev_need_start)
    HidEvent.CONNECT_SENT -> stringResource(R.string.ev_connect_sent, arg)
    HidEvent.CONNECT_REJECTED -> stringResource(R.string.ev_connect_rejected, arg)
    HidEvent.BAD_ADDRESS -> stringResource(R.string.ev_bad_address, arg)
    HidEvent.FORGOT -> stringResource(R.string.ev_forgot, arg)
    HidEvent.FORGET_FAILED -> stringResource(R.string.ev_forget_failed, arg)
    HidEvent.STOPPED -> stringResource(R.string.ev_stopped)
    HidEvent.SEND_FAILED -> stringResource(R.string.ev_send_failed, arg)
}

@Composable
fun HidScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.hidState.collectAsStateWithLifecycle()
    val paired by vm.paired.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var discoverableFor by remember { mutableIntStateOf(0) }
    var showLog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshBluetooth()
        vm.startHid()
    }
    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refreshBluetooth()
        vm.startHid()
    }
    val discoverableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        discoverableFor = if (result.resultCode == Activity.RESULT_CANCELED) 0 else DISCOVERABLE_SECONDS
    }

    LaunchedEffect(Unit) {
        vm.refreshBluetooth()
        if (state.status == HidStatus.STOPPED) vm.startHid()
    }
    LaunchedEffect(state.status) {
        if (state.status == HidStatus.READY || state.status == HidStatus.CONNECTED) vm.refreshPairedAsync()
    }

    val phone = vm.phoneName() ?: stringResource(R.string.this_phone)
    val status = state.status
    val unusable = status == HidStatus.UNSUPPORTED || status == HidStatus.OLD_ANDROID ||
        status == HidStatus.NOT_AVAILABLE || status == HidStatus.REGISTER_FAILED
    val ready = status == HidStatus.READY || status == HidStatus.CONNECTING || status == HidStatus.CONNECTED

    Page(stringResource(R.string.method_bt_title), onBack) {
        StatusLine(hidStatusText(status), toneOf(status))
        if (status == HidStatus.CONNECTING || status == HidStatus.STARTING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (status == HidStatus.CONNECTED) {
            NoteCard(stringResource(R.string.hid_connected_to, state.hostName ?: stringResource(R.string.unknown_computer)), Tone.GOOD) {
                MainButton(stringResource(R.string.open_control), { onNavigate(Routes.CONTROL) })
            }
        }

        if (unusable) {
            NoteCard(
                stringResource(if (status == HidStatus.REGISTER_FAILED) R.string.hid_register_failed_help else R.string.hid_not_available_help),
                Tone.BAD
            ) {
                MainButton(stringResource(R.string.connect_windows_title), { onNavigate(Routes.QUICK) }, icon = R.drawable.ic_laptop)
                SoftButton(stringResource(R.string.method_btapp_title), { onNavigate(Routes.BT_APP) }, Modifier.fillMaxWidth(), R.drawable.ic_bluetooth)
                if (status == HidStatus.REGISTER_FAILED || status == HidStatus.NOT_AVAILABLE) {
                    TextButton(onClick = { vm.stopHid(); vm.startHid() }) { Text(stringResource(R.string.try_again)) }
                }
            }
        } else {
            Hint(stringResource(R.string.hid_intro))
            // Step 1: permission, Bluetooth and the mouse role of the phone
            StepCard(1, stringResource(R.string.hid_step1), done = ready) {
                when (status) {
                    HidStatus.NO_PERMISSION -> {
                        Hint(stringResource(R.string.hid_need_permission))
                        MainButton(stringResource(R.string.grant_permission), { permissionLauncher.launch(runtimePermissions()) })
                    }
                    HidStatus.BLUETOOTH_OFF -> MainButton(
                        stringResource(R.string.turn_on_bluetooth),
                        onClick = {
                            try {
                                enableLauncher.launch(SystemScreens.enableBluetoothIntent())
                            } catch (e: SecurityException) {
                                SystemScreens.bluetooth(context)
                            }
                        },
                        icon = R.drawable.ic_bluetooth
                    )
                    HidStatus.STOPPED, HidStatus.STARTING -> MainButton(
                        stringResource(R.string.hid_turn_on),
                        { vm.startHid() },
                        enabled = status != HidStatus.STARTING
                    )
                    else -> {
                        Hint(stringResource(R.string.hid_step1_ok))
                        SoftButton(stringResource(R.string.hid_turn_off), { vm.stopHid() })
                    }
                }
            }

            // Step 2: pairing from the other device
            StepCard(2, stringResource(R.string.hid_step3), done = status == HidStatus.CONNECTED) {
                Text(stringResource(R.string.hid_step3_text, phone), style = MaterialTheme.typography.bodyMedium)
                MainButton(
                    stringResource(R.string.make_discoverable),
                    onClick = {
                        val ok = try {
                            discoverableLauncher.launch(SystemScreens.discoverableIntent(DISCOVERABLE_SECONDS))
                            true
                        } catch (e: SecurityException) {
                            false
                        }
                        if (!ok) startActivitySafely(context, SystemScreens.discoverableIntent(DISCOVERABLE_SECONDS))
                    },
                    enabled = ready,
                    icon = R.drawable.ic_bluetooth
                )
                if (discoverableFor > 0) {
                    Hint(stringResource(R.string.discoverable_on, discoverableFor), color = MaterialTheme.colorScheme.primary)
                }
            }

            // Step 3: a device that was paired before
            StepCard(3, stringResource(R.string.hid_step4), done = status == HidStatus.CONNECTED) {
                Hint(stringResource(R.string.hid_step4_text))
                if (status == HidStatus.CONNECTING) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                        Text(stringResource(R.string.connecting_to, state.hostName ?: ""))
                    }
                    SoftButton(stringResource(R.string.cancel), { vm.cancelHidConnect() })
                }
                if (paired.isEmpty()) Hint(stringResource(R.string.no_paired))
                for (device in paired) {
                    PairedRow(
                        device = device,
                        enabled = status == HidStatus.READY,
                        onConnect = { vm.connectHid(device.address) },
                        onForget = {
                            if (!vm.forgetHost(device.address)) SystemScreens.bluetooth(context)
                        }
                    )
                }
                TextButton(onClick = { vm.refreshPairedAsync() }) { Text(stringResource(R.string.refresh_list)) }
            }

            if (state.hint != HidHint.NONE) {
                NoteCard(stringResource(R.string.hid_fix_pairing), Tone.BAD) {
                    SoftButton(stringResource(R.string.open_bt_settings), { SystemScreens.bluetooth(context) })
                }
            }
        }

        NoteCard(stringResource(R.string.hid_text_note))

        TextButton(onClick = { showLog = !showLog }) {
            Text(stringResource(if (showLog) R.string.hide_log else R.string.show_log))
        }
        if (showLog) {
            HorizontalDivider()
            if (state.log.isEmpty()) Hint(stringResource(R.string.log_empty))
            for (entry in state.log.asReversed()) {
                Hint(stringResource(R.string.log_line, entry.time, eventText(entry.event, entry.arg)))
            }
        }
    }
}

@Composable
private fun PairedRow(device: PairedDevice, enabled: Boolean, onConnect: () -> Unit, onForget: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (device.isComputer) stringResource(R.string.kind_computer) else device.address,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            SoftButton(stringResource(R.string.connect), onConnect, enabled = enabled)
        }
        TextButton(onClick = onForget) { Text(stringResource(R.string.forget_device)) }
    }
}
