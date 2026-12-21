package com.example.idasencontroller

/** Application-wide constants. */
object Constants {

    // --- SharedPreferences ---
    const val PREFS_NAME = "idasen_prefs"
    const val KEY_DEVICE_NAME = "last_device_name"
    const val KEY_DEVICE_ADDRESS = "last_device_address"
    const val KEY_HEIGHT_MM = "height_mm"
    const val KEY_PRESETS = "presets"

    // --- IDASEN desk height limits (mm) ---
    const val MIN_HEIGHT_MM = 650
    const val MAX_HEIGHT_MM = 1250

    // --- Terminal ---
    /** Maximum number of terminal log lines kept in memory. */
    const val MAX_LOG_ENTRIES = 1000

    // --- BLE scanning ---
    /** Duration of an automatic BLE scan in milliseconds. */
    const val SCAN_TIMEOUT_MS = 10_000L
}