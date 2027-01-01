package uz.pult.sichqoncha.update

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import uz.pult.sichqoncha.BuildConfig

/** Keeps the last failure so that the user can copy and send it. Codes, addresses and typed text never get into it. */
class Problems(context: Context) {
    private val file = File(context.filesDir, "problem.txt")

    fun watchCrashes() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(error)
            system?.uncaughtException(thread, error)
        }
    }

    fun record(error: Throwable) {
        try {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            file.writeText("$time  ${BuildConfig.VERSION_NAME}\n" + error.stackTraceToString().lineSequence().take(MAX_LINES).joinToString("\n"))
        } catch (e: IOException) {
            // Nothing more can be done while the app is ending.
        }
    }

    /** [parts]: what the other parts of the app say about themselves. */
    fun report(parts: List<String>): String {
        val last = try {
            if (file.isFile) file.readText() else ""
        } catch (e: IOException) {
            ""
        }
        val head = "Pult Sichqoncha ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
        return (listOf(head) + parts + last.ifEmpty { "Xato yozilmagan" }).joinToString("\n")
    }

    private companion object {
        const val MAX_LINES = 40
    }
}
