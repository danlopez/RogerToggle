package io.github.danlopez.rogertoggle.service

import android.util.Log
import io.github.danlopez.rogertoggle.ble.RogerBleClient
import io.github.danlopez.rogertoggle.ble.RogerCommand
import io.github.danlopez.rogertoggle.ble.RogerProtocol.Target
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Receives commands from the watch and hands them to [RogerBleClient]. The
 * result reaches the watch through [WearSync] once the Roger reports its new
 * state, so nothing is sent back from here.
 */
class RogerWearableListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val path = messageEvent.path
        Log.i(TAG, "Watch command: $path")
        val client = RogerBleClient.getInstance(applicationContext)

        val command: RogerCommand? = when (path) {
            "/roger/set/POINTING" -> RogerCommand.SetMode(Target.POINTING)
            "/roger/set/AUTOMATIC" -> RogerCommand.SetMode(Target.AUTOMATIC)
            "/roger/toggle", "/roger/next" -> RogerCommand.ToggleMode
            "/roger/mute" -> RogerCommand.ToggleMute
            "/roger/mute/on" -> RogerCommand.SetMuted(true)
            "/roger/mute/off" -> RogerCommand.SetMuted(false)
            "/roger/sync" -> null
            else -> {
                Log.w(TAG, "Unknown watch command: $path")
                return
            }
        }

        // Keep the process alive past this callback so the command can finish.
        RogerConnectionService.startIfWanted(applicationContext)
        if (command != null) client.send(command) else WearSync.publish(applicationContext, client.state.value)
    }

    companion object {
        private const val TAG = "RogerWearableService"
    }
}
