package uz.pult.sichqoncha.outside

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.R

/** Five keys on the home screen for the device used last. */
class PultWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    companion object {
        /** The name of the device changed. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, PultWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        fun canPin(context: Context): Boolean = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        fun pin(context: Context) {
            AppWidgetManager.getInstance(context)?.requestPinAppWidget(ComponentName(context, PultWidget::class.java), null, null)
        }

        internal fun views(context: Context): RemoteViews {
            val device = (context.applicationContext as PultApp).container.settings.devices.value.firstOrNull()
            val views = RemoteViews(context.packageName, R.layout.widget_keys)
            views.setTextViewText(R.id.device, device?.name ?: context.getString(R.string.strip_nothing))
            views.setOnClickPendingIntent(R.id.widget, OutsideKey.openApp(context))
            val tv = device?.kind?.isTv == true
            views.setImageViewResource(R.id.key_off, if (tv) R.drawable.ic_power else R.drawable.ic_lock)
            views.setContentDescription(R.id.key_off, context.getString(if (tv) R.string.tv_power else R.string.power_lock))
            // Without a device every touch opens the app, where one can be added.
            if (device != null) OutsideKey.bind(context, views, OutsideKey.entries)
            return views
        }
    }
}
