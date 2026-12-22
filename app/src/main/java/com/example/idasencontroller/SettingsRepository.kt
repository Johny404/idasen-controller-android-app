package com.example.idasencontroller

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User-selectable app theme. */
enum class ThemePreference { SYSTEM, LIGHT, DARK }

/** Terminal font choices offered in the settings menu. */
enum class TerminalFont(val label: String, val family: FontFamily) {
    DEFAULT("Default", FontFamily.Default),
    MONOSPACE("Monospace", FontFamily.Monospace),
    SERIF("Serif", FontFamily.Serif),
    CURSIVE("Cursive", FontFamily.Cursive)
}

/**
 * Centralized settings persistence backed by SharedPreferences.
 *
 * Exposes an immutable [AppSettings] snapshot via [settings]; any change
 * updates the StateFlow so the UI recomposes with the new values.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())

    /** Reactive snapshot of the current settings. */
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun setTheme(theme: ThemePreference) {
        prefs.edit { putString(Constants.KEY_THEME, theme.name) }
        refresh()
    }

    fun setTerminalText(color: Color) {
        prefs.edit { putInt(Constants.KEY_TERMINAL_TEXT_COLOR, color.toArgb()) }
        refresh()
    }

    fun setTerminalBackground(color: Color) {
        prefs.edit { putInt(Constants.KEY_TERMINAL_BG_COLOR, color.toArgb()) }
        refresh()
    }

    fun setTerminalTextSize(sp: Float) {
        prefs.edit { putFloat(Constants.KEY_TERMINAL_TEXT_SIZE, sp) }
        refresh()
    }

    fun setTerminalFont(font: TerminalFont) {
        prefs.edit { putString(Constants.KEY_TERMINAL_FONT, font.name) }
        refresh()
    }

    fun setTerminalBuffer(entries: Int) {
        prefs.edit { putInt(Constants.KEY_TERMINAL_BUFFER, entries) }
        refresh()
    }

    private fun refresh() {
        _settings.value = load()
    }

    private fun load(): AppSettings = AppSettings(
        theme = runCatching {
            ThemePreference.valueOf(prefs.getString(Constants.KEY_THEME, ThemePreference.SYSTEM.name)!!)
        }.getOrDefault(ThemePreference.SYSTEM),
        terminalText = Color(prefs.getInt(Constants.KEY_TERMINAL_TEXT_COLOR, DEFAULT_TERMINAL_TEXT)),
        terminalBackground = Color(prefs.getInt(Constants.KEY_TERMINAL_BG_COLOR, DEFAULT_TERMINAL_BG)),
        terminalTextSize = prefs.getFloat(Constants.KEY_TERMINAL_TEXT_SIZE, DEFAULT_TERMINAL_SIZE),
        terminalFont = runCatching {
            TerminalFont.valueOf(prefs.getString(Constants.KEY_TERMINAL_FONT, TerminalFont.MONOSPACE.name)!!)
        }.getOrDefault(TerminalFont.MONOSPACE),
        terminalBuffer = prefs.getInt(Constants.KEY_TERMINAL_BUFFER, Constants.MAX_LOG_ENTRIES)
    )

    companion object {
        /** Defaults matching the previous hardcoded terminal styling. */
        const val DEFAULT_TERMINAL_TEXT = 0xFF80FF80.toInt()
        const val DEFAULT_TERMINAL_BG = 0xFF111111.toInt()
        const val DEFAULT_TERMINAL_SIZE = 12f
    }
}

/** Immutable snapshot of all user settings. */
data class AppSettings(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val terminalText: Color = Color(0xFF80FF80),
    val terminalBackground: Color = Color(0xFF111111),
    val terminalTextSize: Float = 12f,
    val terminalFont: TerminalFont = TerminalFont.MONOSPACE,
    val terminalBuffer: Int = Constants.MAX_LOG_ENTRIES
)