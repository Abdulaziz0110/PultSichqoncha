package uz.pult.sichqoncha.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import uz.pult.engine.tv.TvApp
import uz.pult.engine.tv.TvKind
import uz.pult.engine.tv.TvSecret

enum class DeviceKind {
    /** A computer with the PC program, over Wi-Fi, hotspot or USB. */
    PC,

    /** Anything paired over Bluetooth: the phone is its mouse and keyboard. */
    BLUETOOTH,
    ANDROID_TV, SAMSUNG_TV, LG_TV;

    val isTv: Boolean get() = this == ANDROID_TV || this == SAMSUNG_TV || this == LG_TV

    companion object {
        fun of(kind: TvKind): DeviceKind = when (kind) {
            TvKind.ANDROID -> ANDROID_TV
            TvKind.SAMSUNG -> SAMSUNG_TV
            TvKind.LG -> LG_TV
        }
    }
}

/** Something the phone was connected to. */
data class Device(
    val id: String,
    val kind: DeviceKind,
    val name: String,
    /** Network address, or the Bluetooth address. */
    val host: String = "",
    val port: Int = 0,
    /** Code of the PC program when it differs from the phone's own; token of a TV. */
    val secret: String = "",
    /** Certificate the TV showed when it was paired. */
    val pin: String = "",
    val mac: String? = null,
    /** The computer was used over a closed link: an open one is not accepted any more. */
    val safe: Boolean = false,
    val seen: Long = 0,
    val apps: List<TvApp> = emptyList()
) {
    val tvSecret: TvSecret get() = TvSecret(secret, pin, mac.orEmpty())

    /** True when a device that is off can be switched on over the network. */
    val canWake: Boolean get() = mac != null && kind != DeviceKind.BLUETOOTH
}

/** Devices as JSON text; broken entries are left out. */
internal object DeviceText {
    fun write(list: List<Device>): String = JSONArray().apply {
        for (d in list) {
            put(
                JSONObject().put("id", d.id).put("kind", d.kind.name).put("name", d.name).put("host", d.host).put("port", d.port)
                    .put("secret", d.secret).put("pin", d.pin).put("mac", d.mac.orEmpty()).put("safe", d.safe).put("seen", d.seen)
                    .put("apps", JSONArray().apply { for (a in d.apps) put(JSONObject().put("id", a.id).put("name", a.name).put("launch", a.launch)) })
            )
        }
    }.toString()

    fun read(text: String?): List<Device> {
        if (text.isNullOrBlank()) return emptyList()
        val array = try {
            JSONArray(text)
        } catch (e: JSONException) {
            return emptyList()
        }
        return List(array.length()) { array.optJSONObject(it) }.mapNotNull { item -> item?.let { read(it) } }
    }

    private fun read(item: JSONObject): Device? {
        val kind = DeviceKind.entries.firstOrNull { it.name == item.optString("kind") } ?: return null
        val id = item.optString("id").ifBlank { return null }
        val apps = item.optJSONArray("apps")
        return Device(
            id = id,
            kind = kind,
            name = item.optString("name").ifBlank { id },
            host = item.optString("host"),
            port = item.optInt("port"),
            secret = item.optString("secret"),
            pin = item.optString("pin"),
            mac = item.optString("mac").ifBlank { null },
            safe = item.optBoolean("safe"),
            seen = item.optLong("seen"),
            apps = List(apps?.length() ?: 0) { apps?.optJSONObject(it) }.mapNotNull { a ->
                a?.optString("id")?.ifBlank { null }?.let { TvApp(it, a.optString("name").ifBlank { it }, a.optString("launch").ifBlank { it }) }
            }
        )
    }

    /** Computers of version 3, kept under another name. */
    fun readOldComputers(text: String?): List<Device> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            List(array.length()) { array.getJSONObject(it) }.map { item ->
                val mac = item.optString("mac").ifBlank { null }
                val name = item.getString("name")
                Device("pc:" + (mac ?: name), DeviceKind.PC, name, item.getString("host"), secret = item.optString("code"), mac = mac, seen = item.optLong("seen"))
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }
}
