/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.core.bluetooth.scales

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.bluetooth.data.ScaleMeasurement
import com.health.openscale.core.bluetooth.data.ScaleUser
import com.health.openscale.core.data.GenderType
import com.health.openscale.core.service.ScannedDeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import java.util.UUID

class BodecoderHandlerTest {
    @Test
    fun `recognizes Bodecoder models`() {
        val handler = BodecoderHandler()

        assertThat(handler.supportFor(device("Bodecoder_CHL818"))).isEqualTo(BodecoderHandler.CHL818_SUPPORT)
        assertThat(handler.supportFor(device("Bodecoder_CHL618"))).isEqualTo(BodecoderHandler.CHL618_SUPPORT)
        assertThat(handler.supportFor(device("BDR_SE208"))).isEqualTo(BodecoderHandler.SE208_SUPPORT)
    }

    @Test
    fun `builds device info command with checksum`() {
        assertThat(BodecoderProtocol.testingDeviceInfo()).asList()
            .isEqualTo(byteArrayOf(0x01, 0, 0x01, 0x31, 0x33).asList())
    }

    @Test
    fun `encodes profile exactly like vendor app`() {
        val user = ScaleUser(bodyHeight = 170f, gender = GenderType.MALE, birthday = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.YEAR, -30)
        }.time)
        val frame = BodecoderProtocol.bodyProfile(user, portable = true)

        assertThat(frame.size).isEqualTo(34)
        assertThat(frame[3]).isEqualTo(0x12)
        assertThat(frame[6]).isEqualTo('E'.code.toByte())
        assertThat(frame[8]).isEqualTo('M'.code.toByte())
        assertThat(frame[9]).isEqualTo(30)
        assertThat(frame[10]).isEqualTo(0xA4.toByte())
        assertThat(frame[11]).isEqualTo(0x06)
    }

    @Test
    fun `portable profile uses vendor female code`() {
        val user = ScaleUser(bodyHeight = 165f, gender = GenderType.FEMALE, birthday = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.YEAR, -28)
        }.time)

        assertThat(BodecoderProtocol.bodyProfile(user, portable = true)[8]).isEqualTo('F'.code.toByte())
        assertThat(BodecoderProtocol.bodyProfile(user, portable = false)[8]).isEqualTo(0x45.toByte())
    }

    @Test
    fun `parses real SE208 result captured on 2026-12-13`() {
        val rely = hex("FF FF 45 FF 01 33 06 AE FF FF FF FF FF FF 01 14 02 23 01 2A 00 8E 00 FA 05 EC 00 1D 02 DD 00 00 00 00 02 4E FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF 03 E8 03 EB 03 E8")
        val result = BodecoderProtocol.parseMeasurement(rely)

        assertThat(result).isNotNull()
        assertThat(result!!.weightKg).isEqualTo(73.3f)
        assertThat(result.bodyFatPercent).isEqualTo(27.6f)
        assertThat(result.bodyWaterPercent).isEqualTo(54.7f)
        assertThat(result.skeletalMusclePercent).isEqualTo(29.8f)
        assertThat(result.visceralFatIndex).isEqualTo(14.2f)
        assertThat(result.bmi).isEqualTo(25.0f)
        assertThat(result.bmrKcal).isEqualTo(1516)
        assertThat(result.boneKg).isEqualTo(2.9f)
    }

    @Test
    fun `reassembles fragmented result`() {
        val reassembler = BodecoderProtocol.Reassembler()
        val frame = response(status = 0x14, rely = byteArrayOf(1, 2, 3, 4))

        assertThat(reassembler.append(frame.copyOfRange(0, 4))).isEmpty()
        val packets = reassembler.append(frame.copyOfRange(4, frame.size))

        assertThat(packets).hasSize(1)
        assertThat(packets.single().status).isEqualTo(0x14)
        assertThat(packets.single().rely.toList()).isEqualTo(listOf<Byte>(1, 2, 3, 4))
        assertThat(packets.single().sumOk).isTrue()
    }

    @Test
    fun `recognizes SE208 status 0x02 as pending without result payload`() {
        val reassembler = BodecoderProtocol.Reassembler()
        val packets = reassembler.append(response(0x02, byteArrayOf()))

        assertThat(packets).hasSize(1)
        assertThat(packets.single().status).isEqualTo(0x02)
        assertThat(packets.single().rely).isEmpty()
        assertThat(BodecoderProtocol.parseMeasurement(packets.single().rely)).isNull()
    }

    @Test
    fun `parses body composition result`() {
        val rely = ByteArray(63)
        put16(rely, 14, 234)
        put16(rely, 16, 567)
        put16(rely, 18, 456)
        put16(rely, 20, 90)
        put16(rely, 22, 225)
        put16(rely, 24, 1650)
        put16(rely, 26, 28)
        put16(rely, 28, 702)

        val result = BodecoderProtocol.parseMeasurement(rely)

        assertThat(result).isNotNull()
        assertThat(result!!.weightKg).isEqualTo(70.2f)
        assertThat(result.bodyFatPercent).isEqualTo(23.4f)
        assertThat(result.bodyWaterPercent).isEqualTo(56.7f)
        assertThat(result.skeletalMusclePercent).isEqualTo(45.6f)
        assertThat(result.bmi).isEqualTo(22.5f)
        assertThat(result.bmrKcal).isEqualTo(1650)
        assertThat(result.boneKg).isEqualTo(2.8f)
    }

    @Test
    fun `SE208 publishes result despite intermediate status and bad checksum frame`() {
        val user = ScaleUser(id = 7, bodyHeight = 170f, gender = GenderType.MALE)
        val callbacks = CapturingCallbacks()
        val transport = CapturingTransport()
        val handler = TestHandler()
        handler.select(BodecoderHandler.SE208_SUPPORT)
        handler.attach(transport, callbacks, InMemorySettings(), FixedDataProvider(user), CoroutineScope(Dispatchers.Unconfined))
        handler.connected(user)
        handler.notification(transport.characteristic, response(0x01, byteArrayOf(1)), user)
        handler.notification(transport.characteristic, response(0x01, byteArrayOf()), user)

        assertThat(transport.payloads.count { it.size == 5 && it[3] == 0x05.toByte() }).isEqualTo(1)
        handler.notification(transport.characteristic, response(0x10, byteArrayOf(0x0E, 0x10)), user)
        assertThat(transport.payloads.count { it.size == 5 && it[3] == 0x05.toByte() }).isEqualTo(1)
        handler.notification(transport.characteristic, response(0x16, byteArrayOf()), user)
        handler.notification(transport.characteristic, response(0x02, byteArrayOf()), user)
        val result = response(0x14, hex("FF FF 45 FF 01 33 06 AE FF FF FF FF FF FF 01 14 02 23 01 2A 00 8E 00 FA 05 EC 00 1D 02 DD 00 00 00 00 02 4E FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF 03 E8 03 EB 03 E8"))
        val corrupt = result.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        handler.notification(transport.characteristic, corrupt, user)
        assertThat(callbacks.published).isEmpty()
        handler.notification(transport.characteristic, result, user)

        assertThat(callbacks.published).hasSize(1)
        assertThat(callbacks.published.single()[com.health.openscale.core.data.MeasurementType.WEIGHT]!!.value).isEqualTo(73.3f)
    }

    private fun device(name: String) = ScannedDeviceInfo(
        name = name,
        address = "00:00:00:00:00:00",
        rssi = -60,
        serviceUuids = emptyList(),
        manufacturerData = null,
    )

    private class TestHandler : BodecoderHandler() {
        fun connected(user: ScaleUser) = super.onConnected(user)
        fun notification(characteristic: UUID, data: ByteArray, user: ScaleUser) =
            super.onNotification(characteristic, data, user)
    }

    private class CapturingCallbacks : ScaleDeviceHandler.Callbacks {
        val published = mutableListOf<ScaleMeasurement>()
        override fun onPublish(measurement: ScaleMeasurement) { published += measurement.snapshot() }
        override fun resolveString(resId: Int, vararg args: Any): String = "res:$resId"
    }

    private class CapturingTransport : ScaleDeviceHandler.Transport {
        val characteristic = UUID.fromString("0000ffb2-0000-1000-8000-00805f9b34fb")
        val payloads = mutableListOf<ByteArray>()
        override fun setNotifyOn(service: UUID, characteristic: UUID) = Unit
        override fun write(service: UUID, characteristic: UUID, payload: ByteArray, withResponse: Boolean) { payloads += payload.copyOf() }
        override fun read(service: UUID, characteristic: UUID) = Unit
        override fun disconnect() = Unit
        override fun hasCharacteristic(service: UUID, characteristic: UUID): Boolean = true
    }

    private class InMemorySettings : ScaleDeviceHandler.DriverSettings {
        override fun getInt(key: String, default: Int): Int = default
        override fun putInt(key: String, value: Int) = Unit
        override fun getString(key: String, default: String?): String? = default
        override fun putString(key: String, value: String) = Unit
        override fun remove(key: String) = Unit
    }

    private class FixedDataProvider(private val user: ScaleUser) : ScaleDeviceHandler.DataProvider {
        override fun currentUser(): ScaleUser = user
        override fun usersForDevice(): List<ScaleUser> = listOf(user)
        override fun lastMeasurementFor(userId: Int): ScaleMeasurement? = null
    }

    private fun response(status: Int, rely: ByteArray): ByteArray {
        val frame = ByteArray(rely.size + 5)
        frame[0] = 0x04
        frame[1] = (rely.size ushr 8).toByte()
        frame[2] = rely.size.toByte()
        rely.copyInto(frame, 3)
        frame[3 + rely.size] = status.toByte()
        frame[frame.lastIndex] = frame.dropLast(1).sumOf { it.toInt() and 0xFF }.toByte()
        return frame
    }

    private fun hex(value: String): ByteArray = value.split(' ')
        .map { it.toInt(16).toByte() }
        .toByteArray()

    private fun put16(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value ushr 8).toByte()
        data[offset + 1] = value.toByte()
    }
}
