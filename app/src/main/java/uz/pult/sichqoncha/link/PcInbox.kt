package uz.pult.sichqoncha.link

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import uz.pult.engine.PcInfo
import uz.pult.engine.PcMessage
import uz.pult.engine.PcPiece
import uz.pult.engine.PcProtocol
import uz.pult.engine.PcWindow

data class PcVolume(val level: Int, val muted: Boolean)

/** Everything the PC program tells the phone, whichever link it came through. */
class PcInbox {
    private val _info = MutableStateFlow<PcInfo?>(null)

    /** Null while nothing is connected, or when the program on the computer is older than version 3. */
    val info: StateFlow<PcInfo?> = _info.asStateFlow()

    private val _volume = MutableStateFlow<PcVolume?>(null)
    val volume: StateFlow<PcVolume?> = _volume.asStateFlow()

    private val _windows = MutableStateFlow<List<PcWindow>?>(null)
    val windows: StateFlow<List<PcWindow>?> = _windows.asStateFlow()

    private val _clipboard = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val clipboard: SharedFlow<String> = _clipboard.asSharedFlow()

    private val _updated = MutableSharedFlow<Boolean>(extraBufferCapacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The program took the newer version of itself (true) or could not. */
    val updated: SharedFlow<Boolean> = _updated.asSharedFlow()

    /** Answers to picture requests; one request gives exactly one answer. */
    val frames: Channel<PcMessage> = Channel(Channel.CONFLATED)

    /** Set by the file sharing part: the computer wants to send files; the answer goes back through the function. */
    @Volatile
    var onUploadRequest: ((number: Int, closed: Boolean, reply: (String) -> Unit) -> Unit)? = null

    fun onPiece(piece: PcPiece, closed: Boolean, reply: (String) -> Unit) {
        when (piece) {
            is PcPiece.Line -> onLine(piece.text, closed, reply)
            is PcPiece.Picture -> frames.trySend(PcMessage.Frame(piece.width, piece.height, piece.jpeg))
        }
    }

    fun onLine(line: String, closed: Boolean, reply: (String) -> Unit) {
        when (val message = PcProtocol.parse(line)) {
            is PcMessage.Info -> _info.value = message.info
            is PcMessage.Clipboard -> _clipboard.tryEmit(message.text)
            is PcMessage.UploadRequest -> onUploadRequest?.invoke(message.number, closed, reply)
            is PcMessage.Frame, PcMessage.SameFrame, PcMessage.NoFrame -> frames.trySend(message)
            is PcMessage.Volume -> _volume.value = message.level?.let { PcVolume(it, message.muted) }
            is PcMessage.Windows -> _windows.value = message.windows
            is PcMessage.Updated -> _updated.tryEmit(message.ok)
            PcMessage.Pong, null -> Unit
        }
    }

    /** What the user just set, until the computer confirms it: the slider must not jump back. */
    fun expectVolume(level: Int, muted: Boolean) {
        _volume.value = PcVolume(level, muted)
    }

    fun reset() {
        _info.value = null
        _volume.value = null
        _windows.value = null
    }
}
