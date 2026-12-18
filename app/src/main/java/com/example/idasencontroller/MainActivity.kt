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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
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
import com.example.idasencontroller.ui.theme.IdasenControllerTheme

data class BleDevice(val name: String, val address: String)


class MainActivity : ComponentActivity() {

    private val devices = mutableStateListOf<BleDevice>()
    private val bluetoothAdapter by lazy {
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    private val permissionLauncher =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .RequestMultiplePermissions()
        ) { results ->
            if (results.values.all { it }) {
                log("Permissions granted")
                startBleScan()
            } else {
                log("Permission denied")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            IdasenControllerTheme {
                DeviceListScreen(
                    devices = devices,
                    logs = logs,
                    onScanClick = ::requestPermissionsAndScan,
                    onDeviceSelected = { device ->
                        log("Selected ${device.name}, address ${device.address}")
                        // Use device.address here
                    }
                )
            }
        }

        requestPermissionsAndScan()
    }


    private fun requestPermissionsAndScan() {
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

        startBleScan()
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
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    log("Scan stopped")
                    scanner.stopScan(scanCallback)
                } catch (e: SecurityException) {
                    android.util.Log.e("BLE", "Permission missing while stopping scan", e)
                }
            }, 10_000)
        } catch (e: SecurityException) {
            android.util.Log.e("BLE", "Bluetooth scan permission is missing", e)
        }
    }

    private val logs = mutableStateListOf<String>()

    private fun log(message: String) {
        runOnUiThread {
            val time = java.text.SimpleDateFormat(
                "HH:mm:ss",
                java.util.Locale.getDefault()
            ).format(java.util.Date())

            logs.add("[$time] $message")
            if (logs.size > 200) logs.removeAt(0)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceListScreen(
    devices: List<BleDevice>,
    logs: List<String>,
    onScanClick: () -> Unit,
    onDeviceSelected: (BleDevice) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedDevice by remember { mutableStateOf<BleDevice?>(null) }
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Button(onClick = onScanClick) {
                Text("Scan for devices")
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
                                    selectedDevice = device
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

            Text("Terminal", style = MaterialTheme.typography.titleMedium)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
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