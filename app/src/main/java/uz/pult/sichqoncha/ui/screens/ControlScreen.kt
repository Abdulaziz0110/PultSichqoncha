package uz.pult.sichqoncha.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.AppSettings
import uz.pult.sichqoncha.ui.BackBar
import uz.pult.sichqoncha.ui.MainButton
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.NoteCard
import uz.pult.sichqoncha.ui.Routes
import uz.pult.sichqoncha.ui.Tone

/** Panels of the control screen, in the order of the strip. The order is saved, so new panels go to the end. */
enum class ControlTab(@DrawableRes val icon: Int, @StringRes val label: Int) {
    MOUSE(R.drawable.ic_mouse, R.string.tab_touchpad),
    KEYBOARD(R.drawable.ic_keyboard, R.string.tab_keyboard),
    SCREEN(R.drawable.ic_screen, R.string.tab_screen),
    MEDIA(R.drawable.ic_media, R.string.tab_media),
    SLIDES(R.drawable.ic_slides, R.string.tab_present),
    QUICK(R.drawable.ic_apps, R.string.tab_quick),
    GAME(R.drawable.ic_game, R.string.tab_game),
    POWER(R.drawable.ic_power, R.string.tab_power),
    AIR(R.drawable.ic_air, R.string.tab_air)
}

@Composable
fun ControlScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val link by vm.link.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tabIndex by remember { mutableIntStateOf(vm.savedTab()) }
    var immersive by rememberSaveable { mutableStateOf(false) }
    val tab = ControlTab.entries.getOrElse(tabIndex) { ControlTab.MOUSE }
    val density = LocalDensity.current.density
    val view = LocalView.current
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val select: (ControlTab) -> Unit = {
        tabIndex = it.ordinal
        vm.saveTab(it.ordinal)
    }

    LaunchedEffect(density) { vm.setDensity(density) }
    DisposableEffect(Unit) {
        vm.setControlVisible(true)
        onDispose { vm.setControlVisible(false) }
    }
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    Immersive(immersive)
    BackHandler(enabled = immersive) { immersive = false }

    val toggleImmersive = { immersive = !immersive }
    if (immersive) {
        PanelContent(tab, vm, settings, true, toggleImmersive, Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val title = if (link.connected) link.name ?: stringResource(R.string.unknown_computer) else stringResource(R.string.status_not_connected)
    if (wide) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            TabRail(tab, select, onBack)
            PanelContent(tab, vm, settings, false, toggleImmersive, Modifier.weight(1f).fillMaxHeight())
        }
        return
    }
    Scaffold(
        topBar = {
            BackBar(title, onBack) {
                IconButton(onClick = { onNavigate(Routes.SETTINGS) }) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                }
                if (link.connected) {
                    IconButton(onClick = { vm.disconnect() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.disconnect))
                    }
                }
            }
        },
        bottomBar = { TabStrip(tab, select) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!link.connected) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    NoteCard(stringResource(R.string.control_not_connected), Tone.BAD) {
                        MainButton(stringResource(R.string.hero_connect), { onNavigate(Routes.CONNECT) })
                    }
                }
            }
            PanelContent(tab, vm, settings, false, toggleImmersive, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun PanelContent(
    tab: ControlTab,
    vm: MainViewModel,
    settings: AppSettings,
    immersive: Boolean,
    onImmersive: () -> Unit,
    modifier: Modifier
) {
    val haptics = settings.haptics
    when (tab) {
        ControlTab.MOUSE -> TouchpadPanel(vm, haptics, modifier)
        ControlTab.KEYBOARD -> KeyboardPanel(vm, haptics, modifier)
        ControlTab.SCREEN -> ScreenPanel(vm, haptics, immersive, onImmersive, modifier)
        ControlTab.MEDIA -> MediaPanel(vm, haptics, modifier)
        ControlTab.SLIDES -> PresentationPanel(vm, haptics, modifier)
        ControlTab.QUICK -> QuickPanel(vm, haptics, modifier)
        ControlTab.GAME -> GamePanel(vm, haptics, immersive, onImmersive, modifier)
        ControlTab.POWER -> PowerPanel(vm, modifier)
        ControlTab.AIR -> AirMousePanel(vm, haptics, modifier)
    }
}

/** Turns the phone sideways and hides the system bars while [on]. */
@Composable
private fun Immersive(on: Boolean) {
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

@Composable
private fun TabStrip(selected: ControlTab, onSelect: (ControlTab) -> Unit) {
    val state = rememberLazyListState((selected.ordinal - 1).coerceAtLeast(0))
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        LazyRow(
            state = state,
            modifier = Modifier
                .navigationBarsPadding()
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(ControlTab.entries, key = { it.name }) { tab -> TabItem(tab, tab == selected, onSelect) }
        }
    }
}

@Composable
private fun TabRail(selected: ControlTab, onSelect: (ControlTab) -> Unit, onBack: () -> Unit) {
    val state = rememberLazyListState(selected.ordinal)
    LazyColumn(
        state = state,
        modifier = Modifier
            .fillMaxHeight()
            .width(92.dp),
        contentPadding = PaddingValues(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item(key = "back") {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_left), contentDescription = stringResource(R.string.back))
            }
        }
        items(ControlTab.entries, key = { it.name }) { tab -> TabItem(tab, tab == selected, onSelect) }
    }
}

@Composable
private fun TabItem(tab: ControlTab, on: Boolean, onSelect: (ControlTab) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = { onSelect(tab) },
        modifier = Modifier
            .widthIn(min = 80.dp)
            .semantics {
                role = Role.Tab
                selected = on
            },
        shape = MaterialTheme.shapes.small,
        color = if (on) scheme.primaryContainer else Color.Transparent,
        contentColor = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(painterResource(tab.icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(stringResource(tab.label), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
