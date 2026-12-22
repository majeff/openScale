package com.health.openscale.core.bluetooth.libs

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SinocareGlucoseProtocolTest {
    @Test
    fun decodesEa19HciFrames() {
        listOf(
            "534e0620000c000032",
            "534e0a20000c1a0c140f2b37e1",
            "534e0c2000061a0c140f2b380001df",
            "534e08200005010000002e",
            "534e1420020501020000040001000e0001040001",
        ).forEach { hex ->
            val result = SinocareGlucoseProtocol.decode(hex.hexToByteArray())
            assertThat(result).isInstanceOf(SinocareGlucoseProtocol.DecodeResult.KnownFrame::class.java)
            val frame = (result as SinocareGlucoseProtocol.DecodeResult.KnownFrame).frame
            assertThat(frame.command).isEqualTo(0x20)
            assertThat(listOf(frame.length, frame.length + 3)).contains(hex.length / 2)
            assertThat(frame.raw).isEqualTo(hex.hexToByteArray())
        }
    }

    @Test
    fun rejectsMalformedFrames() {
        assertThat(SinocareGlucoseProtocol.decode("534e".toByteArray())).isInstanceOf(SinocareGlucoseProtocol.DecodeResult.Invalid::class.java)
        assertThat(SinocareGlucoseProtocol.decode("aa4e0620000c000032".hexToByteArray())).isInstanceOf(SinocareGlucoseProtocol.DecodeResult.Invalid::class.java)
        assertThat(SinocareGlucoseProtocol.decode("534e0720000c000032".hexToByteArray())).isInstanceOf(SinocareGlucoseProtocol.DecodeResult.Invalid::class.java)
    }

    private fun String.hexToByteArray(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
