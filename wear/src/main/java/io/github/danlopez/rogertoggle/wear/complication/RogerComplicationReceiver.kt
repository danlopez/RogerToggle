package io.github.danlopez.rogertoggle.wear.complication

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.danlopez.rogertoggle.wear.data.PhoneCommands

/** Handles complication taps: one action flips the mode, the other flips mute. */
class RogerComplicationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val path = when (intent.action) {
            ACTION_TOGGLE_MODE -> PhoneCommands.TOGGLE_MODE
            ACTION_TOGGLE_MUTE -> PhoneCommands.TOGGLE_MUTE
            else -> return
        }
        val pendingResult = goAsync()
        PhoneCommands.sendAsync(context, path) { pendingResult.finish() }
    }

    companion object {
        const val ACTION_TOGGLE_MODE = "io.github.danlopez.rogertoggle.ACTION_TOGGLE_MODE"
        const val ACTION_TOGGLE_MUTE = "io.github.danlopez.rogertoggle.ACTION_TOGGLE_MUTE"

        fun tapAction(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, RogerComplicationReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
