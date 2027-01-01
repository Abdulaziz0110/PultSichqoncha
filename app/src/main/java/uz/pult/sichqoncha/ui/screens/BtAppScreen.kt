package uz.pult.sichqoncha.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.bt.BtAppStatus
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

@Composable
fun BtAppScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val state by vm.btAppState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.startBtApp()
    }
    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.startBtApp()
    }
    val status = state.status
    val (text, tone) = when (status) {
        BtAppStatus.UNSUPPORTED -> stringResource(R.string.btapp_unsupported) to Tone.BAD
        BtAppStatus.NO_PERMISSION -> stringResource(R.string.hid_no_permission) to Tone.BAD
        BtAppStatus.BLUETOOTH_OFF -> stringResource(R.string.hid_bt_off) to Tone.BAD
        BtAppStatus.IDLE -> stringResource(R.string.btapp_idle) to Tone.BAD
        BtAppStatus.LISTENING -> stringResource(R.string.btapp_listening) to Tone.WAIT
        BtAppStatus.CONNECTED -> stringResource(R.string.status_connected_to, state.pcName ?: stringResource(R.string.unknown_computer)) to Tone.GOOD
        BtAppStatus.FAILED -> stringResource(R.string.btapp_failed) to Tone.BAD
    }
    Page(stringResource(R.string.method_btapp_title), onBack) {
        StatusLine(text, tone)
        if (status == BtAppStatus.LISTENING) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (status == BtAppStatus.CONNECTED) {
            MainButton(stringResource(R.string.open_control), { onNavigate(Routes.CONTROL) })
        }
        NoteCard(stringResource(R.string.btapp_intro))
        StepCard(1, stringResource(R.string.btapp_step1)) {
            Text(stringResource(R.string.btapp_step1_text))
            SoftButton(stringResource(R.string.open_bt_settings), { SystemScreens.bluetooth(context) }, icon = R.drawable.ic_bluetooth)
        }
        StepCard(2, stringResource(R.string.btapp_step2)) {
            Text(stringResource(R.string.btapp_step2_text))
            SoftButton(stringResource(R.string.get_program_from_phone), { onNavigate(Routes.QUICK) }, icon = R.drawable.ic_download)
        }
        StepCard(3, stringResource(R.string.btapp_step3), done = status == BtAppStatus.CONNECTED) {
            Text(stringResource(R.string.btapp_step3_text))
            when (status) {
                BtAppStatus.NO_PERMISSION -> MainButton(
                    stringResource(R.string.grant_permission),
                    { permissionLauncher.launch(runtimePermissions()) }
                )
                BtAppStatus.BLUETOOTH_OFF -> MainButton(
                    stringResource(R.string.turn_on_bluetooth),
                    onClick = {
                        try {
                            enableLauncher.launch(SystemScreens.enableBluetoothIntent())
                        } catch (e: SecurityException) {
                            SystemScreens.bluetooth(context)
                        }
                    }
                )
                BtAppStatus.LISTENING, BtAppStatus.CONNECTED -> SoftButton(stringResource(R.string.stop), { vm.stopBtApp() })
                BtAppStatus.UNSUPPORTED -> Unit
                else -> MainButton(stringResource(R.string.btapp_start), { vm.startBtApp() })
            }
        }
        NoteCard(stringResource(R.string.btapp_troubleshoot))
    }
}
