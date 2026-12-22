package com.example.idasencontroller

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    onMoveCancelClick: () -> Unit,
    onGetCurrentHeightClick: () -> Unit,
    onScanClick: () -> Unit,
    onCancelScanClick: () -> Unit,
    onDeviceSelected: (BleDevice) -> Unit,
    onSettingsClick: () -> Unit,
    terminalSettings: AppSettings = AppSettings()
) {
    var expanded by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var presetToDelete by remember { mutableStateOf<HeightPreset?>(null) }
    var showMoveCancelConfirmation by remember { mutableStateOf(false) }
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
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

                Spacer(Modifier.width(8.dp))

                // Settings button opens the settings bottom sheet
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Open settings"
                    )
                }
            }

            Text("Devices", style = MaterialTheme.typography.titleMedium)

            Row(verticalAlignment = Alignment.CenterVertically) {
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
                            ExposedDropdownMenuDefaults.TrailingIcon(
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
                verticalAlignment = Alignment.CenterVertically,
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
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                Button(
                    onClick = {
                        if (isMoving) {
                            showMoveCancelConfirmation = true
                        } else {
                            onMoveToClick()
                        }
                    },
                    enabled = selectedDevice != null && (heightValid || isMoving)
                ) {
                    Text(if (isMoving) "Cancel" else "Move to")
                }
            }

            Spacer(Modifier.height(12.dp))

            // Show current height: connect, read height, disconnect
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onGetCurrentHeightClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Show current height")
                }
            }

            Spacer(Modifier.height(12.dp))

            // Preset creation: name the current height and save it
            Row(
                verticalAlignment = Alignment.CenterVertically,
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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

            // Confirmation modal so the moving action is not cancelled accidentally
            if (showMoveCancelConfirmation) {
                AlertDialog(
                    onDismissRequest = { showMoveCancelConfirmation = false },
                    title = { Text("Cancel moving?") },
                    text = {
                        Text("Are you sure you want to cancel the current moving action?")
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                onMoveCancelClick()
                                showMoveCancelConfirmation = false
                            }
                        ) {
                            Text("Cancel")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMoveCancelConfirmation = false }) {
                            Text("Go back")
                        }
                    }
                )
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
                    .background(terminalSettings.terminalBackground)
                    .padding(8.dp)
            ) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = terminalSettings.terminalText,
                        fontFamily = terminalSettings.terminalFont.family,
                        fontSize = terminalSettings.terminalTextSize.sp
                    )
                }
            }
        }
    }
}