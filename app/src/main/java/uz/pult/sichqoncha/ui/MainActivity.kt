package uz.pult.sichqoncha.ui

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import uz.pult.sichqoncha.AppContainer
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.ui.screens.BtAppScreen
import uz.pult.sichqoncha.ui.screens.ConnectScreen
import uz.pult.sichqoncha.ui.screens.ControlScreen
import uz.pult.sichqoncha.ui.screens.FilesScreen
import uz.pult.sichqoncha.ui.screens.HelpScreen
import uz.pult.sichqoncha.ui.screens.HidScreen
import uz.pult.sichqoncha.ui.screens.HomeScreen
import uz.pult.sichqoncha.ui.screens.NetScreen
import uz.pult.sichqoncha.ui.screens.QuickScreen
import uz.pult.sichqoncha.ui.screens.VisitorDialog
import uz.pult.sichqoncha.ui.screens.SettingsScreen
import uz.pult.sichqoncha.ui.theme.PultTheme

object Routes {
    const val HOME = "home"
    const val HID = "hid"
    const val BT_APP = "btapp"
    const val NET = "net"
    const val CONNECT = "connect"
    const val CONTROL = "control"
    const val SETTINGS = "settings"
    const val HELP = "help"
    const val QUICK = "quick"
    const val FILES = "files"
}

class MainActivity : ComponentActivity() {
    private lateinit var vm: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PultApp).container
        vm = ViewModelProvider(this, factory(container))[MainViewModel::class.java]
        if (savedInstanceState == null) vm.receiveSharedFiles(sharedUris(intent))
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            PultTheme(settings.theme) {
                AppRoot(container)
            }
        }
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
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        return uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshBluetooth()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (vm.onVolumeKey(keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && vm.volumeKeysActive()) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel(container) }
        }
    }
}

@Composable
private fun AppRoot(container: AppContainer) {
    val vm: MainViewModel = viewModel(factory = MainActivity.factory(container))
    val nav = rememberNavController()
    val go: (String) -> Unit = { route -> nav.navigate(route) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }

    val openFiles by vm.openFiles.collectAsStateWithLifecycle()
    LaunchedEffect(openFiles) {
        if (openFiles) {
            go(Routes.FILES)
            vm.filesOpened()
        }
    }

    val share by vm.shareState.collectAsStateWithLifecycle()
    share.visitors.firstOrNull()?.let { visitor ->
        VisitorDialog(visitor) { allow -> vm.answerVisitor(visitor.id, allow) }
    }

    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) { HomeScreen(vm, go) }
        composable(Routes.HID) { HidScreen(vm, back, go) }
        composable(Routes.BT_APP) { BtAppScreen(vm, back, go) }
        composable(Routes.NET) { NetScreen(vm, back, go) }
        composable(Routes.CONNECT) { ConnectScreen(vm, back, go) }
        composable(Routes.CONTROL) { ControlScreen(vm, back, go) }
        composable(Routes.SETTINGS) { SettingsScreen(vm, back) }
        composable(Routes.HELP) { HelpScreen(back) }
        composable(Routes.QUICK) { QuickScreen(vm, back, go) }
        composable(Routes.FILES) { FilesScreen(vm, back, go) }
    }
}
