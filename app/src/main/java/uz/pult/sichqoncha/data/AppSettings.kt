package uz.pult.sichqoncha.data

import uz.pult.engine.AirMouseConfig
import uz.pult.engine.TouchpadConfig

/** What the phone volume buttons do while the remote is open. */
enum class VolumeKeysMode { OFF, VOLUME, SLIDES }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Whose keys the player buttons send. */
enum class PlayerMode { YOUTUBE, VIDEO, MUSIC }

/** Keys the user can put under the touchpad. */
enum class QuickKey {
    VOLUME_DOWN, VOLUME_UP, MUTE, PLAY, ESC, ENTER, BACK, FULLSCREEN, TAB, SPACE, DELETE, COPY, PASTE, UNDO, ALT_TAB, DESKTOP,
    LEFT, RIGHT, UP, DOWN, PAGE_UP, PAGE_DOWN, REFRESH, CLOSE, SCREENSHOT, LANGUAGE;

    companion object {
        val DEFAULT = listOf(VOLUME_DOWN, VOLUME_UP, PLAY, ESC, ENTER)
    }
}

data class AppSettings(
    val sensitivity: Float = 1.5f,
    val scrollSpeed: Float = 1.0f,
    val acceleration: Boolean = true,
    val naturalScroll: Boolean = false,
    val tapToClick: Boolean = true,
    val keepScreenOn: Boolean = true,
    val haptics: Boolean = true,
    val airSensitivity: Float = 1.0f,
    val volumeKeys: VolumeKeysMode = VolumeKeysMode.VOLUME,
    val autoReconnect: Boolean = true,
    /** Zoom with two fingers and swipes with three. */
    val gestures: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val quickKeys: List<QuickKey> = QuickKey.DEFAULT,
    val player: PlayerMode = PlayerMode.YOUTUBE,
    /** Language of speech: "uz-UZ", "ru-RU" or "en-US". */
    val voice: String = "uz-UZ",
    /** Swiping instead of arrow keys on the TV remote. */
    val tvSwipe: Boolean = false
)

fun AppSettings.toConfig(density: Float): TouchpadConfig = TouchpadConfig(
    sensitivity = sensitivity,
    acceleration = acceleration,
    scrollSpeed = scrollSpeed,
    naturalScroll = naturalScroll,
    tapToClick = tapToClick,
    gestures = gestures,
    density = density
)

fun AppSettings.toAirConfig(): AirMouseConfig = AirMouseConfig(sensitivity = airSensitivity)
