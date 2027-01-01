package uz.pult.sichqoncha.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NavRow
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.Tone

/** One question: what should be controlled? Each answer leads to the easiest way for that device. */
@Composable
fun ConnectScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val link by vm.link.collectAsStateWithLifecycle()
    Page(stringResource(R.string.connect_title), onBack) {
        if (link.connected) {
            NoteCard(stringResource(R.string.status_connected_to, link.name ?: stringResource(R.string.unknown_computer)), Tone.GOOD) {
                MainButton(stringResource(R.string.open_control), { onNavigate(Routes.CONTROL) })
            }
        }
        Hint(stringResource(R.string.connect_question))
        NavRow(
            R.drawable.ic_laptop,
            stringResource(R.string.connect_windows_title),
            stringResource(R.string.connect_windows_text),
            { onNavigate(Routes.QUICK) },
            highlighted = true
        )
        NavRow(
            R.drawable.ic_tv,
            stringResource(R.string.connect_panel_title),
            stringResource(R.string.connect_panel_text),
            { onNavigate(Routes.HID) }
        )
        SectionTitle(stringResource(R.string.connect_other))
        NavRow(
            R.drawable.ic_wifi,
            stringResource(R.string.connect_manual_title),
            stringResource(R.string.connect_manual_text),
            { onNavigate(Routes.NET) }
        )
        NavRow(
            R.drawable.ic_bluetooth,
            stringResource(R.string.method_btapp_title),
            stringResource(R.string.connect_btapp_text),
            { onNavigate(Routes.BT_APP) }
        )
    }
}
