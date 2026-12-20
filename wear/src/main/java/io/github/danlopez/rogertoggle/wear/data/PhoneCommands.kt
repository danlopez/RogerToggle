package io.github.danlopez.rogertoggle.wear.data

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Sends commands to the phone app. Used by the complication, the tile and the
 * watch app, so all three behave the same.
 */
object PhoneCommands {

    private const val TAG = "PhoneCommands"
    private const val SEND_TIMEOUT_MS = 5_000L

    const val TOGGLE_MODE = "/roger/toggle"
    const val SET_POINTING = "/roger/set/POINTING"
    const val SET_AUTOMATIC = "/roger/set/AUTOMATIC"
    const val TOGGLE_MUTE = "/roger/mute"

    /** Outlives the tile service and broadcast receivers that start a send. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget [send], for callers that are not coroutines. */
    fun sendAsync(context: Context, path: String, onDone: () -> Unit = {}) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                send(appContext, path)
            } finally {
                onDone()
            }
        }
    }

    /**
     * Delivers [path] to the phone. Vibrates once if it was delivered and
     * twice if not, and records whether the phone could be reached. The
     * resulting Roger state arrives separately, from the phone.
     */
    suspend fun send(context: Context, path: String): Boolean {
        val delivered = try {
            withTimeout(SEND_TIMEOUT_MS) {
                val nodes = Wearable.getNodeClient(context).connectedNodes.await()
                var ok = false
                for (node in nodes) {
                    try {
                        Wearable.getMessageClient(context).sendMessage(node.id, path, ByteArray(0)).await()
                        ok = true
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not send $path to ${node.displayName}: ${e.message}")
                    }
                }
                ok
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not send $path: ${e.message}")
            false
        }
        vibrate(context, delivered)
        WearStateManager.setPhoneReachable(context, delivered)
        return delivered
    }

    /** Loads the state the phone last published, for when the watch app or tile starts cold. */
    suspend fun refreshState(context: Context) {
        try {
            val items = Wearable.getDataClient(context).dataItems.await()
            try {
                items.firstOrNull { it.uri.path == WearStateManager.PATH_STATE }?.let {
                    WearStateManager.applyPhoneState(context, DataMapItem.fromDataItem(it).dataMap, live = false)
                }
            } finally {
                items.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not load state: ${e.message}")
        }
    }

    private fun vibrate(context: Context, success: Boolean) {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        val effect = if (success) {
            VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            VibrationEffect.createWaveform(longArrayOf(0, 100, 100, 100), -1)
        }
        vibrator.vibrate(effect)
    }
}
