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

import com.health.openscale.core.bluetooth.data.ScaleMeasurement
import com.health.openscale.core.bluetooth.data.ScaleUser
import com.health.openscale.core.data.Kcal
import com.health.openscale.core.data.Kg
import com.health.openscale.core.data.MeasurementType
import com.health.openscale.core.data.Percent
import com.health.openscale.core.service.ScannedDeviceInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

open class BodecoderHandler : ScaleDeviceHandler() {
    internal enum class Model { CHL818, PORTABLE }

    private val service = uuid16(0xFFB0)
    private val characteristic = uuid16(0xFFB2)
    private val reassembler = BodecoderProtocol.Reassembler()
    private var step = Step.IDLE
    private var timeoutJob: Job? = null
    private var poleJob: Job? = null
    private var resultPublished = false

    override val models = listOf(CHL818_SUPPORT, SE208_SUPPORT, CHL618_SUPPORT)

    override fun supportFor(device: ScannedDeviceInfo): DeviceSupport? {
        val name = device.name.trim().uppercase(Locale.ROOT)
        return when {
            name.contains("BODECODER_CHL818") -> CHL818_SUPPORT
            name.contains("BODECODER_CHL618") -> CHL618_SUPPORT
            name.contains("BDR_SE208") || name == "SE208" -> SE208_SUPPORT
            name.contains("BODECODER") && device.serviceUuids.contains(service) ->
                if (name.contains("818")) CHL818_SUPPORT else SE208_SUPPORT
            else -> null
        }
    }

    override fun onConnected(user: ScaleUser) {
        resetSession()
        setNotifyOn(service, characteristic)
        send(BodecoderProtocol.testingDeviceInfo(), "device info")
        step = Step.DEVICE_INFO
        armTimeout(10_000, "device info")
    }

    override fun onNotification(characteristic: UUID, data: ByteArray, user: ScaleUser) {
        if (characteristic != this.characteristic) return
        logD("Bodecoder notify ${data.toHexPreview(data.size)}")
        reassembler.append(data).forEach { packet -> process(packet, user) }
    }

    override fun onDisconnected() {
        resetSession()
    }

