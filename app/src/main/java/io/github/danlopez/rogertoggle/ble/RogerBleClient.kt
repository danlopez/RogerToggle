package io.github.danlopez.rogertoggle.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.danlopez.rogertoggle.ble.RogerProtocol.RogerStatus
import io.github.danlopez.rogertoggle.ble.RogerProtocol.Target
import io.github.danlopez.rogertoggle.service.WearSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class Link { DISCONNECTED, CONNECTING, READY }

/**
 * What the app knows about the Roger. [status] is only ever what the device
 * itself reported, and is null whenever the link is not [Link.READY].
 */
data class RogerState(
    val link: Link = Link.DISCONNECTED,
    val status: RogerStatus? = null,
    val deviceName: String? = null,
    val error: String? = null
)

/** A user action, resolved against the device's reported status when it runs. */
sealed interface RogerCommand {
    data class SetMode(val target: Target) : RogerCommand
    data object ToggleMode : RogerCommand
    data class SetMuted(val muted: Boolean) : RogerCommand
    data object ToggleMute : RogerCommand
}

/**
 * Owns the GATT connection to the Roger.
 *
 * All Bluetooth work runs on one handler thread. GATT operations go through a
 * queue so only one is in flight at a time, which Android requires. While
 * [keepConnected] is set the client reconnects by itself whenever the link
 * drops, and commands issued while it is reconnecting are held and sent once
 * the link is ready.
 */
@SuppressLint("MissingPermission")
class RogerBleClient private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val thread = HandlerThread("roger-ble").apply { start() }
    private val handler = Handler(thread.looper)

    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _state = MutableStateFlow(RogerState())
    val state: StateFlow<RogerState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    /** Recent protocol traffic, newest last, for the dashboard. */
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _keepConnected = MutableStateFlow(prefs.getBoolean(KEY_KEEP_CONNECTED, true))
    val keepConnected: StateFlow<Boolean> = _keepConnected.asStateFlow()

    private val _pointingOnConnect = MutableStateFlow(prefs.getBoolean(KEY_POINTING_ON_CONNECT, true))
    val pointingOnConnect: StateFlow<Boolean> = _pointingOnConnect.asStateFlow()

    // Everything below is touched only on the handler thread.
    private var gatt: BluetoothGatt? = null
    private var extendedLayout = false
    private var scanning = false
    private val ops = ArrayDeque<Op>()
    private var currentOp: Op? = null
    private val pending = ArrayDeque<PendingCommand>()

    private sealed interface Op {
        data class Read(val service: UUID, val characteristic: UUID) : Op
        data class EnableNotify(val service: UUID, val characteristic: UUID) : Op
        data class Write(val bytes: ByteArray) : Op
        data object MarkReady : Op
    }

    private class PendingCommand(val command: RogerCommand, val expiresAt: Long)

    init {
        // Mirror every state change to the watch.
        CoroutineScope(Dispatchers.Default).launch {
            state.collect { WearSync.publish(appContext, it) }
        }
        ContextCompat.registerReceiver(
            appContext,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    handler.post {
                        when (btState) {
                            BluetoothAdapter.STATE_ON -> if (_keepConnected.value) open(direct = true)
                            BluetoothAdapter.STATE_OFF -> {
                                teardown()
                                publish(Link.DISCONNECTED, error = "Bluetooth is off")
                            }
                        }
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED

    fun setKeepConnected(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_CONNECTED, enabled).apply()
        _keepConnected.value = enabled
    }

    fun setPointingOnConnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_POINTING_ON_CONNECT, enabled).apply()
        _pointingOnConnect.value = enabled
    }

    /** Connects if not already connected or connecting. Safe to call repeatedly. */
    fun connect() {
        handler.post { if (gatt == null && !scanning) open(direct = true) }
    }

    /** Drops the link and stops reconnecting until [connect] is called again. */
    fun disconnect() {
        handler.post {
            teardown()
            pending.clear()
            publish(Link.DISCONNECTED)
        }
    }

    /**
     * Runs [command] now if the link is ready; otherwise starts connecting and
     * holds it for up to [COMMAND_HOLD_MS].
     */
    fun send(command: RogerCommand) {
        handler.post {
            if (_state.value.link == Link.READY) {
                execute(command)
            } else {
                pending.addLast(PendingCommand(command, SystemClock.elapsedRealtime() + COMMAND_HOLD_MS))
                if (gatt == null && !scanning) open(direct = true)
            }
        }
    }

    // ---- Connection lifecycle ----

    private fun open(direct: Boolean) {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(reopen)
        if (!hasPermissions()) {
            publish(Link.DISCONNECTED, error = "Bluetooth permission needed")
            return
        }
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled) {
            publish(Link.DISCONNECTED, error = "Bluetooth is off")
            return
        }
        closeGatt()
        val device = knownDevice(adapter)
        if (device == null) {
            startScan(adapter)
            return
        }
        val name = runCatching { device.name }.getOrNull() ?: "Roger On"
        log("Connecting to $name (${if (direct) "direct" else "background"})")
        publish(Link.CONNECTING, deviceName = name)
        // A direct connect is fast but gives up after a while; a background
        // (autoConnect) one waits for as long as it takes the Roger to appear.
        gatt = device.connectGatt(
            appContext, !direct, gattCallback,
            BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler
        )
        if (direct) handler.postDelayed(connectTimeout, DIRECT_CONNECT_TIMEOUT_MS)
    }

    private val connectTimeout = Runnable {
        if (_state.value.link == Link.READY) return@Runnable
        if (_keepConnected.value) {
            log("Direct connect timed out; waiting in the background")
            open(direct = false)
        } else {
            log("Direct connect timed out")
            teardown()
            publish(Link.DISCONNECTED, error = "Roger not reachable. Is it switched on?")
        }
    }

    private val reopen = Runnable { if (_keepConnected.value) open(direct = false) }

    private fun knownDevice(adapter: BluetoothAdapter): BluetoothDevice? {
        prefs.getString(KEY_DEVICE_ADDRESS, null)?.let { saved ->
            if (BluetoothAdapter.checkBluetoothAddress(saved)) return adapter.getRemoteDevice(saved)
        }
        return adapter.bondedDevices?.firstOrNull { device ->
            runCatching { device.name }.getOrNull()
                ?.contains(RogerProtocol.DEVICE_NAME_PREFIX, ignoreCase = true) == true
        }
    }

    private fun startScan(adapter: BluetoothAdapter) {
        val scanner = adapter.bluetoothLeScanner ?: run {
            publish(Link.DISCONNECTED, error = "BLE scanner unavailable")
            return
        }
        log("No known Roger; scanning")
        scanning = true
        publish(Link.CONNECTING)
        val filters = listOf(
            ScanFilter.Builder().setServiceUuid(ParcelUuid(RogerProtocol.SERVICE_UUID)).build()
        )
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, scanCallback)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
    }

    private fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private val scanTimeout = Runnable {
        stopScan()
        log("Scan found no Roger")
        publish(Link.DISCONNECTED, error = "No Roger found. Is it switched on and paired in myRogerMic?")
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handler.post {
                if (!scanning) return@post
                stopScan()
                prefs.edit().putString(KEY_DEVICE_ADDRESS, result.device.address).apply()
                open(direct = true)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post {
                scanning = false
                handler.removeCallbacks(scanTimeout)
                publish(Link.DISCONNECTED, error = "Scan failed ($errorCode)")
            }
        }
    }

    private fun closeGatt() {
        handler.removeCallbacks(opTimeout)
        ops.clear()
        currentOp = null
        gatt?.let { g ->
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
        gatt = null
    }

    private fun teardown() {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(reopen)
        stopScan()
        closeGatt()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                handler.removeCallbacks(connectTimeout)
                log("Connected; discovering services")
                if (!g.discoverServices()) linkLost("service discovery did not start")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                linkLost("disconnected (status $status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS || g.getService(RogerProtocol.SERVICE_UUID) == null) {
                // Not a Roger, or a broken link: forget it so the next attempt can look again.
                prefs.edit().remove(KEY_DEVICE_ADDRESS).apply()
                linkLost("Roger service not found (status $status)")
                return
            }
            prefs.edit().putString(KEY_DEVICE_ADDRESS, g.device.address).apply()
            enqueue(Op.Read(RogerProtocol.DEVICE_INFO_SERVICE_UUID, RogerProtocol.MODEL_NUMBER_UUID))
            enqueue(Op.EnableNotify(RogerProtocol.SERVICE_UUID, RogerProtocol.STATE_CHARACTERISTIC_UUID))
            enqueue(Op.Read(RogerProtocol.SERVICE_UUID, RogerProtocol.STATE_CHARACTERISTIC_UUID))
            enqueue(Op.MarkReady)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g === gatt && currentOp is Op.EnableNotify) opDone()
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int
        ) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) onValue(characteristic.uuid, value)
            if (currentOp is Op.Read) opDone()
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray
        ) {
            if (g === gatt) onValue(characteristic.uuid, value)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int
        ) {
            if (g === gatt && currentOp is Op.Write) opDone()
        }
    }

    private fun linkLost(reason: String) {
        log("Link lost: $reason")
        closeGatt()
        handler.removeCallbacks(connectTimeout)
        if (_keepConnected.value) {
            publish(Link.CONNECTING, deviceName = _state.value.deviceName)
            handler.removeCallbacks(reopen)
            handler.postDelayed(reopen, REOPEN_DELAY_MS)
        } else {
            publish(Link.DISCONNECTED)
        }
    }

    // ---- Incoming data ----

    private fun onValue(characteristic: UUID, value: ByteArray) {
        when (characteristic) {
            RogerProtocol.MODEL_NUMBER_UUID -> {
                val model = String(value, Charsets.UTF_8).trim { it <= ' ' }
                extendedLayout = model == RogerProtocol.MODEL_ROGER_ON_4
                log("Model $model")
            }
            RogerProtocol.STATE_CHARACTERISTIC_UUID -> {
                val status = RogerProtocol.parseStatus(value, extendedLayout)
                if (status == null) {
                    log("RX ${RogerProtocol.toHex(value)}  (not understood)")
                    return
                }
                log("RX ${status.rawHex}  ${status.modeLabel}${if (status.micMuted) ", muted" else ""}")
                _state.update { it.copy(status = status) }
            }
        }
    }

    // ---- Commands ----

    private fun execute(command: RogerCommand) {
        val status = _state.value.status
        when (command) {
            is RogerCommand.SetMode -> switchTo(command.target, status)
            RogerCommand.ToggleMode ->
                switchTo(if (status?.target == Target.POINTING) Target.AUTOMATIC else Target.POINTING, status)
            is RogerCommand.SetMuted -> enqueue(Op.Write(RogerProtocol.muteMic(command.muted)))
            RogerCommand.ToggleMute -> enqueue(Op.Write(RogerProtocol.muteMic(status?.micMuted != true)))
        }
        // Read back so the displayed state is confirmed by the device even if
        // a notification is missed.
        enqueue(Op.Read(RogerProtocol.SERVICE_UUID, RogerProtocol.STATE_CHARACTERISTIC_UUID))
    }

    private fun switchTo(target: Target, status: RogerStatus?) {
        enqueue(Op.Write(RogerProtocol.switchTo(target, status)))
        // The official app unmutes on every mode switch; do the same.
        enqueue(Op.Write(RogerProtocol.muteMic(false)))
    }

    private fun onReady() {
        val name = gatt?.device?.let { runCatching { it.name }.getOrNull() } ?: _state.value.deviceName
        publish(Link.READY, deviceName = name)
        val now = SystemClock.elapsedRealtime()
        val waiting = pending.filter { it.expiresAt > now }
        pending.clear()
        if (waiting.isEmpty()) {
            if (_pointingOnConnect.value && _state.value.status?.target != Target.POINTING) {
                execute(RogerCommand.SetMode(Target.POINTING))
            }
        } else {
            waiting.forEach { execute(it.command) }
        }
    }

    // ---- GATT operation queue ----

    private fun enqueue(op: Op) {
        ops.addLast(op)
        pump()
    }

    private fun pump() {
        if (currentOp != null) return
        val g = gatt ?: return
        val op = ops.removeFirstOrNull() ?: return
        currentOp = op
        val started = when (op) {
            is Op.Read -> g.getService(op.service)?.getCharacteristic(op.characteristic)
                ?.let { g.readCharacteristic(it) } ?: false
            is Op.EnableNotify -> enableNotify(g, op)
            is Op.Write -> write(g, op.bytes)
            Op.MarkReady -> {
                onReady()
                false
            }
        }
        if (started) {
            handler.postDelayed(opTimeout, OP_TIMEOUT_MS)
        } else {
            if (op !is Op.MarkReady) log("Skipped $op")
            opDone()
        }
    }

    private fun opDone() {
        handler.removeCallbacks(opTimeout)
        currentOp = null
        pump()
    }

    private val opTimeout = Runnable {
        log("Timed out: $currentOp")
        opDone()
    }

    private fun enableNotify(g: BluetoothGatt, op: Op.EnableNotify): Boolean {
        val characteristic = g.getService(op.service)?.getCharacteristic(op.characteristic) ?: return false
        if (!g.setCharacteristicNotification(characteristic, true)) return false
        val descriptor = characteristic.getDescriptor(CCCD_UUID) ?: return false
        return g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
            BluetoothStatusCodes.SUCCESS
    }

    private fun write(g: BluetoothGatt, bytes: ByteArray): Boolean {
        val characteristic = g.getService(RogerProtocol.SERVICE_UUID)
            ?.getCharacteristic(RogerProtocol.COMMAND_CHARACTERISTIC_UUID) ?: return false
        log("TX ${RogerProtocol.toHex(bytes)}")
        return g.writeCharacteristic(
            characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        ) == BluetoothStatusCodes.SUCCESS
    }

    // ---- State and logging ----

    private fun publish(link: Link, deviceName: String? = null, error: String? = null) {
        _state.update {
            it.copy(
                link = link,
                status = if (link == Link.READY) it.status else null,
                deviceName = deviceName,
                error = error
            )
        }
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        val line = "${timeFormat.format(Date())}  $message"
        _log.update { (it + line).takeLast(LOG_LINES) }
    }

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    companion object {
        private const val TAG = "RogerBleClient"
        private const val PREFS = "roger"
        private const val KEY_KEEP_CONNECTED = "keep_connected"
        private const val KEY_POINTING_ON_CONNECT = "pointing_on_connect"
        private const val KEY_DEVICE_ADDRESS = "device_address"

        private const val DIRECT_CONNECT_TIMEOUT_MS = 10_000L
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val REOPEN_DELAY_MS = 500L
        private const val OP_TIMEOUT_MS = 3_000L
        private const val COMMAND_HOLD_MS = 12_000L
        private const val LOG_LINES = 80

        private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        @Volatile
        private var instance: RogerBleClient? = null

        fun getInstance(context: Context): RogerBleClient =
            instance ?: synchronized(this) {
                instance ?: RogerBleClient(context).also { instance = it }
            }
    }
}
