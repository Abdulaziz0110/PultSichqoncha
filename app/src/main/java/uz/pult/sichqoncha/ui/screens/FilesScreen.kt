package uz.pult.sichqoncha.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.Lan
import uz.pult.engine.SharedFile
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.share.ReceivedFile
import uz.pult.sichqoncha.share.ShareError
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.IconBadge
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Page
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.StatusLine
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.startActivitySafely

/** Sends files to the connected computer, or to any screen with a browser, and receives files from it. */
@Composable
fun FilesScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val net by vm.netState.collectAsStateWithLifecycle()
    val share by vm.shareState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var noPicker by remember { mutableStateOf(false) }
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addFiles(uris)
    }
    val connected = net.status == NetStatus.CONNECTED
    KeepAddressesFresh(vm, share.running)

    Page(stringResource(R.string.files_title), onBack) {
        if (share.error == ShareError.CANNOT_START) NoteCard(stringResource(R.string.share_cannot_start), Tone.BAD)
        if (share.error == ShareError.CANNOT_READ_FILE) NoteCard(stringResource(R.string.files_cannot_read), Tone.BAD)
        if (noPicker) NoteCard(stringResource(R.string.files_no_picker), Tone.BAD)

        MainButton(
            stringResource(if (share.files.isEmpty()) R.string.files_pick else R.string.files_pick_more),
            onClick = {
                try {
                    pickLauncher.launch(arrayOf("*/*"))
                } catch (e: ActivityNotFoundException) {
                    noPicker = true
                }
            },
            icon = R.drawable.ic_folder
        )
        if (share.files.isEmpty()) Hint(stringResource(R.string.files_pick_hint))
        for (file in share.files) {
            FileRow(file, connected, onSend = { open -> vm.sendFileToPc(file.id, open) }, onRemove = { vm.removeFile(file.id) })
        }

        SectionTitle(stringResource(R.string.files_computer))
        Panel {
            if (connected) {
                StatusLine(stringResource(R.string.status_connected_to, net.hostName ?: stringResource(R.string.unknown_computer)), Tone.GOOD)
                Hint(stringResource(R.string.files_connected_text))
            } else {
                Hint(stringResource(R.string.files_pc_text))
                SoftButton(stringResource(R.string.connect_windows_title), { onNavigate(Routes.QUICK) }, Modifier.fillMaxWidth(), R.drawable.ic_laptop)
            }
        }

        SectionTitle(stringResource(R.string.files_screens))
        Panel {
            Hint(stringResource(R.string.files_screen_text))
            if (share.running) {
                AddressBlock(share)
                QrBlock(share)
                SoftButton(stringResource(R.string.stop), { vm.stopSharing() }, Modifier.fillMaxWidth())
            } else {
                SoftButton(stringResource(R.string.files_start), { vm.startSharing() }, Modifier.fillMaxWidth(), R.drawable.ic_tv)
            }
        }

        if (share.received.isNotEmpty()) {
            SectionTitle(stringResource(R.string.files_received))
            for (file in share.received) ReceivedRow(file) { openFile(context, file) }
        }
        if (share.transfers.isNotEmpty()) {
            SectionTitle(stringResource(R.string.files_transfers))
            Panel {
                for (transfer in share.transfers) TransferRow(transfer)
            }
        }
        Hint(stringResource(R.string.files_note))
    }
}

private fun openFile(context: Context, file: ReceivedFile) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (startActivitySafely(context, view)) return
    // No app opens this type: offer to pass it on instead.
    val send = Intent(Intent.ACTION_SEND).setType(file.mime).putExtra(Intent.EXTRA_STREAM, file.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivitySafely(context, Intent.createChooser(send, file.name))
}

@Composable
private fun FileRow(file: SharedFile, connected: Boolean, onSend: (Boolean) -> Unit, onRemove: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(R.drawable.ic_note)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (file.size >= 0) Hint(Lan.formatSize(file.size))
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.files_remove))
            }
        }
        if (connected) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton(stringResource(R.string.files_send_open), { onSend(true) }, Modifier.weight(1f))
                SoftButton(stringResource(R.string.files_send), { onSend(false) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ReceivedRow(file: ReceivedFile, onOpen: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(R.drawable.ic_download)
            Spacer(Modifier.width(12.dp))
            Text(file.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            SoftButton(stringResource(R.string.files_open), onOpen)
        }
    }
}
