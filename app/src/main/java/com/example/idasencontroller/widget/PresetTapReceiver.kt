package com.example.idasencontroller.widget

import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.example.idasencontroller.Constants
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * Receives widget interactions: preset arrow taps (switch the selected
 * preset) and move button taps. The move button uses a two-tap confirm —
 * the first tap arms it for [MOVE_ARM_WINDOW_MS], a second tap within the
 * window starts [DeskMoveService]. When Bluetooth is off or no device is
 * saved, a result notification explains why the move could not start.
 */
class PresetTapReceiver : BroadcastReceiver() {

    private companion object {
        val scope = CoroutineScope(Dispatchers.Main)
        val handler = Handler(Looper.getMainLooper())
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        // goAsync keeps the process alive until the async widget refresh
        // completes; otherwise the receiver process may be killed before
        // the update runs and the widget appears not to respond.
        val pendingResult = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_PRESET_ARROW ->
                        handleArrow(appContext, intent.getIntExtra(EXTRA_ARROW_DIR, 0))
                    ACTION_MOVE_BUTTON -> handleMoveButton(appContext)
                    ACTION_PRESET_TAP -> handleLegacyPresetTap(appContext, intent)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    /** Switches the selected preset by [dir] (-1 previous, 1 next) and refreshes. */
    private fun handleArrow(context: Context, dir: Int) {
        val prefs = prefs(context)
        val count = readPresets(prefs).size
        if (count == 0) return
        val current = prefs.getInt(Constants.KEY_SELECTED_PRESET_INDEX, 0)
        val next = ((current + dir) % count + count) % count
        prefs.edit { putInt(Constants.KEY_SELECTED_PRESET_INDEX, next) }
        refreshWidget(context)
    }

    /**
     * Two-tap confirm: the first tap arms the move button, a second tap
     * within [MOVE_ARM_WINDOW_MS] executes the move to the selected preset.
     */
    private fun handleMoveButton(context: Context) {
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val armedUntil = prefs.getLong(Constants.KEY_MOVE_ARMED_UNTIL, 0)

        if (now < armedUntil) {
            // Second tap within the window: execute the move.
            prefs.edit { putLong(Constants.KEY_MOVE_ARMED_UNTIL, 0) }
            val presets = readPresets(prefs)
            if (presets.isEmpty()) return
            val index = prefs.getInt(Constants.KEY_SELECTED_PRESET_INDEX, 0)
            val selected = presets[((index % presets.size) + presets.size) % presets.size]
            startMove(context, selected.heightMm)
        } else {
            // First tap: arm the button and schedule a visual reset.
            prefs.edit { putLong(Constants.KEY_MOVE_ARMED_UNTIL, now + MOVE_ARM_WINDOW_MS) }
            refreshWidget(context)
            handler.postDelayed({ refreshWidget(context) }, MOVE_ARM_WINDOW_MS + 150)
        }
    }

    /** Legacy direct preset tap (kept for compatibility). */
    private fun handleLegacyPresetTap(context: Context, intent: Intent) {
        val heightMm = intent.getIntExtra(EXTRA_PRESET_HEIGHT_MM, -1)
        if (heightMm <= 0) return
        startMove(context, heightMm)
    }

    /** Validates Bluetooth state/device, then starts the move service. */
    private fun startMove(context: Context, heightMm: Int) {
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
        val address = prefs(context).getString(Constants.KEY_DEVICE_ADDRESS, null)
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

    private fun refreshWidget(context: Context) {
        scope.launch { DeskWidget.refresh(context) }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)

    private fun readPresets(prefs: SharedPreferences): List<PresetEntry> {
        return runCatching {
            val json = JSONArray(prefs.getString(Constants.KEY_PRESETS, "[]"))
            (0 until json.length()).map { i ->
                val obj = json.getJSONObject(i)
                PresetEntry(obj.getString("name"), obj.getInt("height"))
            }
        }.getOrDefault(emptyList())
    }
}