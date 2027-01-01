package uz.pult.sichqoncha.link

/** A way to deliver mouse and keyboard input to a computer. */
interface InputTransport {
    /** True when any Unicode text can be typed (PC program), false for US-ASCII only (Bluetooth HID). */
    val supportsUnicodeText: Boolean

    fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int)

    fun setButton(mask: Int, down: Boolean)

    fun click(mask: Int)

    fun tapKey(modifiers: Int, usage: Int)

    /** Presses a key and keeps it down until it is released (games, Ctrl with the wheel). */
    fun holdKey(usage: Int, down: Boolean)

    fun sendConsumer(usage: Int)

    fun typeText(text: String)
}

/** A link to the PC program: besides input it carries the commands of [uz.pult.engine.PcProtocol]. */
interface ProgramLink : InputTransport {
    /** Returns false when nothing is connected. */
    fun sendLine(line: String): Boolean
}
