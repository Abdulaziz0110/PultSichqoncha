package uz.pult.engine.tv

import uz.pult.engine.ConsumerKeys
import uz.pult.engine.KeyStroke
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers

/** What a key of a TV remote means on a keyboard. */
sealed interface ComputerKey {
    data class Stroke(val stroke: KeyStroke) : ComputerKey
    data class Media(val usage: Int) : ComputerKey

    companion object {
        /**
         * [bluetooth]: TVs and TV boxes understand "home", "back" and "channel" of the media page of a Bluetooth keyboard;
         * Windows gets the key a person would press there.
         */
        fun of(key: TvKey, bluetooth: Boolean): ComputerKey? = when (key) {
            TvKey.UP -> stroke(Keys.UP)
            TvKey.DOWN -> stroke(Keys.DOWN)
            TvKey.LEFT -> stroke(Keys.LEFT)
            TvKey.RIGHT -> stroke(Keys.RIGHT)
            TvKey.OK, TvKey.ENTER -> stroke(Keys.ENTER)
            TvKey.BACK -> if (bluetooth) Media(0x224) else stroke(Keys.ESCAPE)
            TvKey.EXIT -> stroke(Keys.ESCAPE)
            TvKey.HOME -> if (bluetooth) Media(ConsumerKeys.BROWSER_HOME) else Stroke(KeyStroke(Modifiers.GUI, Keys.NONE))
            TvKey.MENU, TvKey.SETTINGS -> if (bluetooth) Media(0x40) else stroke(Keys.MENU)
            TvKey.POWER -> if (bluetooth) Media(0x30) else null
            TvKey.VOLUME_UP -> Media(ConsumerKeys.VOLUME_UP)
            TvKey.VOLUME_DOWN -> Media(ConsumerKeys.VOLUME_DOWN)
            TvKey.MUTE -> Media(ConsumerKeys.MUTE)
            TvKey.CHANNEL_UP -> if (bluetooth) Media(0x9C) else stroke(Keys.PAGE_UP)
            TvKey.CHANNEL_DOWN -> if (bluetooth) Media(0x9D) else stroke(Keys.PAGE_DOWN)
            TvKey.PLAY_PAUSE -> Media(ConsumerKeys.PLAY_PAUSE)
            TvKey.STOP -> Media(ConsumerKeys.STOP)
            TvKey.NEXT, TvKey.FORWARD -> Media(ConsumerKeys.NEXT_TRACK)
            TvKey.PREVIOUS, TvKey.REWIND -> Media(ConsumerKeys.PREV_TRACK)
            TvKey.D0 -> stroke(Keys.ONE + 9)
            TvKey.D1, TvKey.D2, TvKey.D3, TvKey.D4, TvKey.D5, TvKey.D6, TvKey.D7, TvKey.D8, TvKey.D9 ->
                stroke(Keys.ONE + key.ordinal - TvKey.D1.ordinal)
            TvKey.BACKSPACE -> stroke(Keys.BACKSPACE)
            TvKey.INFO, TvKey.GUIDE, TvKey.INPUT, TvKey.RED, TvKey.GREEN, TvKey.YELLOW, TvKey.BLUE, TvKey.SUBTITLES -> null
        }

        private fun stroke(usage: Int) = Stroke(KeyStroke(0, usage))

        /** The key of a TV that does what a key of the keyboard does; null for keys TVs do not have. */
        fun toTv(modifiers: Int, usage: Int): TvKey? = if (modifiers != 0) null else when (usage) {
            Keys.UP -> TvKey.UP
            Keys.DOWN -> TvKey.DOWN
            Keys.LEFT -> TvKey.LEFT
            Keys.RIGHT -> TvKey.RIGHT
            Keys.ENTER -> TvKey.ENTER
            Keys.ESCAPE -> TvKey.BACK
            Keys.BACKSPACE -> TvKey.BACKSPACE
            Keys.HOME -> TvKey.HOME
            Keys.MENU -> TvKey.MENU
            Keys.PAGE_UP -> TvKey.CHANNEL_UP
            Keys.PAGE_DOWN -> TvKey.CHANNEL_DOWN
            Keys.ONE + 9 -> TvKey.D0
            in Keys.ONE..Keys.ONE + 8 -> TvKey.entries[TvKey.D1.ordinal + usage - Keys.ONE]
            else -> null
        }

        fun mediaToTv(usage: Int): TvKey? = when (usage) {
            ConsumerKeys.PLAY_PAUSE -> TvKey.PLAY_PAUSE
            ConsumerKeys.NEXT_TRACK -> TvKey.FORWARD
            ConsumerKeys.PREV_TRACK -> TvKey.REWIND
            ConsumerKeys.STOP -> TvKey.STOP
            ConsumerKeys.MUTE -> TvKey.MUTE
            ConsumerKeys.VOLUME_UP -> TvKey.VOLUME_UP
            ConsumerKeys.VOLUME_DOWN -> TvKey.VOLUME_DOWN
            ConsumerKeys.BROWSER_HOME -> TvKey.HOME
            else -> null
        }
    }
}
