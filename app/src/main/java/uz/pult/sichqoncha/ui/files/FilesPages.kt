package uz.pult.sichqoncha.ui.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import java.util.Locale
import kotlin.math.roundToInt
import uz.pult.engine.Lan
import uz.pult.engine.SharedFile
import uz.pult.engine.Transfer
import uz.pult.engine.TransferKind
import uz.pult.engine.tv.PlayState
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.share.ReceivedFile
import uz.pult.sichqoncha.share.ShareError
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.devices.Addresses
import uz.pult.sichqoncha.ui.devices.KeepAddressesFresh
import uz.pult.sichqoncha.ui.devices.NoNetwork
import uz.pult.sichqoncha.ui.look.Heading
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.Line
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Notice
import uz.pult.sichqoncha.ui.look.Page
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Progress
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Slide
import uz.pult.sichqoncha.ui.look.Tone
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.look.rememberHeld
import uz.pult.sichqoncha.ui.startActivitySafely

private fun signOf(mime: String): Int = when {
    mime.startsWith("image/") -> R.drawable.ic_image
    mime.startsWith("video/") -> R.drawable.ic_film
    mime.startsWith("audio/") -> R.drawable.ic_music
    else -> R.drawable.ic_document
}

/** Files between the phone and a computer, a TV or any screen with a browser. */
@Composable
fun FilesPage(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val share by vm.shareState.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) vm.addFiles(uris) }
    val computer = link.connected && link.kind == LinkKind.NETWORK && info?.hasFiles == true
    KeepAddressesFresh(vm, share.running)
    Page(stringResource(R.string.files), onBack) {
        if (share.error == ShareError.CANNOT_START) Notice(stringResource(R.string.share_cannot_start), Tone.BAD)
        if (share.error == ShareError.CANNOT_READ_FILE) Notice(stringResource(R.string.files_unreadable), Tone.BAD)
        if (noPicker) Notice(stringResource(R.string.files_no_picker), Tone.BAD)
        MainKey(stringResource(if (share.files.isEmpty()) R.string.files_pick else R.string.files_pick_more), {
            try {
                picker.launch(arrayOf("*/*"))
            } catch (e: ActivityNotFoundException) {
                noPicker = true
            }
        }, icon = R.drawable.ic_folder)
        for (file in share.files) FilePlate(file, share.transfers, computer, vm, onNavigate)
        if (share.received.isNotEmpty()) {
            Heading(stringResource(R.string.files_received))
            for (file in share.received) Line(file.name, icon = R.drawable.ic_download, onClick = { openFile(context, file) }) { WordKey(stringResource(R.string.open), { openFile(context, file) }, minHeight = 42.dp) }
        }
        val coming = share.transfers.filter { it.kind == TransferKind.FROM_COMPUTER && !it.finished }
        for (t in coming) Plate { Progress(if (t.total > 0) t.done.toFloat() / t.total else 0f, text = t.name) }
        Heading(stringResource(R.string.files_screens))
        if (share.running) {
            if (share.addresses.isEmpty()) Plate { NoNetwork() } else Plate {
                Note(stringResource(R.string.files_screen_open))
                Addresses(share)
                QrCode("http://${share.addresses.first()}:${share.port}/?k=${share.loginKey}", Modifier.align(Alignment.CenterHorizontally))
                Note(stringResource(R.string.files_qr), Modifier.align(Alignment.CenterHorizontally))
                WordKey(stringResource(R.string.files_page_off), { vm.stopSharing() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_stop)
            }
        } else {
            Note(stringResource(R.string.files_screen_note))
            WordKey(stringResource(R.string.files_page_on), { vm.startSharing() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_globe, minHeight = 52.dp)
        }
    }
}

@Composable
private fun FilePlate(file: SharedFile, transfers: List<Transfer>, computer: Boolean, vm: MainViewModel, onNavigate: (String) -> Unit) {
    val look = LocalLook.current
    val last = transfers.firstOrNull { it.kind == TransferKind.TO_SCREEN && it.name == file.name }
    val media = file.mime.startsWith("image/") || file.mime.startsWith("video/") || file.mime.startsWith("audio/")
    Plate(padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            uz.pult.sichqoncha.ui.look.Sign(signOf(file.mime), size = 30.dp, tint = look.ink)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, color = look.ink, style = Words.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (file.size >= 0) Note(Lan.formatSize(file.size))
            }
            SignKey(R.drawable.ic_close, stringResource(R.string.remove_named, file.name), { vm.removeFile(file.id) }, Modifier.size(44.dp), size = 16.dp)
        }
        when {
            last == null -> Unit
            last.failed -> Note(stringResource(R.string.files_failed), color = look.bad)
            last.finished -> Note(stringResource(R.string.files_sent), color = look.good)
            last.total > 0 -> Progress(last.done.toFloat() / last.total)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (computer) {
                WordKey(stringResource(R.string.files_send), { vm.sendFileToPc(file.id, false) }, Modifier.weight(1f), KeyKind.DARK, R.drawable.ic_laptop)
                WordKey(stringResource(R.string.files_send_open), { vm.sendFileToPc(file.id, true) }, Modifier.weight(1f), KeyKind.DARK)
            }
            if (media) WordKey(stringResource(R.string.files_cast), { onNavigate(Routes.CAST) }, Modifier.weight(1f), KeyKind.DARK, R.drawable.ic_cast)
        }
        if (!computer && !media) Note(stringResource(R.string.files_need_pc))
    }
}

private fun openFile(context: Context, file: ReceivedFile) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (startActivitySafely(context, view)) return
    // No app opens this type: offer to pass it on instead.
    val send = Intent(Intent.ACTION_SEND).setType(file.mime).putExtra(Intent.EXTRA_STREAM, file.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivitySafely(context, Intent.createChooser(send, file.name))
}

