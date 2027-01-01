package uz.pult.sichqoncha.ui.screens

import android.text.format.DateUtils
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.PcInfo
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.SavedPc
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.net.NetError
import uz.pult.sichqoncha.net.NetStatus
import uz.pult.sichqoncha.ui.Hint
import uz.pult.sichqoncha.ui.IconBadge
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Panel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.SectionTitle
import uz.pult.sichqoncha.ui.SoftButton
import uz.pult.sichqoncha.ui.Tone
import uz.pult.sichqoncha.ui.WakeStatus
import uz.pult.sichqoncha.ui.theme.Brand
import uz.pult.sichqoncha.ui.theme.LocalExtra

/** A tile of the home screen: one panel of the control screen, or the files. */
private class Tile(val icon: Int, val label: Int, val tab: ControlTab?)

private val TILES = ControlTab.entries.filter { it != ControlTab.AIR }.map { Tile(it.icon, it.label, it) } +
    Tile(R.drawable.ic_folder, R.string.files_short, null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, onNavigate: (String) -> Unit) {
    val link by vm.link.collectAsStateWithLifecycle()
    val net by vm.netState.collectAsStateWithLifecycle()
    val computers by vm.computers.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val wake by vm.wakeStatus.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = { onNavigate(Routes.HELP) }) {
                        Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.help_title))
                    }
                    IconButton(onClick = { onNavigate(Routes.SETTINGS) }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Hero(
                    link = link,
                    info = info,
                    calling = net.status == NetStatus.CONNECTING,
                    onConnect = { onNavigate(Routes.CONNECT) },
                    onControl = { onNavigate(Routes.CONTROL) },
                    onDisconnect = { vm.disconnect() },
                    onStop = { vm.stopAll() }
                )
                if (!link.connected && computers.isNotEmpty()) {
                    if (net.error == NetError.UNREACHABLE) NoteCard(stringResource(R.string.saved_no_answer), Tone.WAIT)
                    if (wake == WakeStatus.SENT) NoteCard(stringResource(R.string.wake_sent), Tone.INFO)
                    if (wake == WakeStatus.FAILED) NoteCard(stringResource(R.string.wake_failed), Tone.BAD)
                    SectionTitle(stringResource(R.string.saved_title))
                    for (pc in computers) {
                        SavedRow(
                            pc = pc,
                            enabled = net.status != NetStatus.CONNECTING,
                            onConnect = { vm.connectSaved(pc) },
                            onWake = { vm.wakeSaved(pc) },
                            onForget = { vm.forgetSaved(pc) }
                        )
                    }
                }
                SectionTitle(stringResource(R.string.home_tools))
                Grid(TILES, 3) { tile, cell ->
                    TileButton(
                        icon = tile.icon,
                        label = stringResource(tile.label),
                        onClick = {
                            val tab = tile.tab
                            if (tab == null) {
                                onNavigate(Routes.FILES)
                            } else {
                                vm.saveTab(tab.ordinal)
                                onNavigate(if (link.connected) Routes.CONTROL else Routes.CONNECT)
                            }
                        },
                        modifier = cell
                    )
                }
                if (!link.connected) Hint(stringResource(R.string.home_tools_hint), Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

/** The navy card on top: is the computer connected, and the one button that matters now. */
@Composable
private fun Hero(
    link: LinkState,
    info: PcInfo?,
    calling: Boolean,
    onConnect: () -> Unit,
    onControl: () -> Unit,
    onDisconnect: () -> Unit,
    onStop: () -> Unit
) {
    val waiting = !link.connected && (link.busy || calling)
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Brand.Navy, contentColor = Brand.OnNavy) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LinkPicture(
                connected = link.connected,
                waiting = waiting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val title = when {
                    link.connected -> link.name ?: stringResource(R.string.unknown_computer)
                    waiting -> stringResource(R.string.status_waiting)
                    else -> stringResource(R.string.hero_off_title)
                }
                val text = when {
                    link.connected -> connectedText(link, info)
                    waiting -> stringResource(R.string.hero_waiting_text)
                    else -> stringResource(R.string.hero_off_text)
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Brand.OnNavySoft)
            }
            if (link.connected) {
                MainButton(stringResource(R.string.open_control), onControl, onNavy = true)
                NavyTextButton(stringResource(R.string.disconnect), onDisconnect)
            } else {
                MainButton(stringResource(R.string.hero_connect), onConnect, onNavy = true)
                if (waiting) NavyTextButton(stringResource(R.string.stop_waiting), onStop)
            }
        }
    }
}

