package uz.pult.sichqoncha.service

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
import kotlinx.coroutines.launch
import uz.pult.sichqoncha.PultApp
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.link.LinkState
import uz.pult.sichqoncha.ui.MainActivity

/** Keeps the connection alive while the screen is off or the app is in the background. */
class PultService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = (application as PultApp).container.hub
        if (intent?.action == ACTION_STOP) {
            hub.stopAll()
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val started = try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(hub.state.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            )
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "startForeground failed", e)
            false
        }
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (watch == null) {
            watch = scope.launch {
                hub.state.collect { state ->
                    val manager = getSystemService(NotificationManager::class.java)
                    try {
                        manager?.notify(NOTIFICATION_ID, buildNotification(state))
                    } catch (e: SecurityException) {
                        Log.w(TAG, "notify denied", e)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: LinkState) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(textFor(state))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openIntent())
        .addAction(0, getString(R.string.notif_stop), stopIntent())
        .build()

    private fun textFor(state: LinkState): String {
        val name = state.name ?: getString(R.string.unknown_computer)
        return when {
            !state.connected && state.sharing -> getString(R.string.notif_sharing)
            !state.connected -> getString(R.string.notif_waiting)
            state.kind == LinkKind.NETWORK -> getString(R.string.notif_connected_net, name)
            state.kind == LinkKind.BLUETOOTH_APP -> getString(R.string.notif_connected_btapp, name)
            else -> getString(R.string.notif_connected_bt, name)
        }
    }

    private fun openIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun stopIntent(): PendingIntent {
        val intent = Intent(this, PultService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(this, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private companion object {
        const val TAG = "PultService"
        const val CHANNEL_ID = "pult_link"
        const val NOTIFICATION_ID = 7
        const val ACTION_STOP = "uz.pult.sichqoncha.STOP"
    }
}
