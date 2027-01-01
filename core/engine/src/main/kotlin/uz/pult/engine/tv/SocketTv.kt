package uz.pult.engine.tv

import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.SSLException
import kotlin.concurrent.thread

/** What the Samsung and LG remotes have in common: a reading thread, a writing thread and the end of the link. */
abstract class SocketTv(private val onEvent: (TvEvent) -> Unit) : TvRemote {
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { job -> Thread(job, "tv-write").apply { isDaemon = true } }

    @Volatile
    protected var closed = false
        private set

    @Volatile
    protected var socket: WebSocket? = null

    protected var state = TvState()
        private set

    /** Why the link ended, as far as the steps done until now tell. */
    @Volatile
    protected var reason = TvError.UNREACHABLE

    /** Opens the link and reads until it ends. */
    @Throws(IOException::class)
    protected abstract fun run()

    protected open fun onClose() = Unit

    fun start(): TvRemote {
        thread(name = "tv-read", isDaemon = true) {
            try {
                run()
            } catch (e: SSLException) {
                if (generateSequence<Throwable>(e) { it.cause }.any { it is WrongTvException }) reason = TvError.CHANGED
            } catch (e: IOException) {
                // [reason] says what the user has to know.
            } finally {
                socket?.close()
                onClose()
                writer.shutdownNow()
                if (!closed) event(TvEvent.Closed(reason))
            }
        }
        return this
    }

    protected fun event(event: TvEvent) {
        if (!closed) onEvent(event)
    }

    protected fun publish(next: TvState) {
        if (next == state) return
        state = next
        event(TvEvent.State(next))
    }

    protected fun later(job: () -> Unit) {
        try {
            writer.execute {
                try {
                    job()
                } catch (e: IOException) {
                    socket?.close()
                }
            }
        } catch (e: RejectedExecutionException) {
            // The link is closed: the command goes nowhere.
        }
    }

    protected fun send(message: Map<String, Any?>) = later { socket?.send(Json.write(message)) }

    override fun close() {
        closed = true
        socket?.close()
        onClose()
        writer.shutdownNow()
    }

    protected companion object {
        const val CONNECT_MS = 4000
    }
}
