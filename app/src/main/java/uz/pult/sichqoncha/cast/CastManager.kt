package uz.pult.sichqoncha.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.pult.engine.SharedFile
import uz.pult.engine.tv.Dlna
import uz.pult.engine.tv.PlayState
import uz.pult.engine.tv.Renderer
import uz.pult.sichqoncha.share.ShareManager

data class CastUiState(
    val searching: Boolean = false,
    val searched: Boolean = false,
    val screens: List<Renderer> = emptyList(),
    /** The screen that plays now. */
    val screen: Renderer? = null,
    val file: SharedFile? = null,
    val play: PlayState = PlayState.STOPPED,
    val seconds: Int = 0,
    val total: Int = 0,
    val volume: Int? = null,
    val failed: Boolean = false
) {
    val active: Boolean get() = screen != null && file != null
}

/** Shows pictures, videos and music of the phone on a TV: the TV loads the file from the phone. */
class CastManager(context: Context, private val share: ShareManager, private val find: (Int) -> List<Renderer> = { Dlna.search(it) }) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()
    private var watch: Job? = null

    fun search() {
        if (_state.value.searching) return
        _state.update { it.copy(searching = true) }
        scope.launch {
            val lock = appContext.getSystemService(WifiManager::class.java)?.createMulticastLock(TAG)
            val list = try {
                lock?.setReferenceCounted(false)
                lock?.acquire()
                find(SEARCH_MS)
            } finally {
                if (lock?.isHeld == true) lock.release()
            }
            _state.update { it.copy(searching = false, searched = true, screens = list) }
        }
    }

    fun play(file: SharedFile, screen: Renderer) {
        watch?.cancel()
        _state.update { it.copy(screen = screen, file = file, play = PlayState.LOADING, seconds = 0, total = 0, failed = false) }
        watch = scope.launch {
            val address = share.mediaAddress(file, screen.host)
            if (address == null || !quietly { Dlna(screen).play(address, file.name, file.mime, file.size) }) {
                _state.update { it.copy(play = PlayState.STOPPED, failed = true) }
                return@launch
            }
            follow(screen)
        }
    }

    /** Asks the TV once a second where it is; a TV that does not answer any more has been switched off. */
    private suspend fun follow(screen: Renderer) {
        val tv = Dlna(screen)
        var silent = 0
        var started = false
        quietly { _state.update { it.copy(volume = tv.volume()) } }
        while (silent < MAX_SILENT) {
            delay(POLL_MS)
            val answered = quietly {
                val play = tv.state()
                val at = if (play == PlayState.PLAYING || play == PlayState.PAUSED) tv.position() else null
                _state.update { it.copy(play = play, seconds = at?.seconds ?: it.seconds, total = at?.total ?: it.total) }
                if (play == PlayState.PLAYING || play == PlayState.PAUSED) started = true
                if (play == PlayState.STOPPED && started) {
                    _state.update { it.copy(screen = null, file = null) }
                    return
                }
            }
            silent = if (answered) 0 else silent + 1
        }
        _state.update { it.copy(screen = null, file = null, play = PlayState.STOPPED) }
    }

    private inline fun quietly(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: IOException) {
        Log.i(TAG, "The screen did not do it: " + e.message)
        false
    }

    private fun act(block: suspend (Dlna) -> Unit) {
        val screen = _state.value.screen ?: return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block(Dlna(screen)) }
            } catch (e: IOException) {
                Log.i(TAG, "The screen did not do it: " + e.message)
            }
        }
    }

    fun pauseOrResume() {
        val playing = _state.value.play == PlayState.PLAYING
        _state.update { it.copy(play = if (playing) PlayState.PAUSED else PlayState.PLAYING) }
        act { if (playing) it.pause() else it.resume() }
    }

    fun seek(seconds: Int) {
        val to = seconds.coerceIn(0, maxOf(0, _state.value.total - 1))
        _state.update { it.copy(seconds = to) }
        act { it.seek(to) }
    }

    fun volume(level: Int) {
        _state.update { it.copy(volume = level.coerceIn(0, 100)) }
        act { it.volume(level) }
    }

    fun stop() {
        act { it.stop() }
        watch?.cancel()
        _state.update { it.copy(screen = null, file = null, play = PlayState.STOPPED) }
    }

    private companion object {
        const val TAG = "CastManager"
        const val SEARCH_MS = 2500
        const val POLL_MS = 1000L
        const val MAX_SILENT = 8
    }
}
