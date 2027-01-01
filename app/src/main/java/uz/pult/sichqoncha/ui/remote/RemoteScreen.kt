package uz.pult.sichqoncha.ui.remote

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.engine.PcInfo
import uz.pult.engine.PcProtocol
import uz.pult.engine.tv.TvAbility
import uz.pult.engine.tv.TvError
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.Device
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.hid.HidHint
import uz.pult.sichqoncha.hid.HidStatus
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.link.LinkPhase
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.net.NetError
import uz.pult.sichqoncha.tv.TvStatus
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.devices.DevicesSheet
import uz.pult.sichqoncha.ui.devices.iconOf
import uz.pult.sichqoncha.ui.look.Cells
import uz.pult.sichqoncha.ui.look.Fit
import uz.pult.sichqoncha.ui.look.Key
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.PlugState
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Socket
import uz.pult.sichqoncha.ui.look.Strip
import uz.pult.sichqoncha.ui.look.Tile
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

/** Parts of the remote. Which ones there are depends on what is connected. */
enum class Section(@DrawableRes val icon: Int, @StringRes val title: Int) {
    MOUSE(R.drawable.ic_mouse, R.string.sec_mouse),
    TV(R.drawable.ic_remote, R.string.sec_tv),
    TYPE(R.drawable.ic_keyboard, R.string.sec_type),
    MEDIA(R.drawable.ic_player, R.string.sec_media),
    SCREEN(R.drawable.ic_screen, R.string.sec_screen),
    APPS(R.drawable.ic_apps, R.string.sec_apps),
    MORE(R.drawable.ic_more, R.string.sec_more)
}

internal fun sectionsFor(link: LinkState, device: Device?, info: PcInfo?, abilities: Set<TvAbility>): List<Section> {
    val tv = if (link.connected) link.kind == LinkKind.TV else device?.kind?.isTv == true
    return when {
        tv && TvAbility.POINTER in abilities -> listOf(Section.TV, Section.MOUSE, Section.TYPE, Section.APPS, Section.MORE)
        tv -> listOf(Section.TV, Section.TYPE, Section.MEDIA, Section.APPS, Section.MORE)
        info?.hasScreen == true || (!link.connected && device?.kind == DeviceKind.PC) -> listOf(Section.MOUSE, Section.TYPE, Section.MEDIA, Section.SCREEN, Section.MORE)
        else -> listOf(Section.MOUSE, Section.TYPE, Section.MEDIA, Section.TV, Section.MORE)
    }
}

/** The remote: the strip with the devices, the keys of one section, and five keys to change it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(vm: MainViewModel, onNavigate: (String) -> Unit) {
    val look = LocalLook.current
    val link by vm.link.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val tv by vm.tvState.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    val view = LocalView.current
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val writing = WindowInsets.isImeVisible

    val device = devices.firstOrNull { it.id == link.deviceId } ?: if (link.phase == LinkPhase.OFF) devices.firstOrNull() else null
    val sections = sectionsFor(link, device, info, tv.abilities)
    val family = if (sections.first() == Section.TV) "tv" else if (Section.SCREEN in sections) "pc" else "bt"
    // Saved apart for every kind of device: a television that was just added opens with its remote.
    var chosen by rememberSaveable(family, key = "section_$family") { mutableStateOf(Section.entries.firstOrNull { it.name == vm.lastSection(family) } ?: sections.first()) }
    val section = if (chosen in sections) chosen else sections.first()
    val choose: (Section) -> Unit = {
        chosen = it
        vm.saveSection(family, it.name)
    }
    var full by rememberSaveable { mutableStateOf(false) }
    var listing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(density) { vm.setDensity(density) }
    DisposableEffect(Unit) {
        vm.setControlVisible(true)
        onDispose { vm.setControlVisible(false) }
    }
    DisposableEffect(settings.keepScreenOn, link.connected) {
        view.keepScreenOn = settings.keepScreenOn && link.connected
        onDispose { view.keepScreenOn = false }
    }
    val showFull = full && link.connected && section == Section.SCREEN
    Sideways(showFull)
    BackHandler(enabled = showFull) { full = false }
    if (showFull) {
        FullScreen(vm, { full = false }, Modifier.fillMaxSize())
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(look.body)
    ) {
        if (sideways) {
            Row(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    Modifier
                        .width(66.dp)
                        .fillMaxHeight()
                        .background(look.mat, RoundedCornerShape(14.dp))
                        .padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SignKey(device?.let { iconOf(it.kind) } ?: R.drawable.ic_add, stringResource(R.string.devices), { listing = true }, Modifier.fillMaxWidth().weight(1f), if (link.connected) KeyKind.DARK else KeyKind.DANGER)
                    for (item in sections) SignKey(item.icon, stringResource(item.title), { choose(item) }, Modifier.fillMaxWidth().weight(1f).semantics { selected = item == section }, if (item == section) KeyKind.MAIN else KeyKind.DARK)
                }
                Content(vm, link, device, section, onNavigate, { full = true }, { listing = true }, Modifier.weight(1f).fillMaxHeight(), compact = true)
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                val others = devices.filter { it.id != device?.id }.take(2)
                Strip(
                    device = device?.let { Socket(it.id, iconOf(it.kind), it.name) } ?: link.name?.let { Socket("", R.drawable.ic_laptop, it) },
                    state = when (link.phase) {
                        LinkPhase.CONNECTED -> PlugState.IN
                        LinkPhase.CONNECTING -> PlugState.COMING
                        LinkPhase.WAITING -> PlugState.COMING
                        LinkPhase.OFF -> PlugState.OUT
                    },
                    word = wordFor(link, info),
                    others = others.map { Socket(it.id, iconOf(it.kind), it.name) },
                    onDevices = { listing = true },
                    onOther = { socket -> devices.firstOrNull { it.id == socket.id }?.let { vm.use(it) } },
                    onSwitch = { on -> if (on) device?.let { vm.use(it) } else vm.disconnect() },
                    sent = vm.sent
                )
                Content(
                    vm, link, device, section, onNavigate, { full = true }, { listing = true },
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp)
                )
                if (link.connected && !writing) Deck(sections, section, choose)
            }
        }
        DevicesSheet(vm, listing, { listing = false }, onNavigate)
    }
}

@Composable
private fun wordFor(link: LinkState, info: PcInfo?): String = when (link.phase) {
    LinkPhase.CONNECTED -> {
        val battery = info?.battery
        if (battery != null) stringResource(R.string.link_on_battery, battery) else stringResource(R.string.link_on)
    }
    LinkPhase.CONNECTING -> stringResource(R.string.link_coming)
    LinkPhase.WAITING -> stringResource(R.string.link_waiting)
    LinkPhase.OFF -> stringResource(R.string.link_off)
}

@Composable
private fun Content(
    vm: MainViewModel, link: LinkState, device: Device?, section: Section, onNavigate: (String) -> Unit, onFull: () -> Unit, onDevices: () -> Unit,
    modifier: Modifier, compact: Boolean = false
) {
    if (!link.connected) {
        Reconnect(vm, link, device, onNavigate, onDevices, modifier)
        return
    }
    when (section) {
        Section.MOUSE -> MouseSection(vm, modifier, compact)
        Section.TV -> TvSection(vm, modifier)
        Section.TYPE -> TypeSection(vm, modifier)
        Section.MEDIA -> MediaSection(vm, modifier)
        Section.SCREEN -> ScreenSection(vm, onFull, modifier, compact)
        Section.APPS -> AppsSection(vm, modifier)
        Section.MORE -> MoreSection(vm, onNavigate, modifier)
    }
}

/** While nothing is connected there is exactly one thing to do here: connect. */
@Composable
private fun Reconnect(vm: MainViewModel, link: LinkState, device: Device?, onNavigate: (String) -> Unit, onDevices: () -> Unit, modifier: Modifier) {
    val look = LocalLook.current
    val net by vm.netState.collectAsStateWithLifecycle()
    val tv by vm.tvState.collectAsStateWithLifecycle()
    val hid by vm.hidState.collectAsStateWithLifecycle()
    val kind = device?.kind
    val busy = link.phase == LinkPhase.CONNECTING
    val words = when {
        tv.status == TvStatus.NEEDS_PERMISSION -> stringResource(R.string.tv_allow)
        kind == null -> null
        busy -> stringResource(R.string.reconnect_busy)
        kind == DeviceKind.PC && net.error == NetError.WRONG_CODE -> stringResource(R.string.reconnect_pc_code)
        kind == DeviceKind.PC && net.error == NetError.OLD_PROGRAM -> stringResource(R.string.reconnect_pc_old)
        kind == DeviceKind.PC -> stringResource(R.string.reconnect_pc)
        kind == DeviceKind.BLUETOOTH && hid.status == HidStatus.BLUETOOTH_OFF -> stringResource(R.string.bt_off)
        kind == DeviceKind.BLUETOOTH && hid.hint != HidHint.NONE -> stringResource(R.string.bt_refused)
        kind == DeviceKind.BLUETOOTH -> stringResource(R.string.reconnect_bt)
        tv.error == TvError.NOT_PAIRED || tv.error == TvError.CHANGED -> stringResource(R.string.reconnect_tv_pair)
        tv.error == TvError.REFUSED -> stringResource(R.string.tv_refused)
        else -> stringResource(R.string.reconnect_tv)
    }
    Column(
        modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Box(
            Modifier
                .size(112.dp)
                .background(look.mat, RoundedCornerShape(30.dp)), contentAlignment = Alignment.Center
        ) { Sign(if (busy) R.drawable.ic_plugs else R.drawable.ic_plug, size = 62.dp, tint = look.strip) }
        if (words != null) Text(words, Modifier.padding(horizontal = 12.dp), color = look.ink, style = Words.body, textAlign = TextAlign.Center)
        if (device != null && !busy) {
            if (kind?.isTv == true && (tv.error == TvError.NOT_PAIRED || tv.error == TvError.CHANGED)) MainKey(stringResource(R.string.tv_pair_again), {
                vm.use(device.copy(pin = "", secret = ""))
                onNavigate(Routes.ADD_TV)
            }, icon = R.drawable.ic_tv) else MainKey(stringResource(R.string.reconnect), { vm.use(device) }, icon = R.drawable.ic_restart)
            if (device.canWake) WordKey(stringResource(if (kind == DeviceKind.PC) R.string.wake_pc else R.string.wake_tv), { vm.wake(device) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_wake)
            if (kind == DeviceKind.PC && (net.error == NetError.WRONG_CODE || net.error == NetError.OLD_PROGRAM)) WordKey(stringResource(R.string.pc_send_again), { onNavigate(Routes.ADD_PC) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_send)
        }
        if (busy) WordKey(stringResource(R.string.cancel), { vm.disconnect() }, Modifier.fillMaxWidth())
        WordKey(stringResource(R.string.other_device), onDevices, Modifier.fillMaxWidth(), icon = R.drawable.ic_plugs)
        WithoutDevice(onNavigate)
    }
}

/** What works although nothing is connected. */
@Composable
fun WithoutDevice(onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    Cells(3, modifier) {
        Tile(R.drawable.ic_files, stringResource(R.string.files), { onNavigate(Routes.FILES) }, minHeight = 74.dp)
        Tile(R.drawable.ic_cast, stringResource(R.string.cast), { onNavigate(Routes.CAST) }, minHeight = 74.dp)
        Tile(R.drawable.ic_settings, stringResource(R.string.settings), { onNavigate(Routes.SETTINGS) }, minHeight = 74.dp)
    }
}

/** Five rubber keys under the thumb; the chosen one is pressed in. */
@Composable
private fun Deck(sections: List<Section>, section: Section, onChoose: (Section) -> Unit) {
    val look = LocalLook.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(look.mat, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .navigationBarsPadding()
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (item in sections) Key(
            { onChoose(item) },
            Modifier
                .weight(1f)
                .height(60.dp)
                .semantics { selected = item == section },
            if (item == section) KeyKind.MAIN else KeyKind.DARK, role = Role.Tab
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Sign(item.icon, size = 25.dp)
                Fit(stringResource(item.title), Words.tiny, Modifier.padding(horizontal = 2.dp))
            }
        }
    }
}

/** Turns the phone sideways and hides the system bars while [on]. */
@Composable
fun Sideways(on: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(on) {
        val activity = context as? Activity
        val window = activity?.window
        if (on && activity != null && window != null) {
            val bars = WindowCompat.getInsetsController(window, view)
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (on && activity != null && window != null) {
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}