    private fun process(packet: BodecoderProtocol.Packet, user: ScaleUser) {
        logD("Bodecoder packet status=0x%02X rely=%d checksum=%s".format(packet.status, packet.rely.size, packet.sumOk))
        if (!packet.sumOk) {
            logE("Bodecoder checksum failed for status 0x%02X; keeping the active session".format(packet.status))
            return
        }
        if (step != Step.IDLE && isPortable() && packet.status == STATUS_RESULT) {
            processResult(packet, user)
            return
        }
        when (step) {
            Step.DEVICE_INFO -> when {
                packet.status == STATUS_OK -> {
                    step = Step.PROFILE
                    send(BodecoderProtocol.bodyProfile(user, portable = isPortable()), "profile")
                    armTimeout(35_000, "profile")
                }
                isPortable() && isWeightStatus(packet.status) -> logIntermediate(packet)
                else -> fail("device info", packet.status)
            }

            Step.PROFILE -> when {
                packet.status == STATUS_OK -> {
                    if (isPortable()) {
                        step = Step.BIA_START
                        send(BodecoderProtocol.testingBia(), "BIA start")
                        armTimeout(15_000, "BIA start")
                    } else {
                        step = Step.WEIGHT_START
                        armTimeout(30_000, "weight start")
                    }
                }
                isPortable() && isWeightStatus(packet.status) -> logIntermediate(packet)
                else -> fail("profile", packet.status)
            }

            Step.WEIGHT_START -> when (packet.status) {
                STATUS_ZEROING -> armTimeout(30_000, "zeroing")
                STATUS_WEIGHT_STARTED -> {
                    step = Step.WEIGHT
                    armTimeout(30_000, "weight")
                }
                else -> fail("weight start", packet.status)
            }

            Step.WEIGHT -> when (packet.status) {
                STATUS_LIVE_WEIGHT -> logD("live weight=${BodecoderProtocol.parseWeight(packet.rely)} kg")
                STATUS_WEIGHT_READING -> {
                    step = Step.WEIGHT_FINAL
                    armTimeout(30_000, "final weight")
                }
                else -> fail("weight", packet.status)
            }

            Step.WEIGHT_FINAL -> if (packet.status == STATUS_WEIGHT_FINAL) {
                step = Step.POLE
                armTimeout(35_000, "hand electrodes")
                poleJob = scope.launch {
                    delay(9_000)
                    if (step == Step.POLE) send(BodecoderProtocol.connectPole(), "connect hand electrodes")
                }
            } else fail("final weight", packet.status)

            Step.POLE -> if (packet.status == STATUS_OK) {
                step = Step.BIA_START
                send(BodecoderProtocol.testingBia(), "BIA start")
                armTimeout(30_000, "BIA start")
            } else fail("hand electrodes", packet.status)

            Step.BIA_START -> when {
                packet.status == STATUS_BIA_STARTED -> {
                    timeoutJob?.cancel()
                    scope.launch {
                        delay(if (isPortable()) 4_000 else 0)
                        if (step == Step.BIA_START) {
                            step = Step.RESULT
                            armTimeout(if (isPortable()) 60_000 else 20_000, "BIA result")
                        }
                    }
                }
                packet.status == STATUS_RESULT -> processResult(packet, user)
                // 原廠 Bodecoder 3.0.4 的 SE208 狀態機會忽略 0x02 而不重送或切換狀態。
                // 此處將它視為非終止的等待狀態，使延遲的 0x14 結果仍可被處理。
                isPortable() && packet.status == STATUS_RESULT_PENDING -> {
                    logD("BIA result pending (status 0x02); keeping the session open")
                    armTimeout(60_000, "BIA result")
                }
                isPortable() && isWeightStatus(packet.status) -> logIntermediate(packet)
                else -> fail("BIA start", packet.status)
            }

            Step.RESULT -> when {
                packet.status == STATUS_RESULT -> processResult(packet, user)
                isPortable() && isWeightStatus(packet.status) -> logIntermediate(packet)
                // 0x02 的處理理由同上方 Step.BIA_START。
                isPortable() && packet.status == STATUS_RESULT_PENDING -> {
                    logD("BIA result pending (status 0x02); keeping the result window open")
                    armTimeout(60_000, "BIA result")
                }
                else -> fail("result", packet.status)
            }

            Step.IDLE -> Unit
        }
    }

    private fun processResult(packet: BodecoderProtocol.Packet, user: ScaleUser) {
        cancelTimers()
        val result = BodecoderProtocol.parseMeasurement(packet.rely)
        if (result == null) {
            logE("invalid Bodecoder result length=${packet.rely.size}")
            fail("result", packet.status)
            return
        }
        publishResult(user, result)
        if (isPortable()) {
            send(BodecoderProtocol.testingExit(), "measurement exit")
        } else {
            sendModificationTime()
        }
        step = Step.IDLE
        scope.launch {
            delay(300)
            requestDisconnect()
        }
    }

    private fun logIntermediate(packet: BodecoderProtocol.Packet) {
        val weight = BodecoderProtocol.parseWeight(packet.rely)
        if (weight >= 1f) logD("intermediate weight=$weight kg status=0x%02X".format(packet.status))
        else logD("intermediate status=0x%02X".format(packet.status))
    }

    private fun isWeightStatus(status: Int) = status in setOf(
        STATUS_WEIGHT_READING,
        STATUS_LIVE_WEIGHT,
        STATUS_ZEROING,
        STATUS_WEIGHT_STARTED,
        STATUS_WEIGHT_FINAL,
    )

    private fun publishResult(user: ScaleUser, result: BodecoderProtocol.Measurement) {
        if (resultPublished) return
        resultPublished = true
        publish(ScaleMeasurement(userId = user.id, dateTime = Date()).apply {
            this[MeasurementType.WEIGHT] = Kg(result.weightKg)
            this[MeasurementType.BODY_FAT] = Percent(result.bodyFatPercent)
            this[MeasurementType.WATER] = Percent(result.bodyWaterPercent)
            this[MeasurementType.MUSCLE] = Percent(result.skeletalMusclePercent)
            this[MeasurementType.VISCERAL_FAT] = result.visceralFatIndex
            this[MeasurementType.BMI] = result.bmi
            this[MeasurementType.BMR] = Kcal(result.bmrKcal.toFloat())
            this[MeasurementType.BONE] = Kg(result.boneKg)
        })
    }

