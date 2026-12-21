# Idasen Controller (Android)

## TODO List

1. [ ] Added settings menu.
2. [ ] Ability to set theme in settings menu
3. [ ] Ability to Export/Import presets.

An Android app for controlling LINAK desks (e.g. IDASEN standing desk) over Bluetooth Low Energy.

## Features

- BLE scanning for nearby devices, with scan state reflected in the UI (disabled button + progress indicator while scanning)
- Device selection via dropdown, with the last selected device persisted across app restarts (SharedPreferences)
- Height field (mm) with IDASEN height limits enforced (650–1250 mm), persisted across app restarts
- Terminal-style log view at the bottom of the screen with auto-scroll on new entries

## Project Structure

```
app/src/main/java/com/example/idasencontroller/
├── MainActivity.kt          UI (Jetpack Compose), BLE scanning, persistence
└── linak/
    ├── LinakProtocol.kt     Low-level GATT protocol (UUIDs, commands, byte codecs)
    └── LinakDesk.kt         High-level desk control (connect, initialise, moveTo, watch)
```

## Build & Run

- Android Studio (or `./gradlew app:assembleDebug`)
- Min/Target SDK 37, Kotlin, Jetpack Compose (Material 3)
- Requires Bluetooth permissions: `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`

## Reference Code / Attribution

> [!IMPORTANT]
> The LINAK desk control logic in the `linak` package is a Kotlin port of
> **[rhyst/linak-controller](https://github.com/rhyst/linak-controller)** by Richard Hystad,
> which is licensed under the **MIT License** (Copyright (c) 2020).
>
> Ported from:
> - `linak_controller/gatt.py` → `linak/LinakProtocol.kt` (GATT services/characteristics, commands, height/speed codecs)
> - `linak_controller/util.py` → `linak/LinakProtocol.kt` (`Height`, `Speed` types)
> - `linak_controller/desk.py` → `linak/LinakDesk.kt` (desk initialise/wakeup/stop/move_to/watch logic)
>
> The original MIT license and copyright notice are preserved in the source file headers.