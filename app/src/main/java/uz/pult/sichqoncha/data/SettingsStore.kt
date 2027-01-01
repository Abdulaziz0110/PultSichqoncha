package uz.pult.sichqoncha.data

import android.content.Context
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uz.pult.engine.NetProtocol
import uz.pult.engine.PcSecret
import uz.pult.engine.tv.TvIdentity

/** Settings, devices and buttons of the user (SharedPreferences). */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private val _devices = MutableStateFlow(loadDevices())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val _links = MutableStateFlow(QuickLinkText.read(prefs.getString(KEY_LINKS, null)))
    val links: StateFlow<List<QuickLink>> = _links.asStateFlow()

    private val _buttons = MutableStateFlow(MyButtonText.read(prefs.getString(KEY_BUTTONS, null)))
    val buttons: StateFlow<List<MyButton>> = _buttons.asStateFlow()

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = sanitize(transform(_state.value))
        _state.value = next
        prefs.edit()
            .putFloat(KEY_SENSITIVITY, next.sensitivity)
            .putFloat(KEY_SCROLL_SPEED, next.scrollSpeed)
            .putBoolean(KEY_ACCELERATION, next.acceleration)
            .putBoolean(KEY_NATURAL, next.naturalScroll)
            .putBoolean(KEY_TAP, next.tapToClick)
            .putBoolean(KEY_KEEP_ON, next.keepScreenOn)
            .putBoolean(KEY_HAPTICS, next.haptics)
            .putFloat(KEY_AIR, next.airSensitivity)
            .putString(KEY_VOLUME_KEYS, next.volumeKeys.name)
            .putBoolean(KEY_AUTO, next.autoReconnect)
            .putBoolean(KEY_GESTURES, next.gestures)
            .putString(KEY_THEME, next.theme.name)
            .putString(KEY_QUICK_KEYS, next.quickKeys.joinToString(",") { it.name })
            .putString(KEY_PLAYER, next.player.name)
            .putString(KEY_VOICE, next.voice)
            .putBoolean(KEY_TV_SWIPE, next.tvSwipe)
            .apply()
    }

    // ------------------------------------------------------------------ devices

    /** Puts the device first in the list; a known one is replaced. */
    @Synchronized
    fun remember(device: Device) {
        val others = _devices.value.filter { it.id != device.id && !(it.kind == device.kind && device.kind == DeviceKind.PC && it.name == device.name && (it.mac == null || device.mac == null)) }
        saveDevices((listOf(device) + others).take(MAX_DEVICES))
    }

    /** Changes a known device without moving it. */
    @Synchronized
    fun change(id: String, transform: (Device) -> Device) = saveDevices(_devices.value.map { if (it.id == id) transform(it) else it })

    @Synchronized
    fun forget(id: String) = saveDevices(_devices.value.filter { it.id != id })

    fun device(id: String): Device? = _devices.value.firstOrNull { it.id == id }

    private fun saveDevices(list: List<Device>) {
        if (list == _devices.value) return
        _devices.value = list
        prefs.edit().putString(KEY_DEVICES, DeviceText.write(list)).apply()
    }

    private fun loadDevices(): List<Device> {
        prefs.getString(KEY_DEVICES, null)?.let { return DeviceText.read(it) }
        // First start of version 4: what version 3 remembered.
        val old = DeviceText.readOldComputers(prefs.getString(KEY_COMPUTERS, null))
        val bluetooth = prefs.getString(KEY_LAST_HID, null)?.ifBlank { null }?.let { listOf(Device("bt:$it", DeviceKind.BLUETOOTH, it, it)) }.orEmpty()
        return old + bluetooth
    }

    // ------------------------------------------------------------------ programs, sites and own buttons

    @Synchronized
    fun addLink(link: QuickLink) = saveLinks((_links.value.filter { it.target != link.target } + link).takeLast(MAX_LINKS))

    @Synchronized
    fun removeLink(link: QuickLink) = saveLinks(_links.value - link)

    private fun saveLinks(list: List<QuickLink>) {
        _links.value = list
        prefs.edit().putString(KEY_LINKS, QuickLinkText.write(list)).apply()
    }

    /** Adds a button, or replaces the one with the same id at its place. */
    @Synchronized
    fun saveButton(button: MyButton) {
        val list = _buttons.value
        saveButtons(if (list.any { it.id == button.id }) list.map { if (it.id == button.id) button else it } else (list + button).takeLast(MAX_BUTTONS))
    }

    @Synchronized
    fun removeButton(id: String) = saveButtons(_buttons.value.filter { it.id != id })

    private fun saveButtons(list: List<MyButton>) {
        _buttons.value = list
        prefs.edit().putString(KEY_BUTTONS, MyButtonText.write(list)).apply()
    }

    // ------------------------------------------------------------------ who this phone is

    /** Permanent code of this phone for PC programs that come from it: six digits and twelve letters. */
    @Synchronized
    fun phoneSecret(): String {
        val random = SecureRandom()
        val code = prefs.getString(KEY_PHONE_CODE, "").orEmpty().takeIf { NetProtocol.isValidCode(it) }
            ?: buildString { repeat(NetProtocol.CODE_LENGTH) { append(random.nextInt(10)) } }
        val saved = code + prefs.getString(KEY_PHONE_KEY, "").orEmpty()
        if (PcSecret.isLong(saved)) return saved
        val secret = code + PcSecret.newKey(random)
        prefs.edit().putString(KEY_PHONE_CODE, code).putString(KEY_PHONE_KEY, secret.drop(NetProtocol.CODE_LENGTH)).apply()
        return secret
    }

    /** Key and certificate TVs recognise this phone by. Making them takes a moment: never call this on the main thread. */
    @Synchronized
    fun tvIdentity(): TvIdentity {
        prefs.getString(KEY_TV_IDENTITY, null)?.let { text -> TvIdentity.fromText(text)?.let { return it } }
        return TvIdentity.create().also { prefs.edit().putString(KEY_TV_IDENTITY, it.toText()).apply() }
    }

    /** True once a PC program has connected to this phone by itself. */
    fun quickPaired(): Boolean = prefs.getBoolean(KEY_QUICK_PAIRED, false)

    fun saveQuickPaired() {
        prefs.edit().putBoolean(KEY_QUICK_PAIRED, true).apply()
    }

    /** Section of the remote that was open last, by kind of device. */
    fun lastSection(kind: String): String = prefs.getString(KEY_SECTION + kind, "").orEmpty()

    fun saveLastSection(kind: String, section: String) {
        prefs.edit().putString(KEY_SECTION + kind, section).apply()
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        return sanitize(
            AppSettings(
                sensitivity = prefs.getFloat(KEY_SENSITIVITY, d.sensitivity),
                scrollSpeed = prefs.getFloat(KEY_SCROLL_SPEED, d.scrollSpeed),
                acceleration = prefs.getBoolean(KEY_ACCELERATION, d.acceleration),
                naturalScroll = prefs.getBoolean(KEY_NATURAL, d.naturalScroll),
                tapToClick = prefs.getBoolean(KEY_TAP, d.tapToClick),
                keepScreenOn = prefs.getBoolean(KEY_KEEP_ON, d.keepScreenOn),
                haptics = prefs.getBoolean(KEY_HAPTICS, d.haptics),
                airSensitivity = prefs.getFloat(KEY_AIR, d.airSensitivity),
                volumeKeys = named(KEY_VOLUME_KEYS, VolumeKeysMode.entries) ?: d.volumeKeys,
                autoReconnect = prefs.getBoolean(KEY_AUTO, d.autoReconnect),
                gestures = prefs.getBoolean(KEY_GESTURES, d.gestures),
                theme = named(KEY_THEME, ThemeMode.entries) ?: d.theme,
                quickKeys = prefs.getString(KEY_QUICK_KEYS, null)?.split(',')?.mapNotNull { name -> QuickKey.entries.firstOrNull { it.name == name } } ?: d.quickKeys,
                player = named(KEY_PLAYER, PlayerMode.entries) ?: d.player,
                voice = prefs.getString(KEY_VOICE, null) ?: d.voice,
                tvSwipe = prefs.getBoolean(KEY_TV_SWIPE, d.tvSwipe)
            )
        )
    }

    private fun <T : Enum<T>> named(key: String, entries: List<T>): T? = prefs.getString(key, null)?.let { name -> entries.firstOrNull { it.name == name } }

    private fun sanitize(s: AppSettings): AppSettings = s.copy(
        sensitivity = s.sensitivity.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY),
        scrollSpeed = s.scrollSpeed.coerceIn(MIN_SCROLL, MAX_SCROLL),
        airSensitivity = s.airSensitivity.coerceIn(MIN_AIR, MAX_AIR),
        quickKeys = s.quickKeys.takeIf { it.size == QuickKey.DEFAULT.size } ?: QuickKey.DEFAULT
    )

    companion object {
        const val MIN_SENSITIVITY = 0.5f
        const val MAX_SENSITIVITY = 4f
        const val MIN_SCROLL = 0.5f
        const val MAX_SCROLL = 3f
        const val MIN_AIR = 0.3f
        const val MAX_AIR = 3f
        const val MAX_DEVICES = 12
        const val MAX_LINKS = 24
        const val MAX_BUTTONS = 24

        const val PREFS_NAME = "pult_settings"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_SCROLL_SPEED = "scroll_speed"
        private const val KEY_ACCELERATION = "acceleration"
        private const val KEY_NATURAL = "natural_scroll"
        private const val KEY_TAP = "tap_to_click"
        private const val KEY_KEEP_ON = "keep_screen_on"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_AIR = "air_sensitivity"
        private const val KEY_VOLUME_KEYS = "volume_keys"
        private const val KEY_AUTO = "auto_reconnect"
        private const val KEY_GESTURES = "gestures"
        private const val KEY_THEME = "theme"
        private const val KEY_QUICK_KEYS = "quick_keys"
        private const val KEY_PLAYER = "player"
        private const val KEY_VOICE = "voice"
        private const val KEY_TV_SWIPE = "tv_swipe"
        private const val KEY_PHONE_CODE = "phone_code"
        private const val KEY_PHONE_KEY = "phone_key"
        private const val KEY_TV_IDENTITY = "tv_identity"
        private const val KEY_QUICK_PAIRED = "quick_paired"
        private const val KEY_DEVICES = "devices"
        private const val KEY_LINKS = "links"
        private const val KEY_BUTTONS = "buttons"
        private const val KEY_SECTION = "section_"

        // Names of version 3, read once.
        private const val KEY_COMPUTERS = "computers"
        private const val KEY_LAST_HID = "last_hid_host"
    }
}
