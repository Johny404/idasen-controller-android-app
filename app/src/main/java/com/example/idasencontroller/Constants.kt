package com.example.idasencontroller

/** Application-wide constants. */
object Constants {

    // --- SharedPreferences ---
    const val PREFS_NAME = "idasen_prefs"
    const val KEY_DEVICE_NAME = "last_device_name"
    const val KEY_DEVICE_ADDRESS = "last_device_address"
    const val KEY_HEIGHT_MM = "height_mm"
    const val KEY_PRESETS = "presets"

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