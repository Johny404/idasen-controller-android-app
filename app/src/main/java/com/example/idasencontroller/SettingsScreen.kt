package com.example.idasencontroller

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Settings modal bottom sheet with Theme, Terminal customization and
 * Presets (export/import) sections.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    presetCount: Int,
    onThemeSelected: (ThemePreference) -> Unit,
    onTerminalTextChanged: (androidx.compose.ui.graphics.Color) -> Unit,
    onTerminalBackgroundChanged: (androidx.compose.ui.graphics.Color) -> Unit,
    onTerminalTextSizeChanged: (Float) -> Unit,
    onTerminalFontSelected: (TerminalFont) -> Unit,
    onTerminalBufferChanged: (Int) -> Unit,
    onExportPresets: () -> Unit,
    onImportPresets: () -> Unit,
    onDismiss: () -> Unit
) {
    var textSize by remember(settings.terminalTextSize) {
        mutableStateOf(settings.terminalTextSize)
    }
    var bufferInput by remember(settings.terminalBuffer) {
        mutableStateOf(settings.terminalBuffer.toString())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Theme",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            ThemePreference.entries.forEach { theme ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = settings.theme == theme,
                        onClick = { onThemeSelected(theme) }
                    )
                    Text(
                        when (theme) {
                            ThemePreference.SYSTEM -> "System default"
                            ThemePreference.LIGHT -> "Light"
                            ThemePreference.DARK -> "Dark"
                        }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                "Terminal",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Font family
            Text("Font", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalFont.entries.forEach { font ->
                    OutlinedButton(
                        onClick = { onTerminalFontSelected(font) },
                        enabled = settings.terminalFont != font
                    ) {
                        Text(font.label, fontFamily = font.family)
                    }
                }
            }

            // Text size
            Spacer(Modifier.height(8.dp))
            Text("Text size: ${textSize.toInt()}sp", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = textSize,
                onValueChange = {
                    textSize = it
                    onTerminalTextSizeChanged(it)
                },
                valueRange = 8f..24f
            )

            // Colors (simple presets to avoid a full color-picker dependency)
            Spacer(Modifier.height(8.dp))
            Text("Text color", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalColorPresets.forEach { color ->
                    Button(
                        onClick = { onTerminalTextChanged(color) },
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text(
                            "Aa",
                            color = color,
                            fontSize = 16.sp
                        )
                    }
                }
            }

            Text("Background color", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalBgColorPresets.forEach { color ->
                    OutlinedButton(
                        onClick = { onTerminalBackgroundChanged(color) },
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text(
                            "Aa",
                            color = settings.terminalText,
                            fontSize = 16.sp
                        )
                    }
                }
            }

            // Log buffer count
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = bufferInput,
                onValueChange = { input ->
                    val digits = input.filter { it.isDigit() }.take(6)
                    bufferInput = digits
                    digits.toIntOrNull()?.let { parsed ->
                        if (parsed in 1..10000) onTerminalBufferChanged(parsed)
                    }
                },
                label = { Text("Buffered log lines") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            Text(
                "Presets",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "$presetCount preset(s) saved",
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExportPresets,
                    enabled = presetCount > 0
                ) {
                    Text("Export")
                }
                OutlinedButton(onClick = onImportPresets) {
                    Text("Import")
                }
            }
        }
    }
}

/** Simple terminal text color presets. */
private val TerminalColorPresets = listOf(
    androidx.compose.ui.graphics.Color(0xFF80FF80), // green (default)
    androidx.compose.ui.graphics.Color(0xFFFFFFFF), // white
    androidx.compose.ui.graphics.Color(0xFFFFEB3B), // yellow
    androidx.compose.ui.graphics.Color(0xFF64B5F6)  // blue
)

/** Simple terminal background color presets. */
private val TerminalBgColorPresets = listOf(
    androidx.compose.ui.graphics.Color(0xFF111111), // dark gray (default)
    androidx.compose.ui.graphics.Color(0xFF000000), // black
    androidx.compose.ui.graphics.Color(0xFF1B2638), // navy
    androidx.compose.ui.graphics.Color(0xFFF5F5F5)  // light gray
)