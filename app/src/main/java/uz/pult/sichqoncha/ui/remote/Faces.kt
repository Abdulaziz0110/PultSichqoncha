package uz.pult.sichqoncha.ui.remote

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.QuickKey
import uz.pult.sichqoncha.ui.MainViewModel

/** What is printed on a key and what it sends. With [icon] the name is only read aloud. */
class Face(@StringRes val name: Int, val modifiers: Int, val usage: Int, @DrawableRes val icon: Int? = null, val media: Boolean = false) {
    fun press(vm: MainViewModel) = if (media) vm.media(usage) else vm.stroke(modifiers, usage)
}

private fun media(name: Int, usage: Int, icon: Int) = Face(name, 0, usage, icon, media = true)

fun QuickKey.face(): Face = when (this) {
    QuickKey.VOLUME_DOWN -> media(R.string.k_volume_down, ConsumerKeys.VOLUME_DOWN, R.drawable.ic_volume_down)
    QuickKey.VOLUME_UP -> media(R.string.k_volume_up, ConsumerKeys.VOLUME_UP, R.drawable.ic_volume_up)
    QuickKey.MUTE -> media(R.string.k_mute, ConsumerKeys.MUTE, R.drawable.ic_mute)
    QuickKey.PLAY -> media(R.string.k_play, ConsumerKeys.PLAY_PAUSE, R.drawable.ic_player)
    QuickKey.ESC -> Face(R.string.k_esc, 0, Keys.ESCAPE)
    QuickKey.ENTER -> Face(R.string.k_enter, 0, Keys.ENTER, R.drawable.ic_enter)
    QuickKey.BACK -> Face(R.string.k_page_back, Modifiers.ALT, Keys.LEFT, R.drawable.ic_back)
    QuickKey.FULLSCREEN -> Face(R.string.k_full, 0, Keys.F11, R.drawable.ic_full)
    QuickKey.TAB -> Face(R.string.k_tab, 0, Keys.TAB)
    QuickKey.SPACE -> Face(R.string.k_space, 0, Keys.SPACE)
    QuickKey.DELETE -> Face(R.string.k_delete, 0, Keys.DELETE)
    QuickKey.COPY -> Face(R.string.k_copy, Modifiers.CTRL, Keys.C, R.drawable.ic_copy)
    QuickKey.PASTE -> Face(R.string.k_paste, Modifiers.CTRL, Keys.V, R.drawable.ic_clipboard)
    QuickKey.UNDO -> Face(R.string.k_undo, Modifiers.CTRL, Keys.Z, R.drawable.ic_undo)
    QuickKey.ALT_TAB -> Face(R.string.k_alt_tab, Modifiers.ALT, Keys.TAB, R.drawable.ic_window)
    QuickKey.DESKTOP -> Face(R.string.k_desktop, Modifiers.GUI, Keys.D, R.drawable.ic_desktop)
    QuickKey.LEFT -> Face(R.string.k_left, 0, Keys.LEFT, R.drawable.ic_left)
    QuickKey.RIGHT -> Face(R.string.k_right, 0, Keys.RIGHT, R.drawable.ic_right)
    QuickKey.UP -> Face(R.string.k_up, 0, Keys.UP, R.drawable.ic_up)
    QuickKey.DOWN -> Face(R.string.k_down, 0, Keys.DOWN, R.drawable.ic_down)
    QuickKey.PAGE_UP -> Face(R.string.k_page_up, 0, Keys.PAGE_UP)
    QuickKey.PAGE_DOWN -> Face(R.string.k_page_down, 0, Keys.PAGE_DOWN)
    QuickKey.REFRESH -> Face(R.string.k_refresh, 0, Keys.F5, R.drawable.ic_restart)
    QuickKey.CLOSE -> Face(R.string.k_close, Modifiers.ALT, Keys.F4, R.drawable.ic_close)
    QuickKey.SCREENSHOT -> Face(R.string.k_screenshot, Modifiers.GUI or Modifiers.SHIFT, Keys.S, R.drawable.ic_camera)
    QuickKey.LANGUAGE -> Face(R.string.k_language, Modifiers.ALT or Modifiers.SHIFT, Keys.NONE, R.drawable.ic_globe)
}

/** Groups of keys in the typing section. */
enum class KeyGroup(@StringRes val title: Int, val columns: Int, val keys: List<Face>) {
    MAIN(
        R.string.group_main, 4, listOf(
            Face(R.string.k_esc, 0, Keys.ESCAPE), Face(R.string.k_tab, 0, Keys.TAB), Face(R.string.k_delete, 0, Keys.DELETE), Face(R.string.k_win, Modifiers.GUI, Keys.NONE),
            Face(R.string.k_home, 0, Keys.HOME), Face(R.string.k_up, 0, Keys.UP, R.drawable.ic_up), Face(R.string.k_end, 0, Keys.END), Face(R.string.k_page_up, 0, Keys.PAGE_UP),
            Face(R.string.k_left, 0, Keys.LEFT, R.drawable.ic_left), Face(R.string.k_down, 0, Keys.DOWN, R.drawable.ic_down),
            Face(R.string.k_right, 0, Keys.RIGHT, R.drawable.ic_right), Face(R.string.k_page_down, 0, Keys.PAGE_DOWN),
            Face(R.string.k_language_short, Modifiers.ALT or Modifiers.SHIFT, Keys.NONE), Face(R.string.k_caps, 0, Keys.CAPS_LOCK),
            Face(R.string.k_menu, 0, Keys.MENU), Face(R.string.k_print, 0, Keys.PRINT_SCREEN)
        )
    ),
    EDIT(
        R.string.group_edit, 3, listOf(
            Face(R.string.k_copy, Modifiers.CTRL, Keys.C), Face(R.string.k_paste, Modifiers.CTRL, Keys.V), Face(R.string.k_cut, Modifiers.CTRL, Keys.X),
            Face(R.string.k_select_all, Modifiers.CTRL, Keys.A), Face(R.string.k_undo, Modifiers.CTRL, Keys.Z), Face(R.string.k_redo, Modifiers.CTRL, Keys.Y),
            Face(R.string.k_save, Modifiers.CTRL, Keys.S), Face(R.string.k_find, Modifiers.CTRL, Keys.F), Face(R.string.k_printer, Modifiers.CTRL, Keys.P)
        )
    ),
    NUMBERS(
        R.string.group_numbers, 4, listOf(
            Face(R.string.n7, 0, Keys.ONE + 6), Face(R.string.n8, 0, Keys.ONE + 7), Face(R.string.n9, 0, Keys.ONE + 8), Face(R.string.k_backspace, 0, Keys.BACKSPACE, R.drawable.ic_backspace),
            Face(R.string.n4, 0, Keys.ONE + 3), Face(R.string.n5, 0, Keys.ONE + 4), Face(R.string.n6, 0, Keys.ONE + 5), Face(R.string.n_minus, 0, 0x2D),
            Face(R.string.n1, 0, Keys.ONE), Face(R.string.n2, 0, Keys.ONE + 1), Face(R.string.n3, 0, Keys.ONE + 2), Face(R.string.n_plus, Modifiers.SHIFT, 0x2E),
            Face(R.string.n_comma, 0, 0x36), Face(R.string.n0, 0, Keys.ONE + 9), Face(R.string.n_dot, 0, 0x37), Face(R.string.k_enter, 0, Keys.ENTER, R.drawable.ic_enter)
        )
    ),
    BROWSER(
        R.string.group_browser, 3, listOf(
            Face(R.string.k_new_tab, Modifiers.CTRL, Keys.T), Face(R.string.k_close_tab, Modifiers.CTRL, Keys.W), Face(R.string.k_reopen, Modifiers.CTRL or Modifiers.SHIFT, Keys.T),
            Face(R.string.k_page_back, Modifiers.ALT, Keys.LEFT), Face(R.string.k_page_forward, Modifiers.ALT, Keys.RIGHT), Face(R.string.k_refresh, 0, Keys.F5),
            Face(R.string.k_next_tab, Modifiers.CTRL, Keys.TAB), Face(R.string.k_address, Modifiers.CTRL, Keys.L), Face(R.string.k_full, 0, Keys.F11)
        )
    ),
    FUNCTION(
        R.string.group_function, 4,
        listOf(R.string.f1, R.string.f2, R.string.f3, R.string.f4, R.string.f5, R.string.f6, R.string.f7, R.string.f8, R.string.f9, R.string.f10, R.string.f11, R.string.f12)
            .mapIndexed { i, name -> Face(name, 0, Keys.function(i + 1)) }
    )
}
