package uz.pult.sichqoncha.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

/**
 * A button that sends one key combination (or one media key when [consumer] is true). With an [icon] the picture is
 * shown and [label] is read by the screen reader; [caption] adds the label under the picture.
 */
data class KeyAction(
    @StringRes val label: Int,
    val modifiers: Int,
    val usage: Int,
    val consumer: Boolean = false,
    @DrawableRes val icon: Int? = null,
    val caption: Boolean = false
)
