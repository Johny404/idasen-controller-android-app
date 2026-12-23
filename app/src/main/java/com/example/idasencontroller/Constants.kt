package com.example.idasencontroller

/** Application-wide constants. */
object Constants {

    // --- SharedPreferences ---
    const val PREFS_NAME = "idasen_prefs"
    const val KEY_DEVICE_NAME = "last_device_name"
    const val KEY_DEVICE_ADDRESS = "last_device_address"
    const val KEY_HEIGHT_MM = "height_mm"
    const val KEY_PRESETS = "presets"

    // --- Widget ---
    /** Index of the preset currently selected in the widget. */
    const val KEY_SELECTED_PRESET_INDEX = "widget_selected_preset_index"
    /** Timestamp (ms) until which the widget move button is armed. */
    const val KEY_MOVE_ARMED_UNTIL = "widget_move_armed_until"

    /** Last reported desk height in mm (updated during moves). */
    const val KEY_LAST_HEIGHT_MM = "last_height_mm"

    /** Last reported desk speed in mm/s (updated during moves). */
    const val KEY_LAST_SPEED_MM_S = "last_speed_mm_s"

    // --- Settings ---
    /** Theme preference: system, light, or dark. */
    const val KEY_THEME = "settings_theme"
    /** Terminal text color as ARGB int. */
    const val KEY_TERMINAL_TEXT_COLOR = "settings_terminal_text_color"
    /** Terminal background color as ARGB int. */
    const val KEY_TERMINAL_BG_COLOR = "settings_terminal_bg_color"
    /** Terminal text size in sp. */
    const val KEY_TERMINAL_TEXT_SIZE = "settings_terminal_text_size"
    /** Terminal font family name (Default, Serif, Monospace, Cursive). */
    const val KEY_TERMINAL_FONT = "settings_terminal_font"
    /** Maximum number of buffered terminal log lines. */
    const val KEY_TERMINAL_BUFFER = "settings_terminal_buffer"

    // --- IDASEN desk height limits (mm, floor-referenced) ---
    // The desk reports heights relative to its base (620mm at lowest,
    // 1270mm at highest per LINAK spec), so these are the usable limits.
    const val MIN_HEIGHT_MM = 650
    const val MAX_HEIGHT_MM = 1250

    // --- LINAK desk base height (mm, floor-referenced) ---
    // The desk reports heights relative to its base position. The LINAK
    // spec default is 620mm, but desks that do not report a base offset
    // (the base offset command returns 0) use MIN_HEIGHT_MM as the base.
    const val DESK_BASE_HEIGHT_MM = 620

    /** Fallback base height for desks that do not report their base offset. */
    const val DESK_BASE_HEIGHT_FALLBACK_MM = MIN_HEIGHT_MM

    // --- Terminal ---
    /** Maximum number of terminal log lines kept in memory. */
    const val MAX_LOG_ENTRIES = 1000

    // --- BLE scanning ---
    /** Duration of an automatic BLE scan in milliseconds. */
    const val SCAN_TIMEOUT_MS = 10_000L
}