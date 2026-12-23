package com.example.idasencontroller.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.idasencontroller.Constants
import org.json.JSONArray

/** Action broadcast when a widget preset row is tapped. */
const val ACTION_PRESET_TAP = "com.example.idasencontroller.WIDGET_PRESET_TAP"

/** Extra carrying the target height in mm for the preset tap. */
const val EXTRA_PRESET_HEIGHT_MM = "preset_height_mm"

/** Action broadcast when the widget preset selector arrows are tapped. */
const val ACTION_PRESET_ARROW = "com.example.idasencontroller.WIDGET_PRESET_ARROW"

/** Extra carrying the arrow direction (-1 = previous, 1 = next). */
const val EXTRA_ARROW_DIR = "arrow_dir"

/**
 * Action broadcast when the widget move button is tapped. Uses a
 * two-tap confirm: the first tap arms the button, a second tap within
 * the armed window executes the move.
 */
const val ACTION_MOVE_BUTTON = "com.example.idasencontroller.WIDGET_MOVE_BUTTON"

/** How long the move button stays armed after the first tap (ms). */
const val MOVE_ARM_WINDOW_MS = 2_000L

/**
 * Home screen widget for desk control. Shows the device name, a preset
 * selector with arrows (one preset at a time), and a move button that
 * requires two taps within [MOVE_ARM_WINDOW_MS] to prevent accidental
 * moves.
 */
class DeskWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = context.getSharedPreferences(
            Constants.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val deviceName = prefs.getString(Constants.KEY_DEVICE_NAME, null) ?: "No device"
        val presets = readPresets(prefs)
        val selectedIndex = prefs.getInt(Constants.KEY_SELECTED_PRESET_INDEX, 0)
        val armed = System.currentTimeMillis() <
            prefs.getLong(Constants.KEY_MOVE_ARMED_UNTIL, 0)
        val lastHeightMm = prefs.getInt(Constants.KEY_LAST_HEIGHT_MM, -1)
        val lastSpeedMmS = prefs.getFloat(Constants.KEY_LAST_SPEED_MM_S, 0f)

        provideContent {
            DeskWidgetContent(
                deviceName = deviceName,
                presets = presets,
                selectedIndex = selectedIndex,
                armed = armed,
                lastHeightMm = lastHeightMm,
                lastSpeedMmS = lastSpeedMmS
            )
        }
    }

    private fun readPresets(prefs: android.content.SharedPreferences): List<PresetEntry> {
        return runCatching {
            val json = JSONArray(prefs.getString(Constants.KEY_PRESETS, "[]"))
            (0 until json.length()).map { i ->
                val obj = json.getJSONObject(i)
                PresetEntry(obj.getString("name"), obj.getInt("height"))
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        /** Refreshes the widget on the home screen. */
        suspend fun refresh(context: Context) {
            DeskWidget().updateAll(context)
        }
    }
}

/** A single preset shown in the widget selector. */
data class PresetEntry(val name: String, val heightMm: Int)

/** Widget receiver registered in the manifest. */
class DeskWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DeskWidget()
}

/**
 * Widget content: device name header, preset selector with arrows and
 * the two-tap-confirm move button.
 */
@Composable
private fun DeskWidgetContent(
    deviceName: String,
    presets: List<PresetEntry>,
    selectedIndex: Int,
    armed: Boolean,
    lastHeightMm: Int,
    lastSpeedMmS: Float
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xFF111111))
            .padding(8.dp),
        verticalAlignment = Alignment.Vertical.Top
    ) {
        // Device name header so the user knows which desk is controlled.
        // Explicit light colors are required: Glance's default text color
        // resolves dark in the widget context and would be invisible on the
        // dark background.
        Text(
            text = deviceName,
            style = TextStyle(
                fontWeight = FontWeight.Bold,
                color = ColorProvider(Color(0xFF80FF80))
            )
        )

        if (presets.isEmpty()) {
            Text(
                text = "No presets saved",
                style = TextStyle(color = ColorProvider(Color(0xFF808080)))
            )
        } else {
            val context = LocalContext.current
            // Selected preset with wrap-around indexing.
            val selected = presets[((selectedIndex % presets.size) + presets.size) % presets.size]

            Spacer(GlanceModifier.height(4.dp))

            // Preset selector: arrows switch to previous/next preset.
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                ArrowButton(context, direction = -1)
                Text(
                    text = "${selected.name} · ${selected.heightMm} mm",
                    modifier = GlanceModifier.padding(horizontal = 8.dp),
                    style = TextStyle(color = ColorProvider(Color(0xFFFFFFFF)))
                )
                ArrowButton(context, direction = 1)
            }

            Spacer(GlanceModifier.height(8.dp))

            // Move button: first tap arms it (tint turns green), a second
            // tap within the window executes the move.
            val moveIntent = Intent(context, PresetTapReceiver::class.java).apply {
                action = ACTION_MOVE_BUTTON
            }
            val movePendingIntent = PendingIntent.getBroadcast(
                context,
                2,
                moveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            Text(
                text = "Move to",
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(if (armed) Color(0xFF2E7D32) else Color(0xFF333333))
                    .padding(8.dp)
                    // Explicit key avoids collisions with the arrow actions.
                    .clickable(key = "move_button") { movePendingIntent.send() },
                style = TextStyle(
                    color = ColorProvider(Color(0xFFFFFFFF)),
                    fontWeight = if (armed) FontWeight.Bold else FontWeight.Normal
                )
            )

            Spacer(GlanceModifier.height(6.dp))

            // Last known height/speed, updated during moves.
            if (lastHeightMm > 0) {
                Text(
                    text = "Height: $lastHeightMm mm · Speed: " +
                        "${String.format(java.util.Locale.getDefault(), "%.1f", lastSpeedMmS)} mm/s",
                    style = TextStyle(color = ColorProvider(Color(0xFF80FF80)))
                )
            }
        }
    }
}

/** Glance Row/Spacer helpers are not available; use layout equivalents. */
@Composable
private fun ArrowButton(context: Context, direction: Int) {
    val arrowIntent = Intent(context, PresetTapReceiver::class.java).apply {
        action = ACTION_PRESET_ARROW
        putExtra(EXTRA_ARROW_DIR, direction)
    }
    val pendingIntent = PendingIntent.getBroadcast(
        context,
        if (direction < 0) 3 else 4,
        arrowIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    Text(
        text = if (direction < 0) "◀" else "▶",
        modifier = GlanceModifier
            .padding(8.dp)
            // Explicit unique keys: the two arrow calls must not share the
            // default composite-key-hash, or one lambda would overwrite the
            // other and clicks would run the wrong (or no) action.
            .clickable(key = if (direction < 0) "arrow_prev" else "arrow_next") {
                pendingIntent.send()
            },
        style = TextStyle(color = ColorProvider(Color(0xFF80FF80)))
    )
}