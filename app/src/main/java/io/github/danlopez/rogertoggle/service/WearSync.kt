package io.github.danlopez.rogertoggle.service

import android.content.Context
import android.util.Log
import io.github.danlopez.rogertoggle.ble.RogerState
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/**
 * Publishes the Roger's state to the watch as a Data Layer item. Unlike a
 * message, a data item is stored and synced, so the watch gets the latest
 * state even if it was out of reach when it changed.
 */
object WearSync {
    private const val TAG = "WearSync"

    const val PATH_STATE = "/roger/state"
    const val KEY_LINK = "link"
    const val KEY_MODE = "mode"
    const val KEY_TARGET = "target"
    const val KEY_MUTED = "muted"

    fun publish(context: Context, state: RogerState) {
        try {
            val request = PutDataMapRequest.create(PATH_STATE).apply {
                dataMap.putString(KEY_LINK, state.link.name)
                dataMap.putString(KEY_MODE, state.status?.modeLabel ?: "")
                dataMap.putString(KEY_TARGET, state.status?.target?.name ?: "")
                dataMap.putBoolean(KEY_MUTED, state.status?.micMuted ?: false)
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(request)
                .addOnFailureListener { Log.w(TAG, "State not synced to watch: ${it.message}") }
        } catch (e: Exception) {
            Log.w(TAG, "State not synced to watch: ${e.message}")
        }
    }
}
