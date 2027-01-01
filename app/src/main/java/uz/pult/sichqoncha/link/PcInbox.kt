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
import uz.pult.engine.PcProtocol

/** Everything the PC program tells the phone, whichever link it came through. */
class PcInbox {
    private val _info = MutableStateFlow<PcInfo?>(null)

    /** Null while nothing is connected, or when the program on the computer is older than version 3. */
    val info: StateFlow<PcInfo?> = _info.asStateFlow()

    private val _clipboard = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val clipboard: SharedFlow<String> = _clipboard.asSharedFlow()

    /** Answers to picture requests; one request gives exactly one answer. */
    val frames: Channel<PcMessage> = Channel(Channel.CONFLATED)

    /** Set by the file sharing part: the computer wants to send files; the answer goes back through the function. */
    @Volatile
    var onUploadRequest: ((number: Int, reply: (String) -> Unit) -> Unit)? = null

    fun onLine(line: String, reply: (String) -> Unit) {
        when (val message = PcProtocol.parse(line)) {
            is PcMessage.Info -> _info.value = message.info
            is PcMessage.Clipboard -> _clipboard.tryEmit(message.text)
            is PcMessage.UploadRequest -> onUploadRequest?.invoke(message.number, reply)
            is PcMessage.Frame, PcMessage.SameFrame, PcMessage.NoFrame -> frames.trySend(message)
            PcMessage.Pong, null -> Unit
        }
    }

    fun reset() {
        _info.value = null
    }
}
