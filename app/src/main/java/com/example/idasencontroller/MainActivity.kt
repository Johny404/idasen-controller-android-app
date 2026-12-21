package com.example.idasencontroller

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.edit
import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.idasencontroller.linak.LinakDesk
import com.example.idasencontroller.ui.theme.IdasenControllerTheme
import kotlinx.coroutines.launch

data class BleDevice(val name: String, val address: String)

data class HeightPreset(val name: String, val heightMm: Int)


class MainActivity : ComponentActivity() {

    private val devices = mutableStateListOf<BleDevice>()
    private val bluetoothAdapter by lazy {
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    private val prefs by lazy {
        getSharedPreferences(Constants.PREFS_NAME, MODE_PRIVATE)
    }

    // NOTE: must not be initialized here — the Activity is not attached yet at
    // construction time, so the context is null. Loaded in onCreate instead.
    private var selectedDevice by mutableStateOf<BleDevice?>(null)
    private var heightMm by mutableIntStateOf(0)
    private val presets = mutableStateListOf<HeightPreset>()
    private var isMoving by mutableStateOf(false)
    private var linakDesk: LinakDesk? = null

    /** Whether a scan should start once Bluetooth permissions are granted. */
    private var scanAfterPermissions = false

    private val scanTimeoutHandler = Handler(Looper.getMainLooper())
    private var scanStopRunnable: Runnable? = null

    private val permissionLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .RequestMultiplePermissions()
        ) { results ->
            if (results.values.all { it }) {
                log("Permissions granted")
                if (scanAfterPermissions) {
                    startBleScan()
                }
            } else {
                log("Permission denied")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        selectedDevice = prefs.getString(Constants.KEY_DEVICE_NAME, null)
            ?.let { name ->
                prefs.getString(Constants.KEY_DEVICE_ADDRESS, null)
                    ?.let { BleDevice(name = name, address = it) }
            }
        heightMm = prefs.getInt(Constants.KEY_HEIGHT_MM, 0)
        loadPresets()

        setContent {
            IdasenControllerTheme {
                DeviceListScreen(
                    devices = devices,
                    logs = logs,
                    isScanning = isScanning,
                    selectedDevice = selectedDevice,
                    heightMm = heightMm,
                    onHeightChanged = { mm ->
                        heightMm = mm
                        prefs.edit { putInt(Constants.KEY_HEIGHT_MM, mm) }
                    },
                    presets = presets,
                    onSavePreset = ::savePreset,
                    onPresetSelected = ::selectPreset,
                    onDeletePreset = ::deletePreset,
                    isMoving = isMoving,
                    onMoveToClick = ::moveToHeight,
                    onMoveCancelClick = ::cancelMoving,
                    onGetCurrentHeightClick = ::showCurrentHeight,
                    onScanClick = ::requestPermissionsAndScan,
                    onCancelScanClick = ::cancelScan,
                    onDeviceSelected = { device ->
                        if (selectedDevice?.address != device.address) {
                            // Switching desks: drop the old connection
                            linakDesk?.disconnect()
                            linakDesk = null
                        }
                        selectedDevice = device
                        prefs.edit {
                            putString(Constants.KEY_DEVICE_NAME, device.name)
                            putString(Constants.KEY_DEVICE_ADDRESS, device.address)
                        }
                        log("Selected ${device.name}, address ${device.address}")
                        // Use device.address here
                    }
                )
            }
        }

        if (selectedDevice == null) {
            requestPermissionsAndScan()
        } else {
            log("Using saved device: ${selectedDevice?.name}")
            requestPermissionsOnly()
        }
    }

    override fun onDestroy() {
        linakDesk?.disconnect()
        linakDesk = null
        super.onDestroy()
    }


    /**
     * Connects to the selected desk (once) and runs the LINAK
     * initialise sequence: capabilities, user id and base height.
     */
    private suspend fun ensureDesk(): LinakDesk {
        linakDesk?.let { return it }
        val selected = selectedDevice
            ?: throw IllegalStateException("No device selected")
        val remote = bluetoothAdapter.getRemoteDevice(selected.address)
        val desk = LinakDesk(
            device = remote,
            context = applicationContext,
            onLog = { log("Desk: $it") },
            onHeightSpeed = { height, speed ->
                log("Height:${height.human}mm Speed: ${speed.human}mm/s")
            }
        )
        desk.connect().getOrThrow()
        desk.initialise().getOrThrow()
        linakDesk = desk
        log("Connected to ${selected.name}")
        return desk
    }

    /** Job for the current moveTo operation, used for cancellation. */
    private var moveJob: kotlinx.coroutines.Job? = null

    /** Cancels the current moving action. */
    private fun cancelMoving() {
        log("Cancelling move")
        moveJob?.cancel()
        moveJob = null
        lifecycleScope.launch {
            linakDesk?.stop()
            disconnectDesk()
        }
        isMoving = false
    }

    /** Disconnects from the desk to free the Bluetooth connection. */
    private fun disconnectDesk() {
        linakDesk?.disconnect()
        linakDesk = null
        log("Disconnected from desk")
    }

    /**
     * Connects to the desk, reads its current height and disconnects,
     * then logs the value. Used by the "Show current height" button.
     */
    private fun showCurrentHeight() {
        val selected = selectedDevice
        if (selected == null) {
            log("Show height: no device selected")
            return
        }
        lifecycleScope.launch {
            try {
                val desk = ensureDesk()
                val (height, _) = desk.getHeightSpeed().getOrThrow()
                log("Current height: ${height.human}mm")
            } catch (e: Exception) {
                log("Show height failed: ${e.message}")
            } finally {
                disconnectDesk()
            }
        }
    }

    /** Moves the connected desk to the current height value. */
    private fun moveToHeight() {
        val selected = selectedDevice
        if (selected == null) {
            log("Move to: no device selected")
            return
        }
        if (heightMm !in Constants.MIN_HEIGHT_MM..Constants.MAX_HEIGHT_MM) {
            log("Move to: invalid height $heightMm mm")
            return
        }
        moveJob?.cancel()
        moveJob = lifecycleScope.launch {
            isMoving = true
            try {
                val desk = ensureDesk()
                desk.moveTo(heightMm)
                    .onSuccess { log("Moved to ${heightMm}mm") }
                    .onFailure { log("Move failed: ${it.message}") }
            } catch (_: kotlinx.coroutines.CancellationException) {
                log("Move cancelled")
            } catch (e: Exception) {
                log("Move failed: ${e.message}")
            } finally {
                isMoving = false
                disconnectDesk()
            }
        }
    }


    /** Requests Bluetooth permissions, then scans (used by the Scan button). */
    private fun requestPermissionsAndScan() {
        scanAfterPermissions = true
        requestPermissions()
    }

    /**
     * Requests Bluetooth permissions without scanning — used at startup when
     * a device is already selected, so BLUETOOTH_CONNECT is granted for a
     * later desk connection without an unnecessary scan.
     */
    private fun requestPermissionsOnly() {
        scanAfterPermissions = false
        requestPermissions()
    }

    private fun requestPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            log("Requesting Bluetooth permissions")
            val required = arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            val missing = required.filter {
                checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }

            if (missing.isNotEmpty()) {
                permissionLauncher.launch(missing.toTypedArray())
                return
            }
        }

