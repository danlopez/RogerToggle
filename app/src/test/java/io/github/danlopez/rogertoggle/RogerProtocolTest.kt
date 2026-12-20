package io.github.danlopez.rogertoggle

import io.github.danlopez.rogertoggle.ble.RogerProtocol
import io.github.danlopez.rogertoggle.ble.RogerProtocol.MicMode
import io.github.danlopez.rogertoggle.ble.RogerProtocol.Target
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RogerProtocolTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun muteCommands() {
        assertArrayEquals(bytes(0x03, 0x01), RogerProtocol.muteMic(true))
        assertArrayEquals(bytes(0x03, 0x00), RogerProtocol.muteMic(false))
    }

    @Test
    fun switchModeEncodesModeAndFlags() {
        assertArrayEquals(bytes(0x01, 0x02, 0x00), RogerProtocol.switchMode(MicMode.POINTING, auto = false))
        assertArrayEquals(bytes(0x01, 0x01, 0x01), RogerProtocol.switchMode(MicMode.TABLE, auto = true))
        assertArrayEquals(
            bytes(0x01, 0x01, 0x1F),
            RogerProtocol.switchMode(
                MicMode.TABLE, auto = true, multiBeam = true, widePointingCustomMode = true,
                voiceAttenuation = true, standaloneAutoInMtn = true
            )
        )
    }

    @Test
    fun switchToWithNoKnownStatusUsesPlainFlags() {
        assertArrayEquals(bytes(0x01, 0x02, 0x00), RogerProtocol.switchTo(Target.POINTING, null))
        assertArrayEquals(bytes(0x01, 0x01, 0x01), RogerProtocol.switchTo(Target.AUTOMATIC, null))
    }

    @Test
    fun switchToCarriesOverCurrentSettings() {
        // Table, auto on, multibeam on, wide-pointing custom mode on.
        val status = RogerProtocol.parseStatus(bytes(0x01, 0x03, 0x21, 0x83, 0x3F))
        assertNotNull(status)
        assertArrayEquals(bytes(0x01, 0x02, 0x06), RogerProtocol.switchTo(Target.POINTING, status))
        assertArrayEquals(bytes(0x01, 0x01, 0x07), RogerProtocol.switchTo(Target.AUTOMATIC, status))
    }

    @Test
    fun parseStatusStandardLayout() {
        // Pointing, manual, mic muted, device on.
        val s = RogerProtocol.parseStatus(bytes(0x02, 0x01, 0x21, 0x04, 0x01))!!
        assertEquals(MicMode.POINTING, s.micMode)
        assertFalse(s.auto)
        assertTrue(s.micMuted)
        assertFalse(s.audioInputMuted)
        assertTrue(s.deviceOn)
        assertEquals(Target.POINTING, s.target)
        assertEquals("Pointing", s.modeLabel)
        assertEquals("02 01 21 04 01", s.rawHex)
    }

    @Test
    fun parseStatusAutomaticReportsAutomaticWhateverTheUnderlyingMode() {
        val s = RogerProtocol.parseStatus(bytes(0x00, 0x01, 0x21, 0x01, 0x00))!!
        assertEquals(MicMode.LAPEL, s.micMode)
        assertTrue(s.auto)
        assertFalse(s.micMuted)
        assertEquals(Target.AUTOMATIC, s.target)
        assertEquals("Automatic", s.modeLabel)
    }

    @Test
    fun parseStatusOtherManualModeHasNoTarget() {
        val s = RogerProtocol.parseStatus(bytes(0x01, 0x01, 0x21, 0x00, 0x3F))!!
        assertEquals(MicMode.TABLE, s.micMode)
        assertNull(s.target)
        assertEquals("Table", s.modeLabel)
    }

    @Test
    fun parseStatusExtendedLayoutReadsParamsFromByteFour() {
        // Byte 3 has the mute bit set but must be ignored in the extended layout.
        val s = RogerProtocol.parseStatus(bytes(0x02, 0x01, 0x21, 0x04, 0x01, 0x03, 0x01), extendedLayout = true)!!
        assertTrue(s.auto)
        assertFalse(s.micMuted)
        assertTrue(s.voiceAttenuation)
        assertTrue(s.standaloneAutoInMtn)
    }

    @Test
    fun parseStatusExtendedFlagFallsBackWhenPayloadIsShort() {
        val s = RogerProtocol.parseStatus(bytes(0x02, 0x01, 0x21, 0x04, 0x01), extendedLayout = true)!!
        assertTrue(s.micMuted)
        assertFalse(s.auto)
    }

    @Test
    fun parseStatusRejectsShortOrUnknownPayloads() {
        assertNull(RogerProtocol.parseStatus(bytes()))
        assertNull(RogerProtocol.parseStatus(bytes(0x02, 0x01)))
        assertNull(RogerProtocol.parseStatus(bytes(0x63, 0x00, 0x00, 0x00, 0x00)))
    }
}
