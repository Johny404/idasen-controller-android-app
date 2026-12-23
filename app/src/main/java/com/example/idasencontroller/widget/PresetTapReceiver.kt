package com.example.idasencontroller.widget

import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.idasencontroller.Constants
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/**
 * Receives preset taps from the widget. Validates Bluetooth state and the
 * saved device, then starts [DeskMoveService] to perform the move. When
 * Bluetooth is off or no device is saved, a result notification explains
 * why the move could not start.
 */
class PresetTapReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PRESET_TAP) return
        val heightMm = intent.getIntExtra(EXTRA_PRESET_HEIGHT_MM, -1)
        if (heightMm <= 0) return

        // Validate Bluetooth is enabled.
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            DeskNotifications.result(
                context,
                "Bluetooth is disabled",
                "Enable Bluetooth to move the desk from the widget."
            )
            return
        }

        // Validate the BLE connect permission is granted.
        if (ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            DeskNotifications.result(
                context,
                "Bluetooth permission missing",
                "Grant the Bluetooth permission in the app first."
            )
            return
        }

        // Validate a device is saved.
        val prefs = context.getSharedPreferences(
            Constants.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val address = prefs.getString(Constants.KEY_DEVICE_ADDRESS, null)
        if (address == null) {
            DeskNotifications.result(
                context,
                "No device selected",
                "Open the app and select a desk first."
            )
            return
        }

        val serviceIntent = Intent(context, DeskMoveService::class.java).apply {
            putExtra(EXTRA_PRESET_HEIGHT_MM, heightMm)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }
}