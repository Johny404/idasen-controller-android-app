package com.example.idasencontroller.linak

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.idasencontroller.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.math.roundToInt

/**
 * High-level control logic for a LINAK desk (e.g. IDASEN).
 *
 * Kotlin port of the high-level helpers from
 * https://github.com/rhyst/linak-controller (`desk.py`), which is
 * licensed under the MIT License.
 *
 * Mirrors the original behaviour:
 * - [initialise]: read capabilities, fix user id, resolve base height
 * - [wakeup] / [stop]: control commands
 * - [moveTo]: repeatedly write the target height until speed reaches 0
 * - [watchHeightSpeed]: subscribe to height/speed notifications
 */
class LinakDesk(
    private val device: BluetoothDevice,
    private val context: Context,
    /**
     * Explicit base height in mm (floor-referenced lowest desk position).
     * When null it is read from the desk; if the desk does not report a
     * valid base offset, [Constants.DESK_BASE_HEIGHT_MM] is used.
     */
    private val baseHeightMm: Int? = null,
    private val moveCommandPeriodMs: Long = LinakProtocol.DEFAULT_MOVE_COMMAND_PERIOD_MS,
    private val onLog: (String) -> Unit = {},
    private val onHeightSpeed: (Height, Speed) -> Unit = { _, _ -> },
    private val externalScope: CoroutineScope? = null
) {

    private val scope = externalScope ?: CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var gatt: BluetoothGatt? = null

    private var controlCommand: BluetoothGattCharacteristic? = null
    private var referenceInput: BluetoothGattCharacteristic? = null
    private var referenceOutput: BluetoothGattCharacteristic? = null
    private var dpg: BluetoothGattCharacteristic? = null

    /** Resolved base height in mm (floor-referenced lowest desk position). */
    var baseHeight: Int = baseHeightMm ?: Constants.DESK_BASE_HEIGHT_FALLBACK_MM
        private set

    var capabilities: DeskCapabilities? = null
        private set

    private val gattMutex = Mutex()

    // Pending read/write operations, keyed so callbacks can resume them.
    private val pendingReads = mutableMapOf<UUID, kotlinx.coroutines.CompletableDeferred<ByteArray?>>()
    private val pendingWrites = mutableMapOf<UUID, kotlinx.coroutines.CompletableDeferred<Boolean>>()
    private val pendingConnection = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val pendingDiscovery = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val pendingNotifySetup = mutableMapOf<UUID, kotlinx.coroutines.CompletableDeferred<Boolean>>()

    // DPG notification responses, keyed so the read command can await them.
    private val pendingDpgNotify = mutableMapOf<UUID, kotlinx.coroutines.CompletableDeferred<ByteArray?>>()

    private val clientCharacteristicConfigUuid: UUID =
        UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!pendingConnection.isCompleted) pendingConnection.complete(Unit)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pendingConnection.complete(Unit) // unblock waits with a failure check
                pendingDiscovery.complete(Unit)
                failAllPending()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                controlCommand = g.getService(LinakProtocol.SERVICE_CONTROL)
                    ?.getCharacteristic(LinakProtocol.CHAR_CONTROL_COMMAND)
                referenceInput = g.getService(LinakProtocol.SERVICE_REFERENCE_INPUT)
                    ?.getCharacteristic(LinakProtocol.CHAR_REFERENCE_INPUT)
                referenceOutput = g.getService(LinakProtocol.SERVICE_REFERENCE_OUTPUT)
                    ?.getCharacteristic(LinakProtocol.CHAR_REFERENCE_OUTPUT)
                dpg = g.getService(LinakProtocol.SERVICE_DPG)
                    ?.getCharacteristic(LinakProtocol.CHAR_DPG)
                pendingDiscovery.complete(Unit)
            } else {
                failAllPending()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val deferred = pendingReads.remove(characteristic.uuid)
            if (status == BluetoothGatt.GATT_SUCCESS) {
                deferred?.complete(characteristic.value)
            } else {
                deferred?.complete(null)
            }
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            val deferred = pendingReads.remove(characteristic.uuid)
            if (status == BluetoothStatusCodes.SUCCESS) {
                deferred?.complete(value)
            } else {
                deferred?.complete(null)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val deferred = pendingWrites.remove(characteristic.uuid)
            deferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            val deferred = pendingNotifySetup.remove(descriptor.characteristic.uuid)
            deferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            when {
                // DPG responses arrive as notifications (see dpgCommand).
                characteristic.uuid == LinakProtocol.CHAR_DPG -> {
                    pendingDpgNotify.remove(characteristic.uuid)?.complete(value)
                }
                characteristic.uuid == LinakProtocol.CHAR_REFERENCE_OUTPUT && value.size >= 4 -> {
                    val (height, speed) = LinakProtocol.decodeHeightSpeed(value)
                    height.baseHeight = this@LinakDesk.baseHeight
                    onHeightSpeed(height, speed)
                }
            }
        }
    }

    private fun failAllPending() {
        pendingReads.values.forEach { it.complete(null) }
        pendingWrites.values.forEach { it.complete(false) }
        pendingReads.clear()
        pendingWrites.clear()
        pendingNotifySetup.values.forEach { it.complete(false) }
        pendingNotifySetup.clear()
        pendingDpgNotify.values.forEach { it.complete(null) }
        pendingDpgNotify.clear()
    }

    private fun requireConnectPermission() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("BLUETOOTH_CONNECT permission is missing")
        }
    }

    /**
     * Connects to the desk, discovers services and enables notifications
     * on the Reference Output characteristic (height/speed updates) and
     * the DPG characteristic (command responses).
     */
    @SuppressLint("MissingPermission")
    suspend fun connect(timeoutMs: Long = 15_000): Result<Unit> = runCatching {
        requireConnectPermission()
        withTimeout(timeoutMs) {
            val g = device.connectGatt(context, false, gattCallback)
            gatt = g

            pendingConnection.await()
            check(gatt != null) { "Connection failed" }

            g.discoverServices()
            pendingDiscovery.await()

            check(controlCommand != null && referenceInput != null &&
                referenceOutput != null && dpg != null
            ) { "Desk does not expose the expected LINAK characteristics" }

            enableNotifications(g, referenceOutput!!)
            enableNotifications(g, dpg!!)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableNotifications(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ) {
        // Permission is verified via requireConnectPermission() before this runs.
        val descriptor = characteristic.descriptors.firstOrNull {
            it.uuid == clientCharacteristicConfigUuid
        } ?: return
        val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
        pendingNotifySetup[characteristic.uuid] = deferred
        g.setCharacteristicNotification(characteristic, true)
        g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        withTimeout(10_000) { deferred.await() }
    }

    /**
     * Reads capabilities, ensures the DPG user id first byte is 1, and
     * resolves the base height (from config or from the desk).
     */
    suspend fun initialise(): Result<Unit> = runCatching {
        val g = requireGatt()

        // Read capabilities
        val caps = dpgReadCommand(g, LinakProtocol.DPG_CMD_GET_CAPABILITIES)
        capabilities = DeskCapabilities.decode(caps ?: ByteArray(0))
        onLog("Capabilities: ${capabilities ?: "unknown"}")

        // Read the user id; for DPG1C the first byte must be 1
        val userId = dpgReadCommand(g, LinakProtocol.DPG_CMD_USER_ID)?.toMutableList()
        if (userId != null && userId[0] != 1.toByte()) {
            userId[0] = 1
            onLog("Setting user ID to ${LinakProtocol.bytesToHex(userId.toByteArray())}")
            dpgWriteCommand(g, LinakProtocol.DPG_CMD_USER_ID, userId.toByteArray())
        } else if (userId != null) {
            onLog("User ID: ${LinakProtocol.bytesToHex(userId.toByteArray())}")
        }

        // Base height from controller, or read from the desk, falling back
        // to the LINAK spec default (620mm) when the desk reports nothing.
        baseHeight = baseHeightMm ?: resolveBaseHeight(g)
        onLog("Base height: ${baseHeight}mm")
    }

    private fun requireGatt(): BluetoothGatt {
        val g = gatt ?: throw IllegalStateException("Not connected")
        return g
    }

    /**
     * Reads the base height from the desk (DPG base offset command) in mm.
     * The desk reports its height relative to this base, so the conversion
     * between human mm values and internal 10ths-of-mm values must use it.
     */
    private suspend fun resolveBaseHeight(g: BluetoothGatt): Int {
        val resp = dpgReadCommand(g, LinakProtocol.DPG_CMD_BASE_OFFSET)
        // The DPG response includes a header byte (0x01) that must be
        // stripped before decoding the base offset value.
        // Python: struct.unpack("<H", resp[1:])[0] / 10
        // The resp from dpgCommand already has the header stripped
        // (see dpgCommand), so decode directly from offset 0.
        // However, the Python code uses resp[1:], which means it skips
        // the first byte of the stripped response. So we need to decode
        // from offset 1 in the stripped response.
        if (resp == null || resp.size < 3) {
            return Constants.DESK_BASE_HEIGHT_FALLBACK_MM
        }
        val raw = LinakProtocol.decodeUInt16(resp, 1)
        if (raw == 0) {
            return Constants.DESK_BASE_HEIGHT_FALLBACK_MM
        }
        return (raw / 10.0).roundToInt()
    }

    /**
     * Runs a DPG command and returns the response data.
     *
     * The desk answers DPG commands via **notifications** on the DPG
     * characteristic, not via a plain read — mirroring the reference
     * implementation (DPGService.dpg_command in gatt.py). A plain
     * readCharacteristic() returns stale data (e.g. the capabilities
     * response), which is why the base height was reported incorrectly.
     */
    private suspend fun dpgCommand(g: BluetoothGatt, command: Int, data: ByteArray? = null): ByteArray? {
        val char = dpg ?: throw IllegalStateException("DPG characteristic unavailable")
        val payload = if (data != null) {
            LinakProtocol.dpgWriteCommandBytes(command, data)
        } else {
            LinakProtocol.dpgReadCommandBytes(command)
        }

        val deferred = kotlinx.coroutines.CompletableDeferred<ByteArray?>()
        pendingDpgNotify[char.uuid] = deferred
        val writeOk = writeCharacteristic(g, char, payload)
        if (!writeOk) {
            pendingDpgNotify.remove(char.uuid)
            return null
        }
        val response = withTimeout(10_000) { deferred.await() }
        // Validate the response header and strip it, mirroring the Python
        // reference (DPGService.dpg_command): data[0] == 0x01, return data[2:].
        if (response == null || response.isEmpty() || response[0].toInt() != 0x01) {
            return null
        }
        return if (response.size >= 3) response.copyOfRange(2, response.size) else null
    }

    private suspend fun dpgReadCommand(g: BluetoothGatt, command: Int): ByteArray? =
        dpgCommand(g, command)

    private suspend fun dpgWriteCommand(g: BluetoothGatt, command: Int, data: ByteArray): Boolean =
        dpgCommand(g, command, data) != null

    @SuppressLint("MissingPermission")
    private suspend fun writeCharacteristic(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray
    ): Boolean {
        // Permission is verified via requireConnectPermission() before this runs.
        requireConnectPermission()
        val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
        pendingWrites[characteristic.uuid] = deferred
        @Suppress("DEPRECATION")
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION")
        characteristic.value = bytes
        val started = g.writeCharacteristic(characteristic)
        if (!started) {
            pendingWrites.remove(characteristic.uuid)
            return false
        }
        return withTimeout(10_000) { deferred.await() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun readCharacteristic(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): ByteArray? {
        // Permission is verified via requireConnectPermission() before this runs.
        requireConnectPermission()
        val deferred = kotlinx.coroutines.CompletableDeferred<ByteArray?>()
        pendingReads[characteristic.uuid] = deferred
        @Suppress("DEPRECATION")
        val started = g.readCharacteristic(characteristic)
        if (!started) {
            pendingReads.remove(characteristic.uuid)
            return null
        }
        return withTimeout(10_000) { deferred.await() }
    }

    /** Sends the wakeup control command. */
    suspend fun wakeup(): Result<Unit> = runCatching {
        writeControlCommand(LinakProtocol.CMD_WAKEUP)
    }

    /** Sends the stop control command. */
    suspend fun stop(): Result<Unit> = runCatching {
        writeControlCommand(LinakProtocol.CMD_STOP)
    }

    private suspend fun writeControlCommand(command: Int): Boolean {
        val g = requireGatt()
        val char = controlCommand ?: throw IllegalStateException("Control characteristic unavailable")
        return gattMutex.withLock {
            writeCharacteristic(g, char, LinakProtocol.controlCommandBytes(command))
        }
    }

    /**
     * Reads the current height/speed from the Reference Output
     * characteristic.
     */
    suspend fun getHeightSpeed(): Result<Pair<Height, Speed>> = runCatching {
        val g = requireGatt()
        val char = referenceOutput ?: throw IllegalStateException("Reference Output unavailable")
        val data = readCharacteristic(g, char) ?: throw IllegalStateException("Read failed")
        val (height, speed) = LinakProtocol.decodeHeightSpeed(data)
        // The desk reports height relative to its base position; refresh the
        // base height from the desk so the human conversion is always correct.
        height.baseHeight = resolveBaseHeight(g)
        height to speed
    }

    /**
     * Moves the desk to [targetHeightMm]. Repeatedly writes the encoded
     * target height every [moveCommandPeriodMs] until the desk reports
     * zero speed, mirroring the original move_to loop.
     */
    suspend fun moveTo(targetHeightMm: Int): Result<Unit> = runCatching {
        val g = requireGatt()
        val char = referenceInput ?: throw IllegalStateException("Reference Input unavailable")

        val initial = getHeightSpeed().getOrThrow().first
        val targetValue = Height.fromHuman(targetHeightMm, initial.baseHeight).value
        if (initial.value == targetValue) return@runCatching

        wakeup().getOrThrow()
        stop().getOrThrow()

        val data = LinakProtocol.encodeHeight(targetValue)

        while (true) {
            writeCharacteristic(g, char, data)
            delay(moveCommandPeriodMs)
            val (height, speed) = getHeightSpeed().getOrThrow()
            if (speed.value == 0) break
            onLog("Height:${height.human}mm Speed: ${speed.human.roundToInt()}mm/s")
        }
    }

    /**
     * Subscribes to height/speed notifications; [onHeightSpeed] fires for
     * each update. Runs until the coroutine scope is cancelled or
     * [disconnect] is called.
     */
    suspend fun watchHeightSpeed(): Result<Unit> = runCatching {
        // Notifications are enabled during connect(); the callback
        // decodes and forwards updates. Keep the coroutine alive.
        requireGatt()
        kotlinx.coroutines.awaitCancellation()
    }

    /** Disconnects and closes the GATT client. */
    @SuppressLint("MissingPermission")
    fun disconnect() {
        scope.coroutineContext.cancelChildren()
        gatt?.let { g ->
            runCatching {
                requireConnectPermission()
                g.disconnect()
                g.close()
            }
        }
        gatt = null
    }
}