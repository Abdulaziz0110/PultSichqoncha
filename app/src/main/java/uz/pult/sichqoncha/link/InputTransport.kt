package uz.pult.sichqoncha.link

import uz.pult.engine.tv.ComputerKey
import uz.pult.engine.tv.TvKey

/** A way to deliver what the user does on the phone to a computer or a TV. */
interface InputTransport {
    /** True when any Unicode text can be typed (PC program, TVs), false for US-ASCII only (Bluetooth HID). */
    val supportsUnicodeText: Boolean

    fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int)
    fun setButton(mask: Int, down: Boolean)
    fun click(mask: Int)
    fun tapKey(modifiers: Int, usage: Int)

    /** Presses a key and keeps it down until it is released (games, Ctrl with the wheel). */
    fun holdKey(usage: Int, down: Boolean)
    fun sendConsumer(usage: Int)
    fun typeText(text: String)

    /** A key of a TV remote. */
    fun tvKey(key: TvKey) {
        when (val own = ComputerKey.of(key, bluetooth = !supportsUnicodeText)) {
            is ComputerKey.Stroke -> tapKey(own.stroke.modifiers, own.stroke.usage)
            is ComputerKey.Media -> sendConsumer(own.usage)
            null -> Unit
        }
    }
}

/** A link to the PC program: besides input it carries the commands of [uz.pult.engine.PcProtocol]. */
interface ProgramLink : InputTransport {
    /** Returns false when nothing is connected. */
    fun sendLine(line: String): Boolean
}
