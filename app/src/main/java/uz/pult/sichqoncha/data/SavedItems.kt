package uz.pult.sichqoncha.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A computer the phone was connected to over the network. */
data class SavedPc(
    val name: String,
    val host: String,
    /** Code of the PC program when it differs from the phone's own code, otherwise empty. */
    val code: String,
    val mac: String?,
    val lastSeen: Long
) {
    val id: String get() = mac ?: name
}

/** A site or program the user added to the quick panel. */
data class QuickLink(val name: String, val target: String)

/** Stores small lists as JSON text; broken text gives an empty list. */
internal object SavedItems {
    fun pcsToText(list: List<SavedPc>): String = JSONArray().apply {
        for (pc in list) {
            put(
                JSONObject().put("name", pc.name).put("host", pc.host).put("code", pc.code)
                    .put("mac", pc.mac ?: "").put("seen", pc.lastSeen)
            )
        }
    }.toString()

    fun pcsFromText(text: String?): List<SavedPc> = parse(text) { item ->
        SavedPc(
            name = item.getString("name"),
            host = item.getString("host"),
            code = item.optString("code"),
            mac = item.optString("mac").ifBlank { null },
            lastSeen = item.optLong("seen")
        )
    }

    fun linksToText(list: List<QuickLink>): String = JSONArray().apply {
        for (link in list) put(JSONObject().put("name", link.name).put("target", link.target))
    }.toString()

    fun linksFromText(text: String?): List<QuickLink> = parse(text) { QuickLink(it.getString("name"), it.getString("target")) }

    private fun <T> parse(text: String?, read: (JSONObject) -> T): List<T> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            List(array.length()) { read(array.getJSONObject(it)) }
        } catch (e: JSONException) {
            emptyList()
        }
    }
}
