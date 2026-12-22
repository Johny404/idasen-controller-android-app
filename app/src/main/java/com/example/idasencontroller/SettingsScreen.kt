package com.example.idasencontroller

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The three settings sub-pages reachable from the settings home page. */
enum class SettingsSection { THEME, TERMINAL, PRESETS }

/** Callback bundle shared by all settings sub-pages. */
data class SettingsCallbacks(
    val onThemeSelected: (ThemePreference) -> Unit,
    val onTerminalTextChanged: (Color) -> Unit,
    val onTerminalBackgroundChanged: (Color) -> Unit,
    val onTerminalTextSizeChanged: (Float) -> Unit,
    val onTerminalFontSelected: (TerminalFont) -> Unit,
    val onTerminalBufferChanged: (Int) -> Unit,
    val onExportPresets: () -> Unit,
    val onImportPresets: () -> Unit,
    val onExportClipboard: () -> Unit,
    val onImportClipboard: () -> Unit
)

/**
 * Full-screen settings page. Shows the home page with three items
 * (Theme, Terminal, Export/Import); tapping an item opens its own page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    presetCount: Int,
    callbacks: SettingsCallbacks,
    onBack: () -> Unit
) {
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }

    // System back button returns to the settings home page first.
    BackHandler(enabled = section != null) {
        section = null
    }

    when (section) {
        null -> SettingsHomePage(
            onSectionClick = { section = it },
            onBack = onBack
        )
        SettingsSection.THEME -> ThemeSettingsPage(
            settings = settings,
            onThemeSelected = callbacks.onThemeSelected,
            onBack = { section = null }
        )
        SettingsSection.TERMINAL -> TerminalSettingsPage(
            settings = settings,
            callbacks = callbacks,
            onBack = { section = null }
        )
        SettingsSection.PRESETS -> PresetsSettingsPage(
            presetCount = presetCount,
            callbacks = callbacks,
            onBack = { section = null }
        )
    }
}

/** Settings home page listing the three sections. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsHomePage(
    onSectionClick: (SettingsSection) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SettingsListItem(
                icon = Icons.Default.Settings,
                title = "Theme",
                subtitle = "Choose System, Light or Dark",
                onClick = { onSectionClick(SettingsSection.THEME) }
            )
            SettingsListItem(
                icon = Icons.Default.Info,
                title = "Terminal",
                subtitle = "Font, colors, text size and log buffer",
                onClick = { onSectionClick(SettingsSection.TERMINAL) }
            )
            SettingsListItem(
                icon = Icons.Default.Share,
                title = "Export/Import",
                subtitle = "Share or restore presets",
                onClick = { onSectionClick(SettingsSection.PRESETS) }
            )
        }
    }
}

/** A single clickable row on the settings home page. */
@Composable
private fun SettingsListItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    )
}

/** Theme sub-page: System / Light / Dark selection. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeSettingsPage(
    settings: AppSettings,
    onThemeSelected: (ThemePreference) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Theme") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
        }
    }
}

/** Terminal sub-page: font, text size, colors and log buffer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalSettingsPage(
    settings: AppSettings,
    callbacks: SettingsCallbacks,
    onBack: () -> Unit
) {
    var textSize by rememberSaveable(settings.terminalTextSize) {
        mutableStateOf(settings.terminalTextSize)
    }
    var bufferInput by rememberSaveable(settings.terminalBuffer) {
        mutableStateOf(settings.terminalBuffer.toString())
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Terminal") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Font family
            Text("Font", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalFont.entries.forEach { font ->
                    androidx.compose.material3.OutlinedButton(
                        onClick = { callbacks.onTerminalFontSelected(font) },
                        enabled = settings.terminalFont != font
                    ) {
                        Text(font.label)
                    }
                }
            }

            // Text size
            Spacer(Modifier.height(8.dp))
            Text("Text size: ${textSize.toInt()}sp", style = MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.Slider(
                value = textSize,
                onValueChange = {
                    textSize = it
                    callbacks.onTerminalTextSizeChanged(it)
                },
                valueRange = 8f..24f
            )

            // Colors (simple presets to avoid a full color-picker dependency)
            Spacer(Modifier.height(8.dp))
            Text("Text color", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalColorPresets.forEach { color ->
                    androidx.compose.material3.Button(
                        onClick = { callbacks.onTerminalTextChanged(color) },
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text("Aa", color = color, fontSize = 16.sp)
                    }
                }
            }

            Text("Background color", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalBgColorPresets.forEach { color ->
                    androidx.compose.material3.OutlinedButton(
                        onClick = { callbacks.onTerminalBackgroundChanged(color) },
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text("Aa", color = settings.terminalText, fontSize = 16.sp)
                    }
                }
            }

            // Log buffer count
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.OutlinedTextField(
                value = bufferInput,
                onValueChange = { input ->
                    val digits = input.filter { it.isDigit() }.take(6)
                    bufferInput = digits
                    digits.toIntOrNull()?.let { parsed ->
                        if (parsed in 1..10000) callbacks.onTerminalBufferChanged(parsed)
                    }
                },
                label = { Text("Buffered log lines") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Export/Import sub-page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetsSettingsPage(
    presetCount: Int,
    callbacks: SettingsCallbacks,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Export/Import") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "$presetCount preset(s) saved",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(
                    onClick = callbacks.onExportPresets,
                    enabled = presetCount > 0
                ) {
                    Text("Export")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = callbacks.onImportPresets
                ) {
                    Text("Import")
                }
            }

            Text(
                "Clipboard",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(
                    onClick = callbacks.onExportClipboard,
                    enabled = presetCount > 0
                ) {
                    Text("Copy to clipboard")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = callbacks.onImportClipboard
                ) {
                    Text("Paste from clipboard")
                }
            }
        }
    }
}

/** Simple terminal text color presets. */
private val TerminalColorPresets = listOf(
    Color(0xFF80FF80), // green (default)
    Color(0xFFFFFFFF), // white
    Color(0xFFFFEB3B), // yellow
    Color(0xFF64B5F6)  // blue
)

/** Simple terminal background color presets. */
private val TerminalBgColorPresets = listOf(
    Color(0xFF111111), // dark gray (default)
    Color(0xFF000000), // black
    Color(0xFF1B2638), // navy
    Color(0xFFF5F5F5)  // light gray
)