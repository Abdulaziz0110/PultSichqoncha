package uz.pult.sichqoncha.ui

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import uz.pult.engine.Visitor
import uz.pult.sichqoncha.AppContainer
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.ui.devices.AddBluetoothPage
import uz.pult.sichqoncha.ui.devices.AddPage
import uz.pult.sichqoncha.ui.devices.AddPcPage
import uz.pult.sichqoncha.ui.devices.AddTvPage
import uz.pult.sichqoncha.ui.devices.BtProgramPage
import uz.pult.sichqoncha.ui.devices.PcCodePage
import uz.pult.sichqoncha.ui.files.CastPage
import uz.pult.sichqoncha.ui.files.FilesPage
import uz.pult.sichqoncha.ui.look.Flash
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.Layered
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.LocalTouch
import uz.pult.sichqoncha.ui.look.Note
import uz.pult.sichqoncha.ui.look.PultLook
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.remote.ButtonPage
import uz.pult.sichqoncha.ui.remote.GamePage
import uz.pult.sichqoncha.ui.remote.ProgramsPage
import uz.pult.sichqoncha.ui.remote.RemoteScreen
import uz.pult.sichqoncha.ui.remote.Sideways
import uz.pult.sichqoncha.ui.remote.SlidesPage
import uz.pult.sichqoncha.ui.settings.GesturesPage
import uz.pult.sichqoncha.ui.settings.NewsSheet
import uz.pult.sichqoncha.ui.settings.SettingsPage

object Routes {
    const val REMOTE = "remote"
    const val ADD = "add"
    const val ADD_PC = "add_pc"
    const val ADD_PC_CODE = "add_pc_code"
    const val ADD_PC_BT = "add_pc_bt"
    const val ADD_TV = "add_tv"
    const val ADD_BT = "add_bt"
    const val SLIDES = "slides"
    const val GAME = "game"
    const val PROGRAMS = "programs"
    const val FILES = "files"
    const val CAST = "cast"
    const val SETTINGS = "settings"
    const val GESTURES = "gestures"
    const val BUTTON = "button/{id}"

    fun button(id: String): String = "button/$id"
}

class MainActivity : ComponentActivity() {
    private lateinit var vm: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PultApp).container
        vm = ViewModelProvider(this, factory(container))[MainViewModel::class.java]
        if (savedInstanceState == null) vm.receiveSharedFiles(sharedUris(intent))
        setContent { PultAppContent(container) }
    }

    override fun onStart() {
        super.onStart()
        vm.onAppVisible()
    }

    override fun onStop() {
        vm.onAppHidden()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.receiveSharedFiles(sharedUris(intent))
    }

    /** Files another app sends with "Share". Only content links are taken, never paths of private files. */
    private fun sharedUris(intent: Intent?): List<Uri> {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        return uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshBluetooth()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && vm.onVolumeKey(keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && vm.volumeKeysActive()) return true
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory { initializer { MainViewModel(container) } }
    }
}

@Composable
fun PultAppContent(container: AppContainer, nav: NavHostController = rememberNavController()) {
    val vm: MainViewModel = viewModel(factory = MainActivity.factory(container))
    val settings by vm.settings.collectAsStateWithLifecycle()
    PultLook(settings.theme) {
        CompositionLocalProvider(LocalTouch provides settings.haptics) { Layered { Pages(vm, nav) } }
    }
}

@Composable
private fun Pages(vm: MainViewModel, nav: NavHostController) {
    val look = LocalLook.current
    val go: (String) -> Unit = { route -> nav.navigate(route) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }
    val home: () -> Unit = { nav.popBackStack(Routes.REMOTE, inclusive = false) }
    val openFiles by vm.openFiles.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val share by vm.shareState.collectAsStateWithLifecycle()
    val news by vm.news.due.collectAsStateWithLifecycle()
    val removed by vm.removed.collectAsStateWithLifecycle()
    LaunchedEffect(openFiles) {
        if (openFiles) {
            go(Routes.FILES)
            vm.filesOpened()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(look.body)
    ) {
        NavHost(nav, Routes.REMOTE, enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(120)) }) {
            composable(Routes.REMOTE) { if (devices.isEmpty() && !link.connected) AddPage(null, go) else RemoteScreen(vm, go) }
            composable(Routes.ADD) { AddPage(back, go) }
            composable(Routes.ADD_PC) { AddPcPage(vm, back, home, go) }
            composable(Routes.ADD_PC_CODE) { PcCodePage(vm, back, home) }
            composable(Routes.ADD_PC_BT) { BtProgramPage(vm, back, home, go) }
            composable(Routes.ADD_TV) { AddTvPage(vm, back, home, go) }
            composable(Routes.ADD_BT) { AddBluetoothPage(vm, back, home, go) }
            composable(Routes.SLIDES) { SlidesPage(vm, back) }
            composable(Routes.GAME) {
                Sideways(true)
                GamePage(vm, back)
            }
            composable(Routes.PROGRAMS) { ProgramsPage(vm, back) }
            composable(Routes.FILES) { FilesPage(vm, back, go) }
            composable(Routes.CAST) { CastPage(vm, back) }
            composable(Routes.SETTINGS) { SettingsPage(vm, back, go) }
            composable(Routes.GESTURES) { GesturesPage(back) }
            composable(Routes.BUTTON) { entry -> ButtonPage(vm, entry.arguments?.getString("id").orEmpty(), back) }
        }
        val gone = removed
        Flash(
            gone?.let { stringResource(R.string.removed_named, it.name) }, vm::removedSeen,
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars), stringResource(R.string.undo), vm::undoRemoved
        )
        VisitorSheet(share.visitors.firstOrNull(), vm::answerVisitor)
        NewsSheet(news && share.visitors.isEmpty()) { vm.news.seen() }
    }
}

/** A browser asks to be let in: the user compares the number and allows it with one touch. */
@Composable
private fun VisitorSheet(visitor: Visitor?, onAnswer: (String, Boolean) -> Unit) {
    val look = LocalLook.current
    Sheet(visitor != null, { visitor?.let { onAnswer(it.id, false) } }, stringResource(R.string.visitor_title)) {
        if (visitor == null) return@Sheet
        Text(stringResource(R.string.visitor_text, visitor.device.ifBlank { visitor.address }), color = look.ink, style = Words.body)
        Text(visitor.number.toString(), Modifier.fillMaxWidth(), color = look.ink, style = Words.number.copy(fontSize = 64.sp, lineHeight = 70.sp), textAlign = TextAlign.Center)
        Note(stringResource(R.string.visitor_note))
        WordKey(stringResource(R.string.visitor_allow), { onAnswer(visitor.id, true) }, Modifier.fillMaxWidth(), KeyKind.MAIN, R.drawable.ic_check, minHeight = 54.dp, style = Words.name)
        WordKey(stringResource(R.string.visitor_refuse), { onAnswer(visitor.id, false) }, Modifier.fillMaxWidth(), minHeight = 50.dp)
    }
}