    private fun sendModificationTime() {
        val now = Calendar.getInstance()
        send(BodecoderProtocol.modificationTime(
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH) + 1,
            now.get(Calendar.DAY_OF_MONTH),
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE),
            now.get(Calendar.SECOND),
        ), "time sync")
    }

    private fun send(payload: ByteArray, label: String) {
        logD("Bodecoder send $label len=${payload.size} ${payload.toHexPreview(payload.size)}")
        if (payload.size <= MAX_WRITE_BYTES) {
            writeTo(service, characteristic, payload, withResponse = false)
            return
        }
        payload.asList().chunked(MAX_WRITE_BYTES).forEachIndexed { index, chunk ->
            val bytes = chunk.toByteArray()
            logD("Bodecoder send $label chunk=${index + 1} len=${bytes.size}")
            writeTo(service, characteristic, bytes, withResponse = false)
        }
    }

    private fun armTimeout(ms: Long, label: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(ms)
            if (step != Step.IDLE) {
                logE("Bodecoder timeout: $label at $step")
                if (isPortable()) send(BodecoderProtocol.testingExit(), "measurement exit")
                else sendModificationTime()
                step = Step.IDLE
                requestDisconnect()
            }
        }
    }

    private fun fail(label: String, status: Int) {
        logE("Bodecoder unexpected status 0x%02X during $label".format(status))
        step = Step.IDLE
        cancelTimers()
        if (isPortable()) send(BodecoderProtocol.testingExit(), "measurement exit")
        else sendModificationTime()
        scope.launch {
            delay(300)
            requestDisconnect()
        }
    }

    private fun resetSession() {
        cancelTimers()
        reassembler.reset()
        step = Step.IDLE
        resultPublished = false
    }

    private fun cancelTimers() {
        timeoutJob?.cancel()
        timeoutJob = null
        poleJob?.cancel()
        poleJob = null
    }

    private fun isPortable(): Boolean = model != CHL818_SUPPORT

    private enum class Step {
        IDLE, DEVICE_INFO, PROFILE, WEIGHT_START, WEIGHT, WEIGHT_FINAL, POLE, BIA_START, RESULT
    }

    companion object {
        private const val MAX_WRITE_BYTES = 20
        private const val STATUS_OK = 0x01
        private const val STATUS_WEIGHT_READING = 0x03
        private const val STATUS_LIVE_WEIGHT = 0x10
        private const val STATUS_ZEROING = 0x11
        private const val STATUS_WEIGHT_STARTED = 0x12
        private const val STATUS_WEIGHT_FINAL = 0x13
        private const val STATUS_RESULT = 0x14
        private const val STATUS_BIA_STARTED = 0x16
        private const val STATUS_RESULT_PENDING = 0x02

        private val CAPABILITIES = setOf(
            DeviceCapability.BODY_COMPOSITION,
            DeviceCapability.LIVE_WEIGHT_STREAM,
            DeviceCapability.TIME_SYNC,
            DeviceCapability.USER_SYNC,
        )

        val CHL818_SUPPORT = DeviceSupport(
            id = "bodecoder.chl818",
            displayName = "Bodecoder CHL818",
            capabilities = CAPABILITIES,
            implemented = CAPABILITIES,
            tuningProfile = TuningProfile.Conservative,
        )
        val CHL618_SUPPORT = DeviceSupport(
            id = "bodecoder.chl618",
            displayName = "Bodecoder CHL618",
            capabilities = CAPABILITIES,
            implemented = CAPABILITIES,
            tuningProfile = TuningProfile.Conservative,
        )
        val SE208_SUPPORT = DeviceSupport(
            id = "bodecoder.se208",
            displayName = "Bodecoder SE208 / BDR_SE208",
            capabilities = CAPABILITIES,
            implemented = CAPABILITIES,
            tuningProfile = TuningProfile.Conservative,
        )
    }
}

