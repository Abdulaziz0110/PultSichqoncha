package uz.pult.sichqoncha.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.PowerAction
import uz.pult.sichqoncha.AppContainer
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.outside.OutsideKey

/** Keeps the connection alive while the screen is off, and does what the keys outside the app ask for. */
class PultService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container: AppContainer get() = (application as PultApp).container
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = container.hub
        if (intent?.action == ACTION_STOP) {
            hub.stopAll()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!toFront(hub.state.value)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (watch == null) watch = scope.launch {
            hub.state.collect { state ->
                try {
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(state))
                } catch (e: SecurityException) {
                    Log.w(TAG, "notify denied", e)
                }
            }
        }
        val key = intent?.action?.removePrefix(ACTION_KEY)
        OutsideKey.entries.firstOrNull { it.name == key }?.let { scope.launch { press(it) } }
        return START_NOT_STICKY
    }

    private fun toFront(state: LinkState): Boolean {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(state), type)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "startForeground failed", e)
            false
        }
    }

    /** Connects the device used last if nothing is connected, then presses [key]. */
    private suspend fun press(key: OutsideKey) {
        val hub = container.hub
        if (!hub.state.value.connected) {
            val last = container.settings.devices.value.firstOrNull()
            if (last != null) {
                hub.use(last)
                withTimeoutOrNull(CONNECT_MS) { hub.state.first { it.connected } }
            }
            if (!hub.state.value.connected) {
                hub.disconnect()
                hub.stopIfUnused()
                if (!hub.state.value.busy) stopSelf()
                return
            }
        }
        when (key) {
            OutsideKey.OFF -> hub.power(PowerAction.LOCK)
            OutsideKey.MUTE -> hub.send()?.sendConsumer(ConsumerKeys.MUTE)
            OutsideKey.DOWN -> hub.send()?.sendConsumer(ConsumerKeys.VOLUME_DOWN)
            OutsideKey.UP -> hub.send()?.sendConsumer(ConsumerKeys.VOLUME_UP)
            OutsideKey.PLAY -> hub.send()?.sendConsumer(ConsumerKeys.PLAY_PAUSE)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(state: LinkState): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(getColor(R.color.strip))
            .setContentTitle(words(state))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(OutsideKey.openApp(this))
            .addAction(0, getString(R.string.notif_stop), stopIntent())
        if (state.connected) builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setSubText(words(state))
            .setCustomContentView(OutsideKey.notification(this))
            .setCustomBigContentView(OutsideKey.notification(this))
        return builder.build()
    }

    private fun words(state: LinkState): String = when {
        state.connected -> getString(R.string.notif_connected, state.name ?: getString(R.string.unknown_computer))
        state.sharing -> getString(R.string.notif_sharing)
        else -> getString(R.string.notif_waiting)
    }

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 2, Intent(this, PultService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    companion object {
        /** Followed by the name of an [OutsideKey]. */
        const val ACTION_KEY = "uz.pult.sichqoncha.KEY_"
        private const val ACTION_STOP = "uz.pult.sichqoncha.STOP"
        private const val TAG = "PultService"
        private const val CHANNEL_ID = "pult_link"
        private const val NOTIFICATION_ID = 7
        private const val CONNECT_MS = 12_000L
    }
}