@Composable
private fun connectedText(link: LinkState, info: PcInfo?): String {
    val via = stringResource(
        when (link.kind) {
            LinkKind.NETWORK -> R.string.via_network
            LinkKind.BLUETOOTH_APP -> R.string.via_btapp
            else -> R.string.via_bt
        }
    )
    val battery = info?.battery ?: return via
    return stringResource(if (info.charging) R.string.via_battery_charging else R.string.via_battery, via, battery)
}

@Composable
private fun NavyTextButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = Brand.OnNavySoft)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Phone on the left, computer on the right, and between them what the link is doing. */
@Composable
fun LinkPicture(connected: Boolean, waiting: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "link")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "phase"
    )
    val moving = waiting && !connected
    Canvas(modifier) {
        val line = 3.dp.toPx()
        val h = size.height
        val phoneW = h * 0.46f
        val screenW = h * 1.18f
        val screenH = h * 0.70f
        val gap = minOf(size.width - phoneW - screenW - line * 2, h * 1.5f)
        val left = (size.width - phoneW - gap - screenW) / 2f
        val stroke = Stroke(line)
        // Phone
        drawRoundRect(Brand.NavyRaised, Offset(left, h * 0.05f), Size(phoneW, h * 0.9f), CornerRadius(h * 0.09f))
        drawRoundRect(Brand.OnNavySoft, Offset(left, h * 0.05f), Size(phoneW, h * 0.9f), CornerRadius(h * 0.09f), stroke)
        drawLine(Brand.OnNavySoft, Offset(left + phoneW * 0.36f, h * 0.85f), Offset(left + phoneW * 0.64f, h * 0.85f), line, StrokeCap.Round)
        val finger = Offset(left + phoneW * 0.5f, h * 0.45f)
        drawCircle(Brand.Amber.copy(alpha = 0.28f), h * 0.14f, finger)
        drawCircle(Brand.Amber, h * 0.065f, finger)
        // Computer
        val sx = left + phoneW + gap
        drawRoundRect(Brand.NavyRaised, Offset(sx, h * 0.09f), Size(screenW, screenH), CornerRadius(h * 0.07f))
        drawRoundRect(if (connected) Brand.Green else Brand.OnNavySoft, Offset(sx, h * 0.09f), Size(screenW, screenH), CornerRadius(h * 0.07f), stroke)
        drawLine(Brand.OnNavySoft, Offset(sx + screenW * 0.3f, h * 0.94f), Offset(sx + screenW * 0.7f, h * 0.94f), line, StrokeCap.Round)
        drawLine(Brand.OnNavySoft, Offset(sx + screenW * 0.5f, h * 0.80f), Offset(sx + screenW * 0.5f, h * 0.94f), line, StrokeCap.Round)
        // Pointer on the computer screen, amber as in the app icon
        val c = h * 0.36f
        val ox = sx + screenW * 0.40f
        val oy = h * 0.23f
        val pointer = Path().apply {
            moveTo(ox, oy)
            lineTo(ox, oy + c)
            lineTo(ox + c * 0.24f, oy + c * 0.77f)
            lineTo(ox + c * 0.40f, oy + c * 1.12f)
            lineTo(ox + c * 0.57f, oy + c * 1.04f)
            lineTo(ox + c * 0.42f, oy + c * 0.70f)
            lineTo(ox + c * 0.74f, oy + c * 0.70f)
            close()
        }
        drawPath(pointer, if (connected) Brand.Amber else Brand.OnNavySoft.copy(alpha = 0.55f))
        // Dots between them
        val from = left + phoneW + gap * 0.18f
        val to = left + phoneW + gap * 0.82f
        val y = h * 0.45f
        for (i in 0 until 5) {
            val x = from + (to - from) * i / 4f
            val on = connected || (moving && (phase * 5f).toInt() == i)
            val color = if (on) (if (connected) Brand.Green else Brand.Amber) else Brand.OnNavySoft.copy(alpha = 0.35f)
            drawCircle(color, h * 0.032f, Offset(x, y))
        }
    }
}

@Composable
private fun SavedRow(pc: SavedPc, enabled: Boolean, onConnect: () -> Unit, onWake: () -> Unit, onForget: () -> Unit) {
    val context = LocalContext.current
    val seen = DateUtils.formatDateTime(context, pc.lastSeen, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
    Panel(padding = PaddingValues(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(R.drawable.ic_laptop)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(pc.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(stringResource(R.string.saved_seen, seen))
            }
            IconButton(onClick = onForget) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.saved_forget, pc.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 8.dp)) {
            SoftButton(stringResource(R.string.connect), onConnect, Modifier.weight(1f), enabled = enabled)
            if (pc.mac != null) {
                SoftButton(stringResource(R.string.wake), onWake, Modifier.weight(1f), icon = R.drawable.ic_power)
            }
        }
    }
}

@Composable
private fun TileButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 100.dp), shape = MaterialTheme.shapes.medium, color = LocalExtra.current.card) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}
