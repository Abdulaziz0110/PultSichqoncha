package uz.pult.sichqoncha.ui.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.atan2
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.pult.engine.PcProtocol
import uz.pult.engine.tv.TvApp
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.DeviceKind
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.tv.TvUiState
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Cells
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Fit
import uz.pult.sichqoncha.ui.look.Grid
import uz.pult.sichqoncha.ui.look.Key
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.LocalTouch
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.Shapes
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Tile
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words

/** The remote of a TV: a ring with OK, volume at the left hand, channels at the right. */
@Composable
fun TvSection(vm: MainViewModel, modifier: Modifier = Modifier) {
    val link by vm.link.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var digits by rememberSaveable { mutableStateOf(false) }
    val tv = link.kind == LinkKind.TV
    val state by vm.tvState.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier) {
        // Three apps are one touch away where there is room for them.
        val apps = if (tv && maxHeight > 430.dp) appsOf(state).take(3) else emptyList()
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tv || link.kind == LinkKind.BLUETOOTH) SignKey(R.drawable.ic_power, stringResource(R.string.tv_power), { vm.tvKey(TvKey.POWER) }, Modifier.weight(1f).height(56.dp), KeyKind.DANGER)
                if (tv) SignKey(R.drawable.ic_input, stringResource(R.string.tv_input), { vm.tvKey(TvKey.INPUT) }, Modifier.weight(1f).height(56.dp))
                WordKey("123", { digits = true }, Modifier.weight(1f), minHeight = 53.dp, style = Words.name, label = stringResource(R.string.tv_numbers))
                SignKey(
                    R.drawable.ic_swipe, stringResource(if (settings.tvSwipe) R.string.tv_arrows else R.string.tv_swipe), { vm.updateSettings { it.copy(tvSwipe = !it.tvSwipe) } },
                    Modifier.weight(1f).height(56.dp), if (settings.tvSwipe) KeyKind.MAIN else KeyKind.PLAIN
                )
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = 60.dp
                val ring = minOf(maxWidth - side * 2 - 20.dp, maxHeight, 300.dp)
                if (settings.tvSwipe) SwipePad(vm, Modifier.fillMaxSize()) else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    UpDown(R.drawable.ic_volume_up, R.string.k_volume_up, { vm.tvKey(TvKey.VOLUME_UP) }, R.drawable.ic_volume_down, R.string.k_volume_down, { vm.tvKey(TvKey.VOLUME_DOWN) }, R.drawable.ic_mute, R.string.k_mute, { vm.tvKey(TvKey.MUTE) }, side, ring)
                    Ring(vm, ring)
                    UpDown(R.drawable.ic_up, R.string.tv_channel_up, { vm.tvKey(TvKey.CHANNEL_UP) }, R.drawable.ic_down, R.string.tv_channel_down, { vm.tvKey(TvKey.CHANNEL_DOWN) }, R.drawable.ic_tv, R.string.tv_guide, { vm.tvKey(TvKey.GUIDE) }, side, ring)
                }
            }
            if (apps.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (app in apps) Key({ vm.launch(app) }, Modifier.weight(1f).height(50.dp), if (app.id == state.tv.app) KeyKind.MAIN else KeyKind.PLAIN) {
                    Fit(app.name, Words.label.copy(fontSize = 15.sp), Modifier.padding(horizontal = 6.dp), lines = 2)
                }
            }
            Cells(3) {
                CaptionKey(R.drawable.ic_tv_back, stringResource(R.string.tv_back), { vm.tvKey(TvKey.BACK) }, height = 72.dp)
                CaptionKey(R.drawable.ic_home, stringResource(R.string.tv_home), { vm.tvKey(TvKey.HOME) }, height = 72.dp)
                CaptionKey(R.drawable.ic_menu, stringResource(R.string.tv_menu), { vm.tvKey(TvKey.MENU) }, height = 72.dp)
            }
        }
    }
    Sheet(digits, { digits = false }, stringResource(R.string.tv_numbers)) {
        Grid((1..9).toList(), 3) { n -> WordKey(n.toString(), { vm.tvKey(TvKey.digit(n)) }, Modifier, minHeight = 58.dp, style = Words.title) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SignKey(R.drawable.ic_backspace, stringResource(R.string.k_backspace), { vm.tvKey(TvKey.BACKSPACE) }, Modifier.weight(1f).height(61.dp))
            WordKey("0", { vm.tvKey(TvKey.D0) }, Modifier.weight(1f), minHeight = 58.dp, style = Words.title)
            WordKey("OK", { vm.tvKey(TvKey.OK) }, Modifier.weight(1f), KeyKind.MAIN, minHeight = 58.dp, style = Words.title)
        }
        if (tv) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, color, name) in listOf(
                Triple(TvKey.RED, Color(0xFFC62828), R.string.tv_red), Triple(TvKey.GREEN, Color(0xFF2E7D32), R.string.tv_green),
                Triple(TvKey.YELLOW, Color(0xFFF2C200), R.string.tv_yellow), Triple(TvKey.BLUE, Color(0xFF1565C0), R.string.tv_blue)
            )) Key({ vm.tvKey(key) }, Modifier.weight(1f).height(44.dp), label = stringResource(name)) {
                Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(14.dp).background(color, CircleShape))
            }
        }
    }
}

@Composable
private fun UpDown(upIcon: Int, upName: Int, onUp: () -> Unit, downIcon: Int, downName: Int, onDown: () -> Unit, midIcon: Int, midName: Int, onMid: () -> Unit, width: Dp, height: Dp) {
    Column(Modifier.width(width).height(height), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RepeatKey(onUp, stringResource(upName), Modifier.fillMaxWidth().weight(1.25f)) { Sign(upIcon, size = 28.dp) }
        SignKey(midIcon, stringResource(midName), onMid, Modifier.fillMaxWidth().weight(0.8f), size = 24.dp)
        RepeatKey(onDown, stringResource(downName), Modifier.fillMaxWidth().weight(1.25f)) { Sign(downIcon, size = 28.dp) }
    }
}

/** Four directions around OK. Holding a direction repeats it. */
@Composable
private fun Ring(vm: MainViewModel, side: Dp) {
    val look = LocalLook.current
    val feedback = LocalHapticFeedback.current
    val buzz = LocalTouch.current
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf<TvKey?>(null) }
    val press by rememberUpdatedState { key: TvKey -> vm.tvKey(key) }
    Box(
        Modifier
            .size(side)
            .drawBehind {
                drawCircle(look.matEdge, size.minDimension / 2, center + Offset(0f, 2.dp.toPx()))
                drawCircle(look.mat, size.minDimension / 2 - 1.dp.toPx())
                down?.let { key ->
                    if (key != TvKey.OK) drawArc(
                        look.strip, when (key) {
                            TvKey.RIGHT -> -45f
                            TvKey.DOWN -> 45f
                            TvKey.LEFT -> 135f
                            else -> 225f
                        }, 90f, useCenter = true, topLeft = Offset(3.dp.toPx(), 3.dp.toPx()), size = Size(size.width - 6.dp.toPx(), size.height - 6.dp.toPx())
                    )
                }
                for (i in 0 until 4) {
                    val a = Math.toRadians(45.0 + 90 * i)
                    val r1 = size.minDimension * 0.27f
                    val r2 = size.minDimension * 0.47f
                    drawLine(look.matDot, center + Offset((r1 * Math.cos(a)).toFloat(), (r1 * Math.sin(a)).toFloat()), center + Offset((r2 * Math.cos(a)).toFloat(), (r2 * Math.sin(a)).toFloat()), 2.dp.toPx())
                }
            }
            .pointerInput(buzz) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    val dx = first.position.x - size.width / 2f
                    val dy = first.position.y - size.height / 2f
                    val far = kotlin.math.hypot(dx, dy)
                    if (far > size.width / 2f) return@awaitEachGesture
                    val key = if (far < size.width * 0.21f) TvKey.OK else when (((Math.toDegrees(atan2(dy, dx).toDouble()) + 405) % 360 / 90).toInt()) {
                        0 -> TvKey.RIGHT
                        1 -> TvKey.DOWN
                        2 -> TvKey.LEFT
                        else -> TvKey.UP
                    }
                    down = key
                    if (buzz) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    press(key)
                    val repeat: Job? = if (key == TvKey.OK) null else scope.launch {
                        delay(420)
                        while (true) {
                            press(key)
                            delay(130)
                        }
                    }
                    try {
                        while (awaitPointerEvent().changes.any { it.id == first.id && it.pressed }) Unit
                    } finally {
                        repeat?.cancel()
                        down = null
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val edge = side * 0.11f
        for ((key, icon, at) in listOf(
            Triple(TvKey.UP, R.drawable.ic_up, Alignment.TopCenter), Triple(TvKey.DOWN, R.drawable.ic_down, Alignment.BottomCenter),
            Triple(TvKey.LEFT, R.drawable.ic_left, Alignment.CenterStart), Triple(TvKey.RIGHT, R.drawable.ic_right, Alignment.CenterEnd)
        )) {
            val name = stringResource(
                when (key) {
                    TvKey.UP -> R.string.k_up
                    TvKey.DOWN -> R.string.k_down
                    TvKey.LEFT -> R.string.k_left
                    else -> R.string.k_right
                }
            )
            Box(
                Modifier
                    .align(at)
                    .padding(edge - 8.dp)
                    .semantics {
                        contentDescription = name
                        onClick {
                            press(key)
                            true
                        }
                    }
                    .padding(8.dp)
            ) { Sign(icon, size = side * 0.13f, tint = if (down == key) look.onStrip else look.onMat) }
        }
        Box(
            Modifier
                .size(side * 0.40f)
                .drawBehind {
                    drawCircle(look.stripEdge, center = center + Offset(0f, 3.dp.toPx()))
                    drawCircle(look.strip, center = center + Offset(0f, if (down == TvKey.OK) 3.dp.toPx() else 0f))
                }
                .semantics {
                    contentDescription = "OK"
                    onClick {
                        press(TvKey.OK)
                        true
                    }
                },
            contentAlignment = Alignment.Center
        ) { Text("OK", color = look.onStrip, style = Words.title) }
    }
}

