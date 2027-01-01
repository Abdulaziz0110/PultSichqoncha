package uz.pult.sichqoncha.data

import uz.pult.engine.AirMouseConfig
import uz.pult.engine.TouchpadConfig

/** What the phone volume buttons do while the control screen is open. */
enum class VolumeKeysMode { OFF, VOLUME, SLIDES }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val sensitivity: Float = 1.5f,
    val scrollSpeed: Float = 1.0f,
    val acceleration: Boolean = true,
    val naturalScroll: Boolean = false,
    val tapToClick: Boolean = true,
    val keepScreenOn: Boolean = true,
    val haptics: Boolean = true,
    val airSensitivity: Float = 1.0f,
    val volumeKeys: VolumeKeysMode = VolumeKeysMode.SLIDES,
    val autoReconnect: Boolean = true,
    /** Zoom with two fingers and swipes with three. */
    val gestures: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM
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
