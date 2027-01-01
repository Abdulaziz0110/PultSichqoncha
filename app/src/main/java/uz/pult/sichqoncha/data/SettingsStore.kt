package uz.pult.sichqoncha.data

import android.content.Context
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uz.pult.engine.NetProtocol

/** Settings and remembered connection details (SharedPreferences). */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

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
            .apply()
    }

    fun lastHost(): String = prefs.getString(KEY_LAST_HOST, "") ?: ""

    fun lastCode(): String = prefs.getString(KEY_LAST_CODE, "") ?: ""

    fun saveLastHost(host: String, code: String) {
        prefs.edit().putString(KEY_LAST_HOST, host).putString(KEY_LAST_CODE, code).apply()
    }

    private val _computers = MutableStateFlow(SavedItems.pcsFromText(prefs.getString(KEY_COMPUTERS, null)))
    val computers: StateFlow<List<SavedPc>> = _computers.asStateFlow()

    private val _links = MutableStateFlow(SavedItems.linksFromText(prefs.getString(KEY_LINKS, null)))
    val links: StateFlow<List<QuickLink>> = _links.asStateFlow()

    /** Puts the computer first in the list; a known one is replaced. */
    @Synchronized
    fun rememberComputer(pc: SavedPc) {
        val others = _computers.value.filter { it.id != pc.id && !(it.name == pc.name && (it.mac == null || pc.mac == null)) }
        saveComputers((listOf(pc) + others).take(MAX_COMPUTERS))
    }

    @Synchronized
    fun forgetComputer(id: String) = saveComputers(_computers.value.filter { it.id != id })

    private fun saveComputers(list: List<SavedPc>) {
        _computers.value = list
        prefs.edit().putString(KEY_COMPUTERS, SavedItems.pcsToText(list)).apply()
    }

    @Synchronized
    fun addLink(link: QuickLink) = saveLinks((_links.value.filter { it.target != link.target } + link).takeLast(MAX_LINKS))

    @Synchronized
    fun removeLink(link: QuickLink) = saveLinks(_links.value - link)

    private fun saveLinks(list: List<QuickLink>) {
        _links.value = list
        prefs.edit().putString(KEY_LINKS, SavedItems.linksToText(list)).apply()
    }

    /** Permanent code of this phone for PC programs that were downloaded from it. */
    @Synchronized
    fun phoneCode(): String {
        val saved = prefs.getString(KEY_PHONE_CODE, "") ?: ""
        if (NetProtocol.isValidCode(saved)) return saved
        val random = SecureRandom()
        val code = buildString { repeat(NetProtocol.CODE_LENGTH) { append(random.nextInt(10)) } }
        prefs.edit().putString(KEY_PHONE_CODE, code).apply()
        return code
    }

    /** True once a PC program has connected to this phone by itself. */
    fun quickPaired(): Boolean = prefs.getBoolean(KEY_QUICK_PAIRED, false)

    fun saveQuickPaired() {
        prefs.edit().putBoolean(KEY_QUICK_PAIRED, true).apply()
    }

    /** Bluetooth address of the computer the phone was last connected to as a mouse. */
    fun lastHidHost(): String = prefs.getString(KEY_LAST_HID, "") ?: ""

    fun saveLastHidHost(address: String) {
        prefs.edit().putString(KEY_LAST_HID, address).apply()
    }

    fun lastTab(): Int = prefs.getInt(KEY_LAST_TAB, 0).coerceIn(0, MAX_TAB)

    fun saveLastTab(tab: Int) {
        prefs.edit().putInt(KEY_LAST_TAB, tab.coerceIn(0, MAX_TAB)).apply()
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        val volume = VolumeKeysMode.entries.firstOrNull { it.name == prefs.getString(KEY_VOLUME_KEYS, null) } ?: d.volumeKeys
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
                volumeKeys = volume,
                autoReconnect = prefs.getBoolean(KEY_AUTO, d.autoReconnect),
                gestures = prefs.getBoolean(KEY_GESTURES, d.gestures),
                theme = ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: d.theme
            )
        )
    }

    private fun sanitize(s: AppSettings): AppSettings = s.copy(
        sensitivity = s.sensitivity.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY),
        scrollSpeed = s.scrollSpeed.coerceIn(MIN_SCROLL, MAX_SCROLL),
        airSensitivity = s.airSensitivity.coerceIn(MIN_AIR, MAX_AIR)
    )

    companion object {
        const val MIN_SENSITIVITY = 0.5f
        const val MAX_SENSITIVITY = 4f
        const val MIN_SCROLL = 0.5f
        const val MAX_SCROLL = 3f
        const val MIN_AIR = 0.3f
        const val MAX_AIR = 3f
        const val MAX_TAB = 8
        const val MAX_COMPUTERS = 5
        const val MAX_LINKS = 24

        private const val PREFS_NAME = "pult_settings"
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
        private const val KEY_LAST_HOST = "last_host"
        private const val KEY_LAST_CODE = "last_code"
        private const val KEY_LAST_HID = "last_hid_host"
        private const val KEY_LAST_TAB = "last_panel"
        private const val KEY_PHONE_CODE = "phone_code"
        private const val KEY_QUICK_PAIRED = "quick_paired"
        private const val KEY_GESTURES = "gestures"
        private const val KEY_THEME = "theme"
        private const val KEY_COMPUTERS = "computers"
        private const val KEY_LINKS = "links"
    }
}
