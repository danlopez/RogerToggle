package io.github.danlopez.rogertoggle.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import io.github.danlopez.rogertoggle.MainActivity
import io.github.danlopez.rogertoggle.R
import io.github.danlopez.rogertoggle.ble.Link
import io.github.danlopez.rogertoggle.ble.RogerBleClient
import io.github.danlopez.rogertoggle.ble.RogerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the app process, and with it the BLE link to
 * the Roger, alive while the app is in the background. The link itself is
 * owned by [RogerBleClient]; this service only keeps it running and shows its
 * state in the notification.
 */
class RogerConnectionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val client = RogerBleClient.getInstance(this)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Roger connection", NotificationManager.IMPORTANCE_LOW)
        )
        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(client.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } catch (e: Exception) {
            // Missing Bluetooth permission, or started from the background when not allowed.
            Log.w(TAG, "Could not enter the foreground: ${e.message}")
            stopSelf()
            return
        }
        scope.launch {
            client.state.collect { manager.notify(NOTIFICATION_ID, buildNotification(it)) }
        }
        client.connect()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(state: RogerState): Notification {
        val status = state.status
        val title = when {
            state.link == Link.READY && status != null ->
                if (status.micMuted) "Roger: ${status.modeLabel}, muted" else "Roger: ${status.modeLabel}"
            state.link == Link.DISCONNECTED -> "Roger disconnected"
            else -> "Waiting for Roger"
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roger)
            .setContentTitle(title)
            .setContentText(state.error ?: "Tap to open RogerToggle")
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "RogerConnectionService"
        private const val CHANNEL_ID = "roger_connection"
        private const val NOTIFICATION_ID = 1

        /** Starts the service if the user wants the link kept alive. Returns false if it could not start. */
        fun startIfWanted(context: Context): Boolean {
            val client = RogerBleClient.getInstance(context)
            if (!client.keepConnected.value || !client.hasPermissions()) return false
            return try {
                context.startForegroundService(Intent(context, RogerConnectionService::class.java))
                true
            } catch (e: Exception) {
                Log.w(TAG, "Could not start: ${e.message}")
                false
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RogerConnectionService::class.java))
        }
    }
}
