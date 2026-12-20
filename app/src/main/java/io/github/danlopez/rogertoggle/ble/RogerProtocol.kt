package io.github.danlopez.rogertoggle.ble

import java.util.UUID

/**
 * Phonak Roger On BLE protocol: command encoding and status decoding.
 *
 * Pure and stateless. The byte formats below were taken from the official
 * myRogerMic Android app (v1.2.0), not guessed:
 *
 * Commands, written to [COMMAND_CHARACTERISTIC_UUID] without response:
 *   01 <mode> <flags>   switch mic mode (flags: bit0 auto, bit1 multibeam,
 *                       bit2 wide-pointing custom mode, bit3 voice attenuation,
 *                       bit4 standalone auto in MTN)
 *   02 <beams>          redefine Custom Mode 1 beams (not used here)
 *   03 <0|1>            mute mic
 *   04 <0|1>            mute audio input
 *   05 <beams>          set table beams (not used here)
 *   07 <beams>          redefine Custom Mode 2 beams (not used here)
 *
 * Status, read or notified on [STATE_CHARACTERISTIC_UUID], at least 5 bytes:
 *   [0] mic mode id
 *   [1] receiver pairing (bit0 left, bit1 right)
 *   [2] state flags (bit0 paired, bit1 in MTN, bit2 booster, bit5 device on, ...)
 *   [3] mode params (bit0 auto, bit1 multibeam, bit2 mic muted,
 *       bit3 audio input muted, bit7 wide-pointing custom mode)
 *   [4] active beams
 * Roger On 4 (model 056-3038) moves mode params to [4], adds a second params
 * byte at [5] and puts active beams at [6].
 */
object RogerProtocol {

    const val DEVICE_NAME_PREFIX = "Roger"

    val SERVICE_UUID: UUID = UUID.fromString("5a791800-0d19-4fd9-87f9-e934aedbce59")
    val STATE_CHARACTERISTIC_UUID: UUID = UUID.fromString("5a792000-0d19-4fd9-87f9-e934aedbce59")
    val COMMAND_CHARACTERISTIC_UUID: UUID = UUID.fromString("5a792001-0d19-4fd9-87f9-e934aedbce59")

    val DEVICE_INFO_SERVICE_UUID: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    val MODEL_NUMBER_UUID: UUID = UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb")

    const val MODEL_ROGER_ON_4 = "056-3038"

    private const val CMD_SWITCH_MODE: Byte = 0x01
    private const val CMD_MUTE_MIC: Byte = 0x03

    enum class MicMode(val id: Int, val label: String) {
        LAPEL(0, "Lapel"),
        TABLE(1, "Table"),
        POINTING(2, "Pointing"),
        AUDIO_INPUT(3, "Audio input"),
        OMNI(4, "Omni"),
        CUSTOM1(5, "Custom 1"),
        CUSTOM2(6, "Custom 2"),
        WIDE_POINTING(7, "Wide pointing");

        companion object {
            fun fromId(id: Int): MicMode? = entries.firstOrNull { it.id == id }
        }
    }

    /** The two targets this app switches between. */
    enum class Target { POINTING, AUTOMATIC }

    data class RogerStatus(
        val micMode: MicMode,
        val auto: Boolean,
        val micMuted: Boolean,
        val audioInputMuted: Boolean,
        val multiBeam: Boolean,
        val widePointingCustomMode: Boolean,
        val voiceAttenuation: Boolean,
        val standaloneAutoInMtn: Boolean,
        val deviceOn: Boolean,
        val rawHex: String
    ) {
        /** Which of the two targets the device is in, or null for any other manual mode. */
        val target: Target?
            get() = when {
                auto -> Target.AUTOMATIC
                micMode == MicMode.POINTING -> Target.POINTING
                else -> null
            }

        /** Short name for display: "Automatic", or the manual mode's name. */
        val modeLabel: String get() = if (auto) "Automatic" else micMode.label
    }

    private fun bit(b: Byte, n: Int): Boolean = ((b.toInt() shr n) and 1) == 1

    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it) }

    /**
     * Decodes a status payload. [extendedLayout] selects the Roger On 4 layout;
     * it is ignored if the payload is too short to be one.
     */
    fun parseStatus(bytes: ByteArray, extendedLayout: Boolean = false): RogerStatus? {
        if (bytes.size < 5) return null
        val mode = MicMode.fromId(bytes[0].toInt() and 0xFF) ?: return null
        val extended = extendedLayout && bytes.size >= 7
        val params = if (extended) bytes[4] else bytes[3]
        val params2: Byte = if (extended) bytes[5] else 0
        return RogerStatus(
            micMode = mode,
            auto = bit(params, 0),
            multiBeam = bit(params, 1),
            micMuted = bit(params, 2),
            audioInputMuted = bit(params, 3),
            widePointingCustomMode = bit(params, 7),
            voiceAttenuation = extended && bit(params2, 0),
            standaloneAutoInMtn = extended && bit(params2, 1),
            deviceOn = bit(bytes[2], 5),
            rawHex = toHex(bytes)
        )
    }

    fun switchMode(
        mode: MicMode,
        auto: Boolean,
        multiBeam: Boolean = false,
        widePointingCustomMode: Boolean = false,
        voiceAttenuation: Boolean = false,
        standaloneAutoInMtn: Boolean = false
    ): ByteArray {
        var flags = 0
        if (auto) flags = flags or 0x01
        if (multiBeam) flags = flags or 0x02
        if (widePointingCustomMode) flags = flags or 0x04
        if (voiceAttenuation) flags = flags or 0x08
        if (standaloneAutoInMtn) flags = flags or 0x10
        return byteArrayOf(CMD_SWITCH_MODE, mode.id.toByte(), flags.toByte())
    }

    /**
     * Command for one of the two targets. The device's current settings in
     * [current] (multibeam and so on) are carried over so the switch changes
     * nothing else, as the official app does.
     */
    fun switchTo(target: Target, current: RogerStatus?): ByteArray = when (target) {
        Target.POINTING -> switchMode(
            mode = MicMode.POINTING,
            auto = false,
            multiBeam = current?.multiBeam ?: false,
            widePointingCustomMode = current?.widePointingCustomMode ?: false,
            voiceAttenuation = current?.voiceAttenuation ?: false
        )
        Target.AUTOMATIC -> switchMode(
            mode = MicMode.TABLE,
            auto = true,
            multiBeam = current?.multiBeam ?: false,
            widePointingCustomMode = current?.widePointingCustomMode ?: false,
            voiceAttenuation = current?.voiceAttenuation ?: false,
            standaloneAutoInMtn = current?.standaloneAutoInMtn ?: false
        )
    }

    fun muteMic(mute: Boolean): ByteArray = byteArrayOf(CMD_MUTE_MIC, if (mute) 1 else 0)
}