        if (scanAfterPermissions) {
            startBleScan()
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            try {
                val device = BleDevice(
                    name = result.device.name
                        ?: result.scanRecord?.deviceName
                        ?: "Unknown device",
                    address = result.device.address
                )

                runOnUiThread {
                    if (devices.none { it.address == device.address }) {
                        log("Found ${device.name} (${device.address})")
                        devices.add(device)
                    }
                }
            } catch (e: SecurityException) {
                android.util.Log.e("BLE", "Bluetooth permission missing", e)
            }
        }


        override fun onScanFailed(errorCode: Int) {
            val reason = when (errorCode) {
                ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "Scan already running"
                ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
                    "App registration failed"
                ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "Android Bluetooth internal error"
                ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "Scan feature unsupported"
                ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES ->
                    "Bluetooth hardware resources exhausted"
                ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY ->
                    "Scans started too frequently"
                else -> "Unknown scan error"
            }

            clearScanTimeout()
            isScanning = false
            log("Scan failed: $reason (code $errorCode)")
        }
    }


    private fun startBleScan() {
        log("Starting BLE scan")
        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            log("BLE scanner unavailable; check Bluetooth")
            return
        }

        devices.clear()

        try {
            scanner.startScan(scanCallback)
            isScanning = true
            val stopRunnable = Runnable {
                try {
                    log("Scan stopped")
                    scanner.stopScan(scanCallback)
                } catch (e: SecurityException) {
                    android.util.Log.e("BLE", "Permission missing while stopping scan", e)
                } finally {
                    isScanning = false
                }
            }
            scanStopRunnable = stopRunnable
            scanTimeoutHandler.postDelayed(stopRunnable, Constants.SCAN_TIMEOUT_MS)
        } catch (e: SecurityException) {
            android.util.Log.e("BLE", "Bluetooth scan permission is missing", e)
        }
    }

    /** Stops an in-progress scan early (cancel button on the scan control). */
    private fun cancelScan() {
        if (!isScanning) return
        clearScanTimeout()
        try {
            bluetoothAdapter.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (e: SecurityException) {
            android.util.Log.e("BLE", "Permission missing while cancelling scan", e)
        }
        isScanning = false
        log("Scan cancelled")
    }

    private fun clearScanTimeout() {
        scanStopRunnable?.let { scanTimeoutHandler.removeCallbacks(it) }
        scanStopRunnable = null
    }

    private val logs = mutableStateListOf<String>()

    private var isScanning by mutableStateOf(false)

    private fun loadPresets() {
        runCatching {
            val json = org.json.JSONArray(prefs.getString(Constants.KEY_PRESETS, "[]"))
            for (i in 0 until json.length()) {
                val obj = json.getJSONObject(i)
                presets.add(
                    HeightPreset(
                        name = obj.getString("name"),
                        heightMm = obj.getInt("height")
                    )
                )
            }
        }.onFailure {
            log("Failed to load presets")
        }
    }

    private fun savePresets() {
        val json = org.json.JSONArray()
        presets.forEach { preset ->
            json.put(
                org.json.JSONObject()
                    .put("name", preset.name)
                    .put("height", preset.heightMm)
            )
        }
        prefs.edit { putString(Constants.KEY_PRESETS, json.toString()) }
    }

    private fun savePreset(name: String, heightMm: Int) {
        val existing = presets.indexOfFirst {
            it.name.equals(name, ignoreCase = true)
        }
        val preset = HeightPreset(name, heightMm)
        if (existing >= 0) {
            presets[existing] = preset
        } else {
            presets.add(preset)
        }
        savePresets()
        log("Saved preset '$name' (${heightMm}mm)")
    }

    private fun selectPreset(preset: HeightPreset) {
        heightMm = preset.heightMm
        prefs.edit { putInt(Constants.KEY_HEIGHT_MM, preset.heightMm) }
        log("Selected preset '${preset.name}' (${preset.heightMm}mm)")
        // TODO: move the connected desk to preset.heightMm via LinakDesk.moveTo()
    }

    private fun deletePreset(preset: HeightPreset) {
        presets.remove(preset)
        savePresets()
        log("Deleted preset '${preset.name}'")
    }

    private fun log(message: String) {
        runOnUiThread {
            val time = java.text.SimpleDateFormat(
                "HH:mm:ss",
                java.util.Locale.getDefault()
            ).format(java.util.Date())

            logs.add("[$time] $message")
            if (logs.size > Constants.MAX_LOG_ENTRIES) logs.removeAt(0)
        }
    }
}