internal object BodecoderProtocol {
    data class Packet(val rely: ByteArray, val status: Int, val sumOk: Boolean)

    data class Measurement(
        val weightKg: Float,
        val bodyFatPercent: Float,
        val bodyWaterPercent: Float,
        val skeletalMusclePercent: Float,
        val visceralFatIndex: Float,
        val bmi: Float,
        val bmrKcal: Int,
        val boneKg: Float,
    )

    fun testingDeviceInfo(): ByteArray = build(byteArrayOf(0x31))
    fun testingBia(): ByteArray = build(byteArrayOf(0x05))
    fun testingExit(): ByteArray = build(byteArrayOf(0x11))
    fun connectPole(): ByteArray = build(byteArrayOf(0x2C))

    fun bodyProfile(user: ScaleUser, portable: Boolean): ByteArray {
        val payload = ByteArray(30) { 0xFF.toByte() }
        payload[0] = 0x12
        payload[3] = if (user.isAsian) 'E'.code.toByte() else 'W'.code.toByte()
        payload[5] = if (user.gender.isMale()) 'M'.code.toByte() else if (portable) 'F'.code.toByte() else 0x45
        payload[6] = user.age.coerceIn(0, 255).toByte()
        val height = (user.bodyHeight * 10).toInt().coerceIn(0, 0xFFFF)
        payload[7] = (height and 0xFF).toByte()
        payload[8] = (height ushr 8).toByte()
        return build(payload)
    }

    fun modificationTime(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): ByteArray =
        build(byteArrayOf(
            0x11,
            (year - 1900).toByte(),
            month.toByte(),
            day.toByte(),
            hour.toByte(),
            minute.toByte(),
            second.toByte(),
            0xFF.toByte(),
        ))

    fun parseWeight(rely: ByteArray): Float = if (rely.size >= 2) be16(rely, 0) / 10f else 0f

    fun parseMeasurement(rely: ByteArray): Measurement? {
        if (rely.size < 63) return null
        return Measurement(
            weightKg = be16(rely, 28) / 10f,
            bodyFatPercent = be16(rely, 14) / 10f,
            bodyWaterPercent = be16(rely, 16) / 10f,
            skeletalMusclePercent = be16(rely, 18) / 10f,
            visceralFatIndex = be16(rely, 20) / 10f,
            bmi = be16(rely, 22) / 10f,
            bmrKcal = be16(rely, 24),
            boneKg = be16(rely, 26) / 10f,
        )
    }

    fun build(payload: ByteArray): ByteArray {
        val frame = ByteArray(payload.size + 4)
        frame[0] = 0x01
        frame[1] = (payload.size ushr 8).toByte()
        frame[2] = payload.size.toByte()
        payload.copyInto(frame, 3)
        frame[frame.lastIndex] = checksum(frame, frame.lastIndex)
        return frame
    }

    class Reassembler {
        private var buffer = ByteArray(0)

        fun reset() { buffer = ByteArray(0) }

        fun append(chunk: ByteArray): List<Packet> {
            if (buffer.isEmpty() && (chunk.isEmpty() || chunk[0] != 0x04.toByte())) return emptyList()
            buffer += chunk
            val packets = mutableListOf<Packet>()
            while (buffer.size >= 3 && buffer[0] == 0x04.toByte()) {
                val total = be16(buffer, 1) + 5
                if (buffer.size < total) break
                val raw = buffer.copyOfRange(0, total)
                val length = total - 5
                packets += Packet(
                    rely = raw.copyOfRange(3, 3 + length),
                    status = raw[3 + length].toInt() and 0xFF,
                    sumOk = checksum(raw, raw.lastIndex) == raw.last(),
                )
                buffer = buffer.copyOfRange(total, buffer.size)
            }
            if (buffer.isNotEmpty() && buffer[0] != 0x04.toByte()) reset()
            return packets
        }
    }

    fun be16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun checksum(data: ByteArray, endExclusive: Int): Byte {
        var sum = 0
        for (index in 0 until endExclusive) sum += data[index].toInt() and 0xFF
        return (sum and 0xFF).toByte()
    }
}
