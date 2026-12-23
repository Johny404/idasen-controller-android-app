package com.example.idasencontroller.widget

import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.content.edit
import com.example.idasencontroller.Constants
import com.example.idasencontroller.linak.DeskConnector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * Foreground service that performs a desk move requested from the widget.
 *
 * Connects via [DeskConnector], moves to the requested height, disconnects
 * and stops itself. A progress notification is shown while running and a
 * result notification afterwards.
 */
class DeskMoveService : android.app.Service(), CoroutineScope {

    private val job = SupervisorJob()
    override val coroutineContext: CoroutineContext = Dispatchers.Main + job

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val heightMm = intent?.getIntExtra(EXTRA_PRESET_HEIGHT_MM, -1) ?: -1
        if (heightMm <= 0) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        // Show the ongoing progress notification while the move runs.
        startForeground(
            DeskNotifications.MOVE_NOTIFICATION_ID,
            DeskNotifications.progress(this, heightMm),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )

        launch {
            var desk: com.example.idasencontroller.linak.LinakDesk? = null
            try {
                val adapter = (getSystemService(BLUETOOTH_SERVICE)
                    as BluetoothManager).adapter
                val prefs = getSharedPreferences(
                    Constants.PREFS_NAME,
                    MODE_PRIVATE
                )
                val device = com.example.idasencontroller.BleDevice(
                    name = prefs.getString(Constants.KEY_DEVICE_NAME, "Desk") ?: "Desk",
                    address = prefs.getString(Constants.KEY_DEVICE_ADDRESS, null)
                        ?: throw IllegalStateException("No device saved")
                )
                desk = DeskConnector.connect(
                    adapter = adapter,
                    context = applicationContext,
                    device = device,
                    onHeightSpeed = { height, speed ->
                        // Persist the latest values so the widget can show
                        // height/speed below the move button.
                        getSharedPreferences(
                            Constants.PREFS_NAME,
                            MODE_PRIVATE
                        ).edit {
                            putInt(Constants.KEY_LAST_HEIGHT_MM, height.human)
                            putFloat(Constants.KEY_LAST_SPEED_MM_S, speed.human.toFloat())
                        }
                    }
                )
                desk.moveTo(heightMm)
                    .onSuccess {
                        DeskNotifications.result(
                            this@DeskMoveService,
                            "Desk moved",
                            "Moved to ${heightMm} mm"
                        )
                    }
                    .onFailure {
                        DeskNotifications.result(
                            this@DeskMoveService,
                            "Move failed",
                            it.message ?: "Unknown error"
                        )
                    }
            } catch (e: Exception) {
                DeskNotifications.result(
                    this@DeskMoveService,
                    "Move failed",
                    e.message ?: "Unknown error"
                )
            } finally {
                desk?.disconnect()
                // Refresh the widget so the height/speed display updates.
                launch { DeskWidget.refresh(applicationContext) }
                stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job.cancel()
        super.onDestroy()
    }
}