package io.github.danlopez.rogertoggle.wear.data

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import io.github.danlopez.rogertoggle.wear.complication.RogerComplicationService
import io.github.danlopez.rogertoggle.wear.complication.RogerMuteComplicationService
import io.github.danlopez.rogertoggle.wear.tile.RogerTileService
import com.google.android.gms.wearable.DataMap

/** What the watch last heard about the Roger, as reported by the phone. */
data class WearState(
    /** READY, CONNECTING or DISCONNECTED: the phone's link to the Roger. */
    val link: String = LINK_DISCONNECTED,
    /** Display name of the mode, e.g. "Pointing" or "Automatic". Empty if unknown. */
    val mode: String = "",
    /** POINTING, AUTOMATIC, or empty for any other mode. */
    val target: String = "",
    val muted: Boolean = false,
    /** False after a command could not be delivered to the phone. */
    val phoneReachable: Boolean = true
) {
    val ready: Boolean get() = phoneReachable && link == LINK_READY

    /** One line for the tile and app header. */
    val headline: String
        get() = when {
            !phoneReachable -> "No phone"
            link == LINK_READY -> mode.ifEmpty { "Connected" }
            link == LINK_CONNECTING -> "Waiting for Roger"
            else -> "Roger off"
        }

    /** The mode in at most five characters, for the mode complication. */
    val shortLabel: String
        get() = when {
            !phoneReachable -> "PHONE"
            link != LINK_READY -> "OFF"
            target == TARGET_POINTING -> "POINT"
            target == TARGET_AUTOMATIC -> "AUTO"
            else -> mode.take(5).uppercase().ifEmpty { "ON" }
        }

    /** The mute state in at most five characters, for the mute complication. */
    val muteLabel: String
        get() = when {
            !phoneReachable -> "PHONE"
            link != LINK_READY -> "OFF"
            muted -> "MUTED"
            else -> "LIVE"
        }

    companion object {
        const val LINK_READY = "READY"
        const val LINK_CONNECTING = "CONNECTING"
        const val LINK_DISCONNECTED = "DISCONNECTED"
        const val TARGET_POINTING = "POINTING"
        const val TARGET_AUTOMATIC = "AUTOMATIC"
    }
}

object WearStateManager {

    private const val TAG = "WearStateManager"
    private const val PREFS_NAME = "roger_wear_prefs"
    private const val KEY_LINK = "link"
    private const val KEY_MODE = "mode"
    private const val KEY_TARGET = "target"
    private const val KEY_MUTED = "muted"
    private const val KEY_PHONE_REACHABLE = "phone_reachable"

    const val PATH_STATE = "/roger/state"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): WearState {
        val p = prefs(context)
        return WearState(
            link = p.getString(KEY_LINK, null) ?: WearState.LINK_DISCONNECTED,
            mode = p.getString(KEY_MODE, null) ?: "",
            target = p.getString(KEY_TARGET, null) ?: "",
            muted = p.getBoolean(KEY_MUTED, false),
            phoneReachable = p.getBoolean(KEY_PHONE_REACHABLE, true)
        )
    }

    /**
     * Stores a state item published by the phone. [live] is true when it has
     * just arrived, which also proves the phone is reachable; a copy loaded
     * from the watch's own cache proves nothing.
     */
    fun applyPhoneState(context: Context, data: DataMap, live: Boolean) {
        val editor = prefs(context).edit()
            .putString(KEY_LINK, data.getString(KEY_LINK, WearState.LINK_DISCONNECTED))
            .putString(KEY_MODE, data.getString(KEY_MODE, ""))
            .putString(KEY_TARGET, data.getString(KEY_TARGET, ""))
            .putBoolean(KEY_MUTED, data.getBoolean(KEY_MUTED, false))
        if (live) editor.putBoolean(KEY_PHONE_REACHABLE, true)
        editor.apply()
        refreshSurfaces(context)
    }

    fun setPhoneReachable(context: Context, reachable: Boolean) {
        if (read(context).phoneReachable == reachable) return
        prefs(context).edit().putBoolean(KEY_PHONE_REACHABLE, reachable).apply()
        refreshSurfaces(context)
    }

    /** Asks the system to redraw the complication and the tile. */
    fun refreshSurfaces(context: Context) {
        for (service in listOf(RogerComplicationService::class.java, RogerMuteComplicationService::class.java)) {
            try {
                ComplicationDataSourceUpdateRequester
                    .create(context, ComponentName(context, service))
                    .requestUpdateAll()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update complication: ${e.message}")
            }
        }
        try {
            TileService.getUpdater(context).requestUpdate(RogerTileService::class.java)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update tile: ${e.message}")
        }
    }
}
