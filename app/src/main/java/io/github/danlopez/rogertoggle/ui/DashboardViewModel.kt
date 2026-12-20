package io.github.danlopez.rogertoggle.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.danlopez.rogertoggle.ble.RogerBleClient
import io.github.danlopez.rogertoggle.ble.RogerCommand
import io.github.danlopez.rogertoggle.ble.RogerState
import io.github.danlopez.rogertoggle.service.RogerConnectionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val client = RogerBleClient.getInstance(application)

    val state: StateFlow<RogerState> = client.state
    val log: StateFlow<List<String>> = client.log
    val keepConnected: StateFlow<Boolean> = client.keepConnected
    val pointingOnConnect: StateFlow<Boolean> = client.pointingOnConnect

    private val _hasPermissions = MutableStateFlow(client.hasPermissions())
    val hasPermissions: StateFlow<Boolean> = _hasPermissions.asStateFlow()

    /** Call when permissions may have changed; resumes the connection if it is wanted. */
    fun refreshPermissions() {
        _hasPermissions.value = client.hasPermissions()
        if (_hasPermissions.value && client.keepConnected.value) {
            RogerConnectionService.startIfWanted(getApplication())
            client.connect()
        }
    }

    fun connect() {
        client.setKeepConnected(true)
        RogerConnectionService.startIfWanted(getApplication())
        client.connect()
    }

    fun disconnect() {
        client.setKeepConnected(false)
        RogerConnectionService.stop(getApplication())
        client.disconnect()
    }

    fun send(command: RogerCommand) = client.send(command)

    fun setPointingOnConnect(enabled: Boolean) = client.setPointingOnConnect(enabled)
}
