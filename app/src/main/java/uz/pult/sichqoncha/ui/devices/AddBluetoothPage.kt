package uz.pult.sichqoncha.ui.devices

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.bt.BtAppStatus
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.hid.HidHint
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SystemScreens
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Notice
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Tone
import uz.pult.sichqoncha.ui.look.WordKey

private const val VISIBLE_SECONDS = 180

/** Permissions the app asks for: Bluetooth on Android 12+, notifications on 13+. */
fun runtimePermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.BLUETOOTH_ADVERTISE)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

/** The phone becomes a Bluetooth mouse and keyboard: no program is needed on the other side. */
@Composable
fun AddBluetoothPage(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.hidState.collectAsStateWithLifecycle()
    val paired by vm.paired.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var visible by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshBluetooth()
        vm.startHid()
    }
    val switchOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refreshBluetooth()
        vm.startHid()
    }
    val show = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { visible = it.resultCode != Activity.RESULT_CANCELED }
    LaunchedEffect(Unit) {
        vm.refreshBluetooth()
        vm.startHid()
    }
    LaunchedEffect(state.status) { if (state.status == HidStatus.READY) vm.refreshPaired() }
    LeaveWhenConnected(vm, setOf(DeviceKind.BLUETOOTH), onDone)
    val phone = vm.phoneName() ?: stringResource(R.string.this_phone)
    val status = state.status
    val ready = status == HidStatus.READY || status == HidStatus.CONNECTING || status == HidStatus.CONNECTED
    Page(stringResource(R.string.add_bt), onBack) {
        if (status in setOf(HidStatus.UNSUPPORTED, HidStatus.OLD_ANDROID, HidStatus.NOT_AVAILABLE, HidStatus.REGISTER_FAILED)) {
            Notice(
                stringResource(
                    when (status) {
                        HidStatus.UNSUPPORTED -> R.string.bt_none
                        HidStatus.OLD_ANDROID -> R.string.bt_old
                        HidStatus.REGISTER_FAILED -> R.string.bt_taken
                        else -> R.string.bt_not_available
                    }
                ), Tone.BAD
            ) {
                MainKey(stringResource(R.string.add_pc), { onNavigate(Routes.ADD_PC) }, icon = R.drawable.ic_laptop)
                if (status == HidStatus.REGISTER_FAILED || status == HidStatus.NOT_AVAILABLE) WordKey(stringResource(R.string.again), { vm.restartHid() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_restart)
            }
            return@Page
        }
        // Exactly one thing to do at a time.
        StepPlate(1, stringResource(R.string.bt_step1), done = ready) {
            when (status) {
                HidStatus.NO_PERMISSION -> MainKey(stringResource(R.string.bt_permission), { permission.launch(runtimePermissions()) }, icon = R.drawable.ic_shield)
                HidStatus.BLUETOOTH_OFF -> MainKey(stringResource(R.string.bt_switch_on), {
                    try {
                        switchOn.launch(SystemScreens.enableBluetoothIntent())
                    } catch (e: SecurityException) {
                        SystemScreens.bluetooth(context)
                    }
                }, icon = R.drawable.ic_bluetooth)
                HidStatus.STOPPED, HidStatus.STARTING -> Note(stringResource(R.string.bt_starting))
                else -> Unit
            }
        }
        StepPlate(2, stringResource(R.string.bt_step2), done = visible || status == HidStatus.CONNECTED, active = ready) {
            if (ready && !visible) MainKey(stringResource(R.string.bt_show), {
                try {
                    show.launch(SystemScreens.discoverableIntent(VISIBLE_SECONDS))
                } catch (e: SecurityException) {
                    visible = false
                }
            }, icon = R.drawable.ic_eye)
            if (visible) Note(stringResource(R.string.bt_visible), color = LocalLook.current.good)
        }
        StepPlate(3, stringResource(R.string.bt_step3, phone), active = ready) { Note(stringResource(R.string.bt_step3_note)) }
        if (state.hint != HidHint.NONE) Notice(stringResource(R.string.bt_fix), Tone.BAD) {
            WordKey(stringResource(R.string.bt_settings), { SystemScreens.bluetooth(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_bluetooth)
        }
        if (ready && paired.isNotEmpty()) {
            Heading(stringResource(R.string.bt_paired))
            for (device in paired) Line(
                device.name, icon = if (device.isComputer) R.drawable.ic_laptop else R.drawable.ic_bluetooth,
                note = if (status == HidStatus.CONNECTING && state.hostAddress == device.address) stringResource(R.string.state_coming) else null,
                onClick = { vm.connectHid(device.address) }
            ) {
                SignKey(R.drawable.ic_trash, stringResource(R.string.bt_unpair, device.name), { if (!vm.forgetPairing(device.address)) SystemScreens.bluetooth(context) }, Modifier.size(46.dp), size = 20.dp)
            }
        }
    }
}

/** Bluetooth together with the PC program: for phones that can not be a Bluetooth mouse themselves. */
@Composable
fun BtProgramPage(vm: MainViewModel, onBack: () -> Unit, onDone: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.btAppState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.startBtApp() }
    val switchOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.startBtApp() }
    LaunchedEffect(Unit) { vm.startBtApp() }
    LaunchedEffect(state.status) { if (state.status == BtAppStatus.CONNECTED) onDone() }
    Page(stringResource(R.string.pc_by_bluetooth), onBack) {
        StepPlate(1, stringResource(R.string.btp_step1)) {
            Note(stringResource(R.string.btp_step1_note))
            WordKey(stringResource(R.string.bt_settings), { SystemScreens.bluetooth(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_bluetooth)
        }
        StepPlate(2, stringResource(R.string.btp_step2)) { WordKey(stringResource(R.string.pc_send_again), { onNavigate(Routes.ADD_PC) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_send) }
        StepPlate(3, stringResource(R.string.btp_step3), done = state.status == BtAppStatus.CONNECTED) {
            when (state.status) {
                BtAppStatus.NO_PERMISSION -> MainKey(stringResource(R.string.bt_permission), { permission.launch(runtimePermissions()) }, icon = R.drawable.ic_shield)
                BtAppStatus.BLUETOOTH_OFF -> MainKey(stringResource(R.string.bt_switch_on), {
                    try {
                        switchOn.launch(SystemScreens.enableBluetoothIntent())
                    } catch (e: SecurityException) {
                        SystemScreens.bluetooth(context)
                    }
                }, icon = R.drawable.ic_bluetooth)
                BtAppStatus.LISTENING -> Note(stringResource(R.string.pc_waiting))
                BtAppStatus.UNSUPPORTED -> Note(stringResource(R.string.bt_none), color = LocalLook.current.bad)
                BtAppStatus.IDLE, BtAppStatus.FAILED -> MainKey(stringResource(R.string.again), { vm.startBtApp() }, icon = R.drawable.ic_restart)
                BtAppStatus.CONNECTED -> Unit
            }
        }
    }
}
