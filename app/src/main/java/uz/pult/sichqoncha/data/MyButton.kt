package uz.pult.sichqoncha.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import uz.pult.engine.PowerAction

/** One thing a button of the user does. */
sealed interface Step {
    /** A key or a combination of keys. */
    data class Press(val modifiers: Int, val usage: Int) : Step

    /** Volume, play and other media keys. */
    data class Media(val usage: Int) : Step

    /** A site or a program. */
    data class Open(val target: String) : Step
    data class Type(val text: String) : Step
    data class Wait(val seconds: Int) : Step
    data class Volume(val level: Int) : Step
    data class Power(val action: PowerAction) : Step
}

/** A button the user made: several steps with one touch. */
data class MyButton(val id: String, val name: String, val icon: Int, val steps: List<Step>) {
    companion object {
        const val MAX_STEPS = 20
        const val MAX_WAIT = 30
        const val MAX_TEXT = 500
    }
}

internal object MyButtonText {
    fun write(list: List<MyButton>): String = JSONArray().apply {
        for (b in list) {
            val steps = JSONArray()
            for (s in b.steps) {
                steps.put(
                    when (s) {
                        is Step.Press -> JSONObject().put("t", "key").put("m", s.modifiers).put("u", s.usage)
                        is Step.Media -> JSONObject().put("t", "media").put("u", s.usage)
                        is Step.Open -> JSONObject().put("t", "open").put("v", s.target)
                        is Step.Type -> JSONObject().put("t", "text").put("v", s.text)
                        is Step.Wait -> JSONObject().put("t", "wait").put("n", s.seconds)
                        is Step.Volume -> JSONObject().put("t", "volume").put("n", s.level)
                        is Step.Power -> JSONObject().put("t", "power").put("v", s.action.name)
                    }
                )
            }
            put(JSONObject().put("id", b.id).put("name", b.name).put("icon", b.icon).put("steps", steps))
        }
    }.toString()

    fun read(text: String?): List<MyButton> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            List(array.length()) { array.getJSONObject(it) }.map { b ->
                val steps = b.getJSONArray("steps")
                MyButton(
                    b.getString("id"), b.getString("name"), b.optInt("icon"),
                    List(steps.length()) { steps.getJSONObject(it) }.mapNotNull { step(it) }.take(MyButton.MAX_STEPS)
                )
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    private fun step(s: JSONObject): Step? = when (s.optString("t")) {
        "key" -> Step.Press(s.optInt("m") and 0x0F, s.optInt("u") and 0xFF)
        "media" -> Step.Media(s.optInt("u"))
        "open" -> Step.Open(s.optString("v"))
        "text" -> Step.Type(s.optString("v").take(MyButton.MAX_TEXT))
        "wait" -> Step.Wait(s.optInt("n").coerceIn(1, MyButton.MAX_WAIT))
        "volume" -> Step.Volume(s.optInt("n").coerceIn(0, 100))
        "power" -> PowerAction.entries.firstOrNull { it.name == s.optString("v") }?.let { Step.Power(it) }
        else -> null
    }
}

/** A site or program the user added to the list of programs. */
data class QuickLink(val name: String, val target: String)

internal object QuickLinkText {
    fun write(list: List<QuickLink>): String = JSONArray().apply {
        for (link in list) put(JSONObject().put("name", link.name).put("target", link.target))
    }.toString()

    fun read(text: String?): List<QuickLink> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(text)
            List(array.length()) { array.getJSONObject(it).let { item -> QuickLink(item.getString("name"), item.getString("target")) } }
        } catch (e: JSONException) {
            emptyList()
        }
    }
}
