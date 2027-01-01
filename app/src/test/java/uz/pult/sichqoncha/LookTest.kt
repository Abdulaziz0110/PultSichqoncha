package uz.pult.sichqoncha

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uz.pult.sichqoncha.ui.look.DarkLook
import uz.pult.sichqoncha.ui.look.LightLook
import uz.pult.sichqoncha.ui.look.Look

@RunWith(AndroidJUnit4::class)
class LookTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (x + 0.05f) / (y + 0.05f)
    }

    @Test
    fun wordsCanBeReadOnEveryColour() {
        for (l in listOf(LightLook, DarkLook)) {
            val pairs = mapOf(
                "strip" to (l.onStrip to l.strip), "socket" to (l.onStrip to l.stripDeep), "body" to (l.ink to l.body), "body muted" to (l.muted to l.body),
                "key" to (l.ink to l.key), "key muted" to (l.muted to l.key), "plate key" to (l.ink to l.plateKey), "mat" to (l.onMat to l.mat), "mat muted" to (l.onMatMuted to l.mat),
                "good" to (l.onGood to l.good), "good word" to (l.good to l.key), "bad" to (l.onBad to l.bad), "bad word" to (l.bad to l.key), "bad word on body" to (l.bad to l.body), "soft" to (l.onBadSoft to l.badSoft)
            )
            for ((name, pair) in pairs) assertTrue("${if (l.dark) "qorong'i" else "yorug'"} $name: ${contrast(pair.first, pair.second)}", contrast(pair.first, pair.second) >= 4.5f)
        }
        assertTrue(contrast(Color.White, Color(0xFFC62828)) >= 4.5f)
    }

    /** The widget and the notification use the colours of the app. */
    @Test
    fun coloursOfResourcesAreTheSame() {
        fun check(c: Context, l: Look) {
            for ((id, color) in mapOf(
                R.color.strip to l.strip, R.color.on_strip to l.onStrip, R.color.strip_edge to l.stripEdge, R.color.body to l.body, R.color.ink to l.ink, R.color.plate_key to l.plateKey,
                R.color.plate_key_edge to l.plateKeyEdge, R.color.mat to l.mat, R.color.mat_dot to l.matDot, R.color.mat_edge to l.matEdge, R.color.on_mat to l.onMat
            )) assertEquals(c.resources.getResourceEntryName(id), Integer.toHexString(color.toArgb()), Integer.toHexString(c.getColor(id)))
        }
        check(context, LightLook)
        val night = Configuration(context.resources.configuration).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES }
        check(context.createConfigurationContext(night), DarkLook)
    }

    /** Texts without unusual apostrophes (the font has no letter for them) and without forgotten ones. */
    @Test
    fun textsAreClean() {
        val xml = File("src/main/res/values/strings.xml").readText()
        assertTrue(listOf('ʻ', 'ʼ', '‘', '’', '`').none { it in xml })
        val code = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() } + File("src/main/AndroidManifest.xml").readText() +
            File("src/main/res").walk().filter { it.extension == "xml" && it.parentFile?.name != "values" }.joinToString("\n") { it.readText() }
        val names = Regex("<string name=\"([a-z0-9_]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        val unused = names.filter { !Regex("(R\\.string\\.|@string/)$it\\b").containsMatchIn(code) }
        assertEquals("ishlatilmagan matnlar", emptyList<String>(), unused)
        val icons = File("src/main/res/drawable").listFiles().orEmpty().map { it.nameWithoutExtension }
        assertEquals("ishlatilmagan rasmlar", emptyList<String>(), icons.filter { !Regex("(R\\.drawable\\.|@drawable/)$it\\b").containsMatchIn(code) })
    }
}
