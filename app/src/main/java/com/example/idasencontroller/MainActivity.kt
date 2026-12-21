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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
        lifecycleScope.launch {
            isMoving = true
            try {
                val desk = ensureDesk()
                desk.moveTo(heightMm)
                    .onSuccess { log("Moved to ${heightMm}mm") }
                    .onFailure { log("Move failed: ${it.message}") }
            } catch (e: Exception) {
                log("Move failed: ${e.message}")
            } finally {
                isMoving = false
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceListScreen(
    devices: List<BleDevice>,
    logs: List<String>,
    isScanning: Boolean,
    selectedDevice: BleDevice?,
    heightMm: Int,
    onHeightChanged: (Int) -> Unit,
    presets: List<HeightPreset>,
    onSavePreset: (String, Int) -> Unit,
    onPresetSelected: (HeightPreset) -> Unit,
    onDeletePreset: (HeightPreset) -> Unit,
    isMoving: Boolean,
    onMoveToClick: () -> Unit,
    onScanClick: () -> Unit,
    onCancelScanClick: () -> Unit,
    onDeviceSelected: (BleDevice) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var presetToDelete by remember { mutableStateOf<HeightPreset?>(null) }
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        if (isScanning) onCancelScanClick() else onScanClick()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isScanning) "Cancel scan" else "Scan for devices")
                }

                if (isScanning) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            Text("Devices", style = MaterialTheme.typography.titleMedium)

            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = selectedDevice?.let { "${it.name} (${it.address})" } ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Bluetooth device") },
                        placeholder = { Text("Select a device") },
                        trailingIcon = {
                            androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(
                                expanded = expanded
                            )
                        },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )

                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        devices.forEach { device ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(device.name)
                                        Text(
                                            device.address,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                },
                                onClick = {
                                    onDeviceSelected(device)
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))
                Text("${devices.size} found")
            }

            Spacer(Modifier.height(12.dp))

            val heightError = heightMm != 0 &&
                (heightMm < Constants.MIN_HEIGHT_MM || heightMm > Constants.MAX_HEIGHT_MM)
            val heightValid = heightMm in Constants.MIN_HEIGHT_MM..Constants.MAX_HEIGHT_MM

            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = if (heightMm > 0) heightMm.toString() else "",
                    onValueChange = { input ->
                        val digits = input.filter { it.isDigit() }.take(4)
                        val parsed = digits.toIntOrNull() ?: 0
                        // Ignore keystrokes that would push the value above the max limit,
                        // so an out-of-range maximum can never be entered.
                        if (parsed <= Constants.MAX_HEIGHT_MM) {
                            onHeightChanged(parsed)
                        }
                    },
                    label = { Text("Height (mm)") },
                    placeholder = { Text("${Constants.MIN_HEIGHT_MM}–${Constants.MAX_HEIGHT_MM}") },
                    singleLine = true,
                    isError = heightError,
                    supportingText = {
                        if (heightError) {
                            Text(
                                "Must be between ${Constants.MIN_HEIGHT_MM} and " +
                                    "${Constants.MAX_HEIGHT_MM} mm"
                            )
                        }
                    },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                Button(
                    onClick = onMoveToClick,
                    enabled = selectedDevice != null && heightValid && !isMoving
                ) {
                    Text(if (isMoving) "Moving..." else "Move to")
                }
            }

            Spacer(Modifier.height(12.dp))

            // Preset creation: name the current height and save it
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    placeholder = { Text("e.g. Standing") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                Button(
                    onClick = {
                        onSavePreset(presetName.trim(), heightMm)
                        presetName = ""
                    },
                    enabled = presetName.isNotBlank() && heightValid,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save preset")
                }
            }

            if (presets.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    presets.forEach { preset ->
                        InputChip(
                            selected = false,
                            onClick = { onPresetSelected(preset) },
                            label = {
                                Text("${preset.name} · ${preset.heightMm} mm")
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Delete preset '${preset.name}'",
                                    modifier = Modifier
                                        .clickable { presetToDelete = preset }
                                        .padding(4.dp)
                                )
                            }
                        )
                    }
                }
            }

            // Confirmation modal so presets are not deleted accidentally
            presetToDelete?.let { preset ->
                AlertDialog(
                    onDismissRequest = { presetToDelete = null },
                    title = { Text("Delete preset?") },
                    text = {
                        Text(
                            "Are you sure you want to delete " +
                                "'${preset.name}' (${preset.heightMm} mm)?"
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                onDeletePreset(preset)
                                presetToDelete = null
                            }
                        ) {
                            Text("Delete")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { presetToDelete = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            Spacer(Modifier.weight(1f))

            Text("Terminal", style = MaterialTheme.typography.titleMedium)

            val listState = rememberLazyListState()
            LaunchedEffect(logs.size) {
                if (logs.isNotEmpty()) {
                    listState.animateScrollToItem(logs.size - 1)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color(0xFF111111))
                    .padding(8.dp)
            ) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = Color(0xFF80FF80),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}