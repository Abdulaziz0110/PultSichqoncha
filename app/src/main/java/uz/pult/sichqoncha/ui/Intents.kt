package uz.pult.sichqoncha.ui

import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

/** Starts an activity; returns false when no app can handle it or it is not allowed. */
fun startActivitySafely(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    Log.w("Intents", "No activity for $intent")
    false
} catch (e: SecurityException) {
    Log.w("Intents", "Not allowed to start $intent")
    false
}

object SystemScreens {
    fun bluetooth(context: Context) {
        startActivitySafely(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    fun wifi(context: Context) {
        startActivitySafely(context, Intent(Settings.ACTION_WIFI_SETTINGS))
    }

    /** Hotspot and USB tethering settings (exact screen differs between phone makers). */
    fun tethering(context: Context) {
        val tether = Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
        if (startActivitySafely(context, tether)) return
        if (startActivitySafely(context, Intent(Settings.ACTION_WIRELESS_SETTINGS))) return
        startActivitySafely(context, Intent(Settings.ACTION_SETTINGS))
    }

    fun enableBluetoothIntent(): Intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)

    fun discoverableIntent(seconds: Int): Intent =
        Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, seconds)
}
