package uz.pult.sichqoncha.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import uz.pult.engine.Lan
import uz.pult.engine.Transfer
import uz.pult.engine.TransferKind
import uz.pult.engine.Visitor
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.share.ShareUiState
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.SystemScreens

private const val ADDRESS_REFRESH_MS = 3000L

/** Keeps the shown address right while the phone changes networks. */
@Composable
fun KeepAddressesFresh(vm: MainViewModel, running: Boolean) {
    LaunchedEffect(running) {
        while (running) {
            vm.refreshAddresses()
            delay(ADDRESS_REFRESH_MS)
        }
    }
}

@Composable
fun NoNetwork() {
    val context = LocalContext.current
    Text(stringResource(R.string.share_no_network), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    SoftButton(stringResource(R.string.open_wifi_settings), { SystemScreens.wifi(context) }, Modifier.fillMaxWidth(), R.drawable.ic_wifi)
    SoftButton(stringResource(R.string.open_hotspot_settings), { SystemScreens.tethering(context) }, Modifier.fillMaxWidth())
}

/** The address to type into the browser of the computer or screen. */
@Composable
fun AddressBlock(state: ShareUiState) {
    if (state.addresses.isEmpty()) {
        NoNetwork()
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (address in state.addresses) {
            Text(
                stringResource(R.string.share_address_short, address, state.port),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
        if (state.addresses.size > 1) Hint(stringResource(R.string.share_many_addresses))
        Hint(stringResource(R.string.share_allow_hint, state.pin))
    }
}

/** QR code another phone or tablet can scan: it opens the page without a PIN. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, side: Dp = 208.dp) {
    val matrix = remember(text) { qrMatrix(text) } ?: return
    val description = stringResource(R.string.share_qr)
    Canvas(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(Color.White)
            .padding(14.dp)
            .size(side)
            .semantics { contentDescription = description }
    ) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                // Slightly larger cells hide the hair lines between them.
                if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
            }
        }
    }
}

private fun qrMatrix(text: String): BitMatrix? = try {
    QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
} catch (e: WriterException) {
    null
}

@Composable
fun QrBlock(state: ShareUiState) {
    val address = state.addresses.firstOrNull() ?: return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QrCode(stringResource(R.string.share_qr_address, address, state.port, state.loginKey))
        Hint(stringResource(R.string.share_qr_hint))
    }
}

/** A browser asks to be let in: the user compares the number and allows it with one touch. */
@Composable
fun VisitorDialog(visitor: Visitor, onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(stringResource(R.string.visitor_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.visitor_text, visitor.device.ifBlank { visitor.address }))
                Text(
                    visitor.number.toString(),
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
                Hint(stringResource(R.string.visitor_hint))
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.visitor_allow)) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.visitor_refuse)) } }
    )
}

@Composable
fun TransferRow(transfer: Transfer) {
    val done = transfer.finished && !transfer.failed
    val label = when (transfer.kind) {
        TransferKind.PROGRAM -> stringResource(R.string.transfer_program)
        TransferKind.TO_SCREEN ->
            if (done) stringResource(R.string.transfer_out_done, transfer.name) else stringResource(R.string.transfer_out, transfer.name)
        TransferKind.FROM_COMPUTER ->
            if (done) stringResource(R.string.transfer_in_done, transfer.name) else stringResource(R.string.transfer_in, transfer.name)
    }
    val result = when {
        transfer.failed -> stringResource(R.string.transfer_failed)
        transfer.finished -> stringResource(R.string.transfer_done, Lan.formatSize(transfer.done))
        else -> Lan.formatSize(transfer.done)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            result,
            style = MaterialTheme.typography.bodySmall,
            color = if (transfer.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )
        if (!transfer.finished && transfer.total > 0) {
            val fraction = (transfer.done.toFloat() / transfer.total).coerceIn(0f, 1f)
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}
