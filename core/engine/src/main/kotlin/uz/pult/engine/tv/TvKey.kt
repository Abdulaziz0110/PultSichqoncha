package uz.pult.engine.tv

/** Keys of a TV remote, whatever the TV understands. */
enum class TvKey {
    POWER, HOME, BACK, MENU, INFO, GUIDE, INPUT, SETTINGS, EXIT,
    UP, DOWN, LEFT, RIGHT, OK,
    VOLUME_UP, VOLUME_DOWN, MUTE, CHANNEL_UP, CHANNEL_DOWN,
    PLAY_PAUSE, STOP, REWIND, FORWARD, PREVIOUS, NEXT,
    D0, D1, D2, D3, D4, D5, D6, D7, D8, D9,
    RED, GREEN, YELLOW, BLUE, SUBTITLES, BACKSPACE, ENTER;

    companion object {
        fun digit(n: Int): TvKey = entries[D0.ordinal + n.coerceIn(0, 9)]
    }
}

enum class TvKind { ANDROID, SAMSUNG, LG }

/** A TV that answered in the local network. */
data class FoundTv(val kind: TvKind, val name: String, val host: String, val port: Int, val id: String)

/** An app on the TV; [launch] is what the TV wants to hear to open it. */
data class TvApp(val id: String, val name: String, val launch: String = id)

/** What a connected TV tells about itself. */
data class TvState(
    val volume: Int? = null,
    val volumeMax: Int = 100,
    val muted: Boolean = false,
    val app: String? = null,
    val on: Boolean = true,
    val apps: List<TvApp> = emptyList()
)

/** What a kind of TV can do; the screens show only what works. */
enum class TvAbility { POINTER, TEXT, APPS, VOLUME_LEVEL, CHANNELS, LONG_PRESS }

sealed interface TvEvent {
    /** The TV shows a code (Android TV) or a question "Allow?" (Samsung, LG). */
    data object NeedsCode : TvEvent
    data object NeedsPermission : TvEvent
    /** Paired: [secret] must be stored and given back with the next connection. */
    data class Paired(val secret: TvSecret) : TvEvent
    data class Ready(val name: String?) : TvEvent
    data class State(val state: TvState) : TvEvent
    data class Closed(val reason: TvError) : TvEvent
}

enum class TvError { NONE, UNREACHABLE, REFUSED, WRONG_CODE, NOT_PAIRED, CHANGED, LOST }

/** What the phone must remember about a paired TV. */
data class TvSecret(val token: String = "", val pin: String = "", val mac: String = "")

/** A connection to one TV. All functions may be called from any thread and never block. */
interface TvRemote {
    val abilities: Set<TvAbility>

    fun press(key: TvKey)

    /** Holding a key down or letting it go; kinds without that ability press it once. */
    fun hold(key: TvKey, down: Boolean)

    fun move(dx: Int, dy: Int) = Unit

    fun click() = press(TvKey.OK)

    fun scroll(notches: Int) = Unit

    /** Puts [text] into the input field that is open on the TV. */
    fun text(text: String) = Unit

    /** The user changed what is typed from [old] to [new]. */
    fun edit(old: String, new: String) {
        val change = uz.pult.engine.TextTyper.edit(old, new)
        repeat(change.deletions) { press(TvKey.BACKSPACE) }
        if (change.added.isNotEmpty()) text(change.added)
    }

    fun volume(level: Int) = Unit

    fun launch(app: TvApp) = Unit

    /** Opens a web address or a video on the TV. */
    fun open(url: String) = Unit

    fun close()
}
