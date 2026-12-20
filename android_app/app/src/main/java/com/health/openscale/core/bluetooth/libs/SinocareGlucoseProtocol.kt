package com.health.openscale.core.bluetooth.libs

import java.util.UUID

object SinocareGlucoseProtocol {
    const val SERVICE_FFB0 = "0000ffb0-0000-1000-8000-00805f9b34fb"
    const val WRITE_FFB1 = "0000ffb1-0000-1000-8000-00805f9b34fb"
    const val NOTIFY_FFB2 = "0000ffb2-0000-1000-8000-00805f9b34fb"

    val serviceUuid: UUID = UUID.fromString(SERVICE_FFB0)
    val writeUuid: UUID = UUID.fromString(WRITE_FFB1)
    val notifyUuid: UUID = UUID.fromString(NOTIFY_FFB2)

    data class Frame(
        val command: Int,
        val flags: Int,
        val payload: ByteArray,
        val checksum: Int,
        val raw: ByteArray,
    ) {
        val length: Int get() = raw[2].toInt() and 0xff
    }

    sealed class DecodeResult {
        data class KnownFrame(val frame: Frame) : DecodeResult()
        data class Invalid(val reason: String) : DecodeResult()
    }

    fun decode(data: ByteArray): DecodeResult {
        if (data.size < 7) return DecodeResult.Invalid("SN frame is too short")
        if (data[0] != 0x53.toByte() || data[1] != 0x4e.toByte()) {
            return DecodeResult.Invalid("Missing SN frame header")
        }
        val declaredLength = data[2].toInt() and 0xff
        if (declaredLength != data.size && declaredLength + 3 != data.size) {
            return DecodeResult.Invalid("SN frame length mismatch: declared=$declaredLength actual=${data.size}")
        }
        return DecodeResult.KnownFrame(
            Frame(
                command = data[3].toInt() and 0xff,
                flags = data[4].toInt() and 0xff,
                payload = data.copyOfRange(5, data.lastIndex),
                checksum = data.last().toInt() and 0xff,
                raw = data.copyOf(),
            )
        )
    }
}
