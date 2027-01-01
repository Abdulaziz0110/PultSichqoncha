package uz.pult.sichqoncha.outside

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.service.PultService
import uz.pult.sichqoncha.ui.MainActivity

/** Keys outside the app: in the notification and on the home screen. */
enum class OutsideKey(val view: Int) {
    OFF(R.id.key_off), MUTE(R.id.key_mute), DOWN(R.id.key_down), UP(R.id.key_up), PLAY(R.id.key_play);

    /** The press goes to the service: it connects first if nothing is connected. */
    fun press(context: Context): PendingIntent = PendingIntent.getForegroundService(
        context, 100 + ordinal, Intent(context, PultService::class.java).setAction(PultService.ACTION_KEY + name), FLAGS
    )

    companion object {
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        fun openApp(context: Context): PendingIntent =
            PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS)

        fun bind(context: Context, views: RemoteViews, keys: List<OutsideKey>) {
            for (key in keys) views.setOnClickPendingIntent(key.view, key.press(context))
        }

        fun notification(context: Context): RemoteViews =
            RemoteViews(context.packageName, R.layout.notif_keys).also { bind(context, it, listOf(MUTE, DOWN, UP, PLAY)) }
    }
}