/** Swiping instead of arrows: every stretch of the way is one step, a tap is OK. */
@Composable
private fun SwipePad(vm: MainViewModel, modifier: Modifier) {
    val look = LocalLook.current
    val press by rememberUpdatedState { key: TvKey -> vm.tvKey(key) }
    Box(
        modifier
            .clip(Shapes.mat)
            .background(look.mat)
            .border(2.dp, look.matEdge, Shapes.mat)
            .pointerInput(Unit) {
                val step = 46.dp.toPx()
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    var at = first.position
                    var moved = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        val way = change.position - at
                        if (abs(way.x) >= step || abs(way.y) >= step) {
                            moved = true
                            at = change.position
                            press(if (abs(way.x) > abs(way.y)) (if (way.x > 0) TvKey.RIGHT else TvKey.LEFT) else if (way.y > 0) TvKey.DOWN else TvKey.UP)
                        }
                    }
                    if (!moved) press(TvKey.OK)
                }
            },
        contentAlignment = Alignment.Center
    ) { Text(stringResource(R.string.tv_swipe_hint), Modifier.padding(24.dp), color = look.onMatMuted, style = Words.body, textAlign = TextAlign.Center) }
}

/** Apps every Android TV can be asked for, until the TV has told about its own. */
private val USUAL = listOf(
    TvApp("com.google.android.youtube.tv", "YouTube", "market://launch?id=com.google.android.youtube.tv"),
    TvApp("com.netflix.ninja", "Netflix", "market://launch?id=com.netflix.ninja"),
    TvApp("com.android.vending", "Google Play", "market://launch?id=com.android.vending"),
    TvApp("com.spotify.tv.android", "Spotify", "market://launch?id=com.spotify.tv.android"),
    TvApp("org.videolan.vlc", "VLC", "market://launch?id=org.videolan.vlc"),
    TvApp("org.xbmc.kodi", "Kodi", "market://launch?id=org.xbmc.kodi")
)

/** Apps the TV told about; an Android TV can also be asked for well-known ones. */
private fun appsOf(state: TvUiState): List<TvApp> =
    if (state.device?.kind != DeviceKind.ANDROID_TV) state.tv.apps else state.tv.apps + USUAL.filter { u -> state.tv.apps.none { it.id == u.id } }

/** Apps of the TV. */
@Composable
fun AppsSection(vm: MainViewModel, modifier: Modifier = Modifier) {
    val state by vm.tvState.collectAsStateWithLifecycle()
    var opening by rememberSaveable { mutableStateOf(false) }
    val android = state.device?.kind == DeviceKind.ANDROID_TV
    val apps = appsOf(state)
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (apps.isEmpty()) Note(stringResource(R.string.apps_empty))
        Grid(apps, 3) { app ->
            Tile(iconOf(app), app.name, { vm.launch(app) }, Modifier, if (app.id == state.tv.app) KeyKind.MAIN else KeyKind.PLAIN)
        }
        WordKey(stringResource(R.string.apps_site), { opening = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_globe, minHeight = 52.dp)
        if (android) Note(stringResource(R.string.apps_note))
    }
    Sheet(opening, { opening = false }, stringResource(R.string.apps_site)) {
        var text by rememberSaveable { mutableStateOf("") }
        val target = PcProtocol.normalizeTarget(text)?.takeIf { it.startsWith("http", ignoreCase = true) }
        Field(text, { text = it }, stringResource(R.string.site_hint), Modifier.fillMaxWidth(), KeyboardOptions(keyboardType = KeyboardType.Uri))
        MainKey(stringResource(R.string.open), {
            if (target != null) vm.open(target)
            opening = false
        }, enabled = target != null)
    }
}

private fun iconOf(app: TvApp): Int {
    val name = app.name.lowercase()
    return when {
        listOf("music", "musiqa", "spotify", "radio").any { it in name } -> R.drawable.ic_music
        listOf("browser", "internet", "chrome", "web").any { it in name } -> R.drawable.ic_globe
        listOf("play store", "google play", "store", "market").any { it in name } -> R.drawable.ic_download
        listOf("setting", "sozlama", "настрой").any { it in name } -> R.drawable.ic_settings
        listOf("gallery", "photo", "rasm").any { it in name } -> R.drawable.ic_image
        listOf("game", "o'yin").any { it in name } -> R.drawable.ic_game
        listOf("youtube", "video", "netflix", "kino", "tv", "vlc", "kodi", "ivi", "megogo").any { it in name } -> R.drawable.ic_film
        else -> R.drawable.ic_apps
    }
}
