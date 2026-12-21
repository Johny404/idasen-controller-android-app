package com.example.idasencontroller.linak

import java.util.UUID
import kotlin.math.roundToInt

/**
 * Low-level GATT protocol for LINAK desks (e.g. IDASEN).
 *
 * Kotlin port of the low-level helpers from
 * https://github.com/rhyst/linak-controller (`gatt.py`, `util.py`),
 * which is licensed under the MIT License.
 */
object LinakProtocol {

    // --- Services ---
    val SERVICE_CONTROL: UUID = UUID.fromString("99fa0001-338a-1024-8a49-009c0215f78a")
    val SERVICE_DPG: UUID = UUID.fromString("99fa0010-338a-1024-8a49-009c0215f78a")
    val SERVICE_REFERENCE_OUTPUT: UUID = UUID.fromString("99fa0020-338a-1024-8a49-009c0215f78a")
    val SERVICE_REFERENCE_INPUT: UUID = UUID.fromString("99fa0030-338a-1024-8a49-009c0215f78a")

    // --- Characteristics ---
    val CHAR_CONTROL_COMMAND: UUID = UUID.fromString("99fa0002-338a-1024-8a49-009c0215f78a")
    val CHAR_CONTROL_ERROR: UUID = UUID.fromString("99fa0003-338a-1024-8a49-009c0215f78a")
    val CHAR_DPG: UUID = UUID.fromString("99fa0011-338a-1024-8a49-009c0215f78a")
    val CHAR_REFERENCE_OUTPUT: UUID = UUID.fromString("99fa0021-338a-1024-8a49-009c0215f78a")
    val CHAR_REFERENCE_INPUT: UUID = UUID.fromString("99fa0031-338a-1024-8a49-009c0215f78a")

    // --- Control commands (ControlCommandCharacteristic) ---
    const val CMD_MOVE_DOWN = 70
    const val CMD_MOVE_UP = 71
    const val CMD_WAKEUP = 254
    const val CMD_STOP = 255

    // --- DPG commands (DPGDPGCharacteristic) ---
    const val DPG_CMD_GET_CAPABILITIES = 128
    const val DPG_CMD_BASE_OFFSET = 129
    const val DPG_CMD_USER_ID = 134

    /** Header byte used to prefix DPG read/write commands. */
    const val DPG_COMMAND_HEADER = 127

    /** Default period between move-to position commands, in ms (move_command_period = 0.4s). */
    const val DEFAULT_MOVE_COMMAND_PERIOD_MS = 400L

    // --- Payload builders ---

    /** Control command payload: two bytes, command followed by a zero byte. */
    fun controlCommandBytes(command: Int): ByteArray =
        byteArrayOf(command.toByte(), 0)

    /** DPG read-command payload: header(127), command, 0. */
    fun dpgReadCommandBytes(command: Int): ByteArray =
        byteArrayOf(DPG_COMMAND_HEADER.toByte(), command.toByte(), 0)

    /** DPG write-command payload: header(127), command, 0x80, then data. */
    fun dpgWriteCommandBytes(command: Int, data: ByteArray): ByteArray =
        byteArrayOf(DPG_COMMAND_HEADER.toByte(), command.toByte(), 0x80.toByte()) + data

    /**
     * Encodes an internal height value (10ths of a mm) as a
     * little-endian unsigned 16-bit integer (struct "<H").
     */
    fun encodeHeight(value: Int): ByteArray {
        require(value in 0..0xFFFF) { "Height must be an integer between 0 and 65535" }
        return byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte()
        )
    }

    /**
     * Decodes height/speed from a Reference Output payload:
     * little-endian unsigned 16-bit height followed by a signed
     * 16-bit speed (struct "<Hh").
     */
    fun decodeHeightSpeed(data: ByteArray): Pair<Height, Speed> {
        require(data.size >= 4) { "Expected 4 bytes, got ${data.size}" }
        val height = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
        val speedRaw = (data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)
        val speed = speedRaw.toShort().toInt() // signed int16
        return Height(height) to Speed(speed)
    }

    /** Decodes a little-endian unsigned 16-bit integer from two bytes. */
    fun decodeUInt16(data: ByteArray, offset: Int = 0): Int {
        require(data.size >= offset + 2)
        return (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    // --- DPG response validation ---

    fun isValidDpgResponse(response: ByteArray): Boolean =
        response.isNotEmpty() && response[0].toInt() == 0x01

    fun isValidDpgData(data: ByteArray): Boolean =
        data.size >= 2 && (data[1].toInt() and 0xFF) > 0x01

    /** Converts a byte array to a space-separated hex string. */
    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { String.format("%02x", it) }
}

/**
 * Desk height. [value] is the internal height in 10ths of a mm;
 * [baseHeight] is the desk height at its lowest position in mm.
 */
data class Height(val value: Int, var baseHeight: Int = 0) {

    /** Height in mm relative to the floor (internal value converted). */
    val human: Int
        get() = (value / 10.0).roundToInt() + baseHeight

    companion object {
        /** Creates a height from a human-readable mm value. */
        fun fromHuman(heightMm: Int, baseHeightMm: Int): Height =
            Height((heightMm - baseHeightMm) * 10, baseHeightMm)
    }
}

/**
 * Desk speed. [value] is the internal speed in 100ths of a mm/s.
 */
data class Speed(val value: Int) {

    /** Speed in mm/s. */
    val human: Double
        get() = value / 100.0
}

/** Desk capabilities decoded from the DPG capabilities response. */
data class DeskCapabilities(
    val memSize: Int,
    val autoUp: Boolean,
    val autoDown: Boolean,
    val bleAllow: Boolean,
    val hasDisplay: Boolean,
    val hasLight: Boolean
) {
    companion object {
        fun decode(caps: ByteArray): DeskCapabilities? {
            if (caps.size < 2) return null
            val capByte = caps[0].toInt() and 0xFF
            return DeskCapabilities(
                memSize = capByte and 7,
                autoUp = (capByte and 8) != 0,
                autoDown = (capByte and 16) != 0,
                bleAllow = (capByte and 32) != 0,
                hasDisplay = (capByte and 64) != 0,
                hasLight = (capByte and 128) != 0
            )
        }
    }
}