package com.example.idasencontroller.linak

import android.bluetooth.BluetoothAdapter
import android.content.Context

/**
 * Reusable BLE connection logic for LINAK desks.
 *
 * Shared by the Activity (foreground use) and the widget move service
 * (background use) so both go through the same connect + initialise
 * sequence.
 */
object DeskConnector {

    /**
     * Connects to [device] and runs the LINAK initialise sequence
     * (capabilities, user id, base height).
     *
     * [onLog] receives protocol/log messages; [onHeightSpeed] receives
     * live height/speed updates while notifications are active.
     */
    suspend fun connect(
        adapter: BluetoothAdapter,
        context: Context,
        device: com.example.idasencontroller.BleDevice,
        onLog: (String) -> Unit = {},
        onHeightSpeed: (Height, Speed) -> Unit = { _, _ -> }
    ): LinakDesk {
        val remote = adapter.getRemoteDevice(device.address)
        val desk = LinakDesk(
            device = remote,
            context = context,
            onLog = onLog,
            onHeightSpeed = onHeightSpeed
        )
        desk.connect().getOrThrow()
        desk.initialise().getOrThrow()
        return desk
    }
}