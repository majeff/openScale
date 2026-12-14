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
import com.health.openscale.core.bluetooth.data.ScaleUser
import com.health.openscale.core.data.GenderType
import com.health.openscale.core.service.ScannedDeviceInfo
import org.junit.Test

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

    private fun device(name: String) = ScannedDeviceInfo(
        name = name,
        address = "00:00:00:00:00:00",
        rssi = -60,
        serviceUuids = emptyList(),
        manufacturerData = null,
    )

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