/** QR code another phone or tablet can scan: it opens the page without a PIN. */
@Composable
private fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) } ?: return
    val name = stringResource(R.string.files_qr)
    Canvas(
        modifier
            .clip(Shapes.key)
            .background(Color.White)
            .padding(14.dp)
            .size(196.dp)
            .semantics { contentDescription = name }
    ) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            // Slightly larger cells hide the hair lines between them.
            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
        }
    }
}

private fun qrMatrix(text: String): BitMatrix? = try {
    QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
} catch (e: WriterException) {
    null
}

/** Pictures, videos and music of the phone on a TV. */
@Composable
fun CastPage(vm: MainViewModel, onBack: () -> Unit) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val share by vm.shareState.collectAsStateWithLifecycle()
    val look = LocalLook.current
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) vm.addFiles(uris) }
    val files = share.files.filter { it.mime.startsWith("image/") || it.mime.startsWith("video/") || it.mime.startsWith("audio/") }
    val screen = cast.screens.firstOrNull { it.id == chosen } ?: cast.screens.singleOrNull()
    LaunchedEffect(Unit) { vm.cast.search() }
    Page(stringResource(R.string.cast), onBack) {
        if (cast.active) Player(vm)
        if (cast.failed) Notice(stringResource(R.string.cast_failed), Tone.BAD)
        Heading(stringResource(R.string.cast_where), Modifier.padding(top = 0.dp))
        if (cast.searching) Plate {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator(Modifier.size(26.dp), color = look.strip, trackColor = look.line, strokeWidth = 4.dp)
                Text(stringResource(R.string.tv_searching), color = look.ink, style = Words.label)
            }
        }
        for (tv in cast.screens) Line(tv.name, icon = R.drawable.ic_tv, onClick = { chosen = tv.id }, iconOn = tv == screen)
        if (cast.searched && !cast.searching) {
            if (cast.screens.isEmpty()) Notice(stringResource(R.string.cast_none))
            WordKey(stringResource(R.string.search_again), { vm.cast.search() }, Modifier.fillMaxWidth(), icon = R.drawable.ic_search)
        }
        Heading(stringResource(R.string.cast_what))
        if (noPicker) Notice(stringResource(R.string.files_no_picker), Tone.BAD)
        for (file in files) Line(
            file.name, icon = signOf(file.mime), note = if (file.size >= 0) Lan.formatSize(file.size) else null, iconOn = cast.file?.id == file.id,
            onClick = { if (screen != null) vm.cast.play(file, screen) }
        ) { if (screen != null) SignKey(R.drawable.ic_play, stringResource(R.string.cast_play), { vm.cast.play(file, screen) }, Modifier.size(52.dp, 46.dp), KeyKind.MAIN, size = 20.dp) }
        WordKey(stringResource(if (files.isEmpty()) R.string.cast_pick else R.string.files_pick_more), {
            try {
                picker.launch(arrayOf("image/*", "video/*", "audio/*"))
            } catch (e: ActivityNotFoundException) {
                noPicker = true
            }
        }, Modifier.fillMaxWidth(), if (files.isEmpty()) KeyKind.MAIN else KeyKind.PLAIN, R.drawable.ic_folder, minHeight = 54.dp)
    }
}

internal fun clock(seconds: Int): String =
    if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60) else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)

@Composable
private fun Player(vm: MainViewModel) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val look = LocalLook.current
    val file = cast.file ?: return
    Plate(color = look.mat) {
        Text(file.name, Modifier.fillMaxWidth(), color = look.onMat, style = Words.name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Note(stringResource(R.string.cast_on, cast.screen?.name.orEmpty()), Modifier.align(Alignment.CenterHorizontally), color = look.onMatMuted)
        if (cast.total > 0) {
            val (at, hold) = rememberHeld(cast.seconds.toFloat())
            Slide(at, { hold(it) }, stringResource(R.string.cast_position), range = 0f..cast.total.toFloat(), dark = true, onDone = {
                vm.cast.seek(at.roundToInt())
                hold(null)
            })
            Row {
                Text(clock(at.roundToInt()), Modifier.weight(1f), color = look.onMat, style = Words.label)
                Text(clock(cast.total), color = look.onMat, style = Words.label)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cast.total > 0) SignKey(R.drawable.ic_rewind, stringResource(R.string.p_back_10), { vm.cast.seek(cast.seconds - 10) }, Modifier.weight(1f).height(60.dp), KeyKind.DARK)
            if (!file.mime.startsWith("image/")) SignKey(
                if (cast.play == PlayState.PLAYING) R.drawable.ic_pause else R.drawable.ic_play, stringResource(R.string.k_play), { vm.cast.pauseOrResume() }, Modifier.weight(1.3f).height(60.dp), KeyKind.MAIN, size = 32.dp
            )
            if (cast.total > 0) SignKey(R.drawable.ic_forward, stringResource(R.string.p_forward_10), { vm.cast.seek(cast.seconds + 10) }, Modifier.weight(1f).height(60.dp), KeyKind.DARK)
            SignKey(R.drawable.ic_stop, stringResource(R.string.p_stop), { vm.cast.stop() }, Modifier.weight(1f).height(60.dp), KeyKind.DARK)
        }
        cast.volume?.let { level ->
            val (shown, hold) = rememberHeld(level.toFloat())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                uz.pult.sichqoncha.ui.look.Sign(R.drawable.ic_volume_up, tint = look.onMat)
                Slide(shown, { hold(it) }, stringResource(R.string.volume), Modifier.weight(1f), 0f..100f, dark = true, onDone = {
                    vm.cast.volume(shown.roundToInt())
                    hold(null)
                })
            }
        }
    }
}
