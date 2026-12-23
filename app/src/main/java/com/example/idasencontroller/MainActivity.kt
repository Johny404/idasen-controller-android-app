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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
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

    private val settingsRepository by lazy {
        SettingsRepository(applicationContext)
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

    /**
     * Whether the "Bluetooth is disabled" modal is shown. Set from callbacks
     * (scan/move clicks) as well as at startup when Bluetooth is off.
     */
    private var showBluetoothDialog by mutableStateOf(false)

    /** True when the Bluetooth adapter is available and enabled. */
    private fun isBluetoothEnabled(): Boolean =
        bluetoothAdapter != null && bluetoothAdapter.isEnabled == true

    /** Shows the Bluetooth-disabled modal instead of logging to the terminal. */
    private fun requireBluetoothEnabled(): Boolean {
        if (!isBluetoothEnabled()) {
            showBluetoothDialog = true
            return false
        }
        return true
    }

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

    private val presetImportLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .GetContent()
        ) { uri ->
            uri?.let { importPresetsFromUri(it) }
        }

    /** Requests the notification permission so widget result notifications can show. */
    private val notificationsLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .RequestPermission()
        ) { granted ->
            if (!granted) log("Notification permission denied")
        }

    /** Handles the result of the "enable Bluetooth" system request. */
    private val bluetoothEnableLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                log("Bluetooth enabled")
            } else {
                log("Bluetooth enable request declined")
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

        // Show the modal when Bluetooth is off (adapter missing or disabled)
        showBluetoothDialog = !isBluetoothEnabled()

        setContent {
            val settings by settingsRepository.settings.collectAsState()
            var showSettings by rememberSaveable { mutableStateOf(false) }

            // System back button closes the settings page
            if (showSettings) {
                androidx.activity.compose.BackHandler {
                    showSettings = false
                }
            }

            IdasenControllerTheme(theme = settings.theme) {
                if (showSettings) {
                    // Settings replaces the main screen as a full page with
                    // three sub-pages (Theme, Terminal, Export/Import).
                    SettingsScreen(
                        settings = settings,
                        presetCount = presets.size,
                        callbacks = SettingsCallbacks(
                            onThemeSelected = settingsRepository::setTheme,
                            onTerminalTextChanged = settingsRepository::setTerminalText,
                            onTerminalBackgroundChanged = settingsRepository::setTerminalBackground,
                            onTerminalTextSizeChanged = settingsRepository::setTerminalTextSize,
                            onTerminalFontSelected = settingsRepository::setTerminalFont,
                            onTerminalBufferChanged = ::setLogBuffer,
                            onExportPresets = ::exportPresets,
                            onImportPresets = {
                                showSettings = false
                                presetImportLauncher.launch("application/json")
                            },
                            onExportClipboard = ::exportPresetsToClipboard,
                            onImportClipboard = ::importPresetsFromClipboard
                        ),
                        onBack = { showSettings = false }
                    )
                } else {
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
                        // The widget shows the device name, so refresh it.
                        refreshWidget()
                    },
                    onSettingsClick = { showSettings = true },
                    terminalSettings = settings
                )
                }

                // Modal shown when Bluetooth is disabled — the app cannot
                // scan or connect until Bluetooth is enabled.
                if (showBluetoothDialog) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showBluetoothDialog = false },
                        title = { androidx.compose.material3.Text("Bluetooth is disabled") },
                        text = {
                            androidx.compose.material3.Text(
                                "Bluetooth must be enabled to scan for and " +
                                    "connect to the desk."
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    // ACTION_REQUEST_ENABLE is not a public
                                    // constant, so open the Bluetooth settings
                                    // page where the user can toggle it on.
                                    bluetoothEnableLauncher.launch(
                                        android.content.Intent(
                                            android.provider.Settings
                                                .ACTION_BLUETOOTH_SETTINGS
                                        )
                                    )
                                    showBluetoothDialog = false
                                }
                            ) {
                                androidx.compose.material3.Text("Enable Bluetooth")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { showBluetoothDialog = false }
                            ) {
                                androidx.compose.material3.Text("Close")
                            }
                        }
                    )
                }
            }
        }

        if (selectedDevice == null) {
            requestPermissionsAndScan()
        } else {
            log("Using saved device: ${selectedDevice?.name}")
            requestPermissionsOnly()
        }

        // Request notification permission so widget move-result notifications
        // can be shown (required on API 33+).
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Refreshes the home screen widget after preset or device changes. */
    private fun refreshWidget() {
        lifecycleScope.launch {
            com.example.idasencontroller.widget.DeskWidget.refresh(applicationContext)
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
        val desk = com.example.idasencontroller.linak.DeskConnector.connect(
            adapter = bluetoothAdapter,
            context = applicationContext,
            device = selected,
            onLog = { log("Desk: $it") },
            onHeightSpeed = { height, speed ->
                log("Height:${height.human}mm Speed: ${speed.human}mm/s")
                // Persist the latest values so the home screen widget can
                // show them below the move button.
                prefs.edit {
                    putInt(Constants.KEY_LAST_HEIGHT_MM, height.human)
                    putFloat(Constants.KEY_LAST_SPEED_MM_S, speed.human.toFloat())
                }
            }
        )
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
        // Show the Bluetooth-disabled modal instead of logging if BT is off.
        if (!requireBluetoothEnabled()) return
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
        // Show the Bluetooth-disabled modal instead of logging if BT is off.
        if (!requireBluetoothEnabled()) return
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
        // Show the Bluetooth-disabled modal instead of logging if BT is off.
        if (!requireBluetoothEnabled()) return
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
        // Keep the home screen widget in sync with saved presets.
        refreshWidget()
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

    /** Serializes the current presets to a JSON array string. */
    private fun presetsJson(): String {
        val json = org.json.JSONArray()
        presets.forEach { preset ->
            json.put(
                org.json.JSONObject()
                    .put("name", preset.name)
                    .put("height", preset.heightMm)
            )
        }
        return json.toString()
    }

    /**
     * Exports the current presets as a JSON file via the system share
     * sheet (ACTION_SEND with text/plain).
     */
    private fun exportPresets() {
        if (presets.isEmpty()) {
            log("Export: no presets to export")
            return
        }
        val jsonText = presetsJson()
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Idasen presets")
            putExtra(android.content.Intent.EXTRA_TEXT, jsonText)
        }
        startActivity(android.content.Intent.createChooser(intent, "Export presets"))
        log("Exported ${presets.size} preset(s)")
    }

    /** Copies the presets JSON to the system clipboard. */
    private fun exportPresetsToClipboard() {
        if (presets.isEmpty()) {
            log("Export: no presets to export")
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText("Idasen presets", presetsJson())
        )
        log("Presets copied to clipboard")
    }

    /** Imports presets from a JSON file selected via the system picker. */
    private fun importPresetsFromUri(uri: android.net.Uri) {
        runCatching {
            val text = contentResolver.openInputStream(uri)
                ?.bufferedReader()
                ?.use { it.readText() }
                ?: throw IllegalStateException("Cannot read file")
            importPresetsJson(text)
        }.onFailure {
            log("Import failed: ${it.message}")
        }
    }

    /** Imports presets from the JSON text on the system clipboard. */
    private fun importPresetsFromClipboard() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = clipboard.primaryClip ?: run {
            log("Import: clipboard is empty")
            return
        }
        val text = if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
        if (text.isBlank()) {
            log("Import: clipboard is empty")
            return
        }
        importPresetsJson(text)
    }

    /** Parses preset JSON and merges it into the current preset list. */
    private fun importPresetsJson(text: String) {
        runCatching {
            val json = org.json.JSONArray(text)
            var imported = 0
            for (i in 0 until json.length()) {
                val obj = json.getJSONObject(i)
                val name = obj.getString("name")
                val heightMm = obj.getInt("height")
                if (heightMm in Constants.MIN_HEIGHT_MM..Constants.MAX_HEIGHT_MM) {
                    val existing = presets.indexOfFirst {
                        it.name.equals(name, ignoreCase = true)
                    }
                    val preset = HeightPreset(name, heightMm)
                    if (existing >= 0) {
                        presets[existing] = preset
                    } else {
                        presets.add(preset)
                    }
                    imported++
                } else {
                    log("Import: skipping '$name' (${heightMm}mm) - out of range")
                }
            }
            savePresets()
            log("Imported $imported preset(s)")
        }.onFailure {
            log("Import failed: ${it.message}")
        }
    }

    /** Applies the user-configured terminal buffer size. */
    private fun setLogBuffer(entries: Int) {
        // Trim existing logs down to the new buffer size immediately.
        while (logs.size > entries) logs.removeAt(0)
    }

    private fun log(message: String) {
        val buffer = settingsRepository.settings.value.terminalBuffer
        runOnUiThread {
            val time = java.text.SimpleDateFormat(
                "HH:mm:ss",
                java.util.Locale.getDefault()
            ).format(java.util.Date())

            logs.add("[$time] $message")
            if (logs.size > buffer) {
                while (logs.size > buffer) logs.removeAt(0)
            }
        }
    }
}

