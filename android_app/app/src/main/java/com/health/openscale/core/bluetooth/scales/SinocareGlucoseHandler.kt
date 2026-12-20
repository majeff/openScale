package com.health.openscale.core.bluetooth.scales

import com.health.openscale.core.bluetooth.data.ScaleUser
import com.health.openscale.core.bluetooth.libs.SinocareGlucoseProtocol
import com.health.openscale.core.service.ScannedDeviceInfo
import java.util.UUID

class SinocareGlucoseHandler : ScaleDeviceHandler() {
    companion object {
        internal val EA19 = DeviceSupport(
            id = "sinocare.ea19",
            displayName = "Sinocare EA19",
            capabilities = emptySet(),
            implemented = emptySet(),
            category = DeviceCategory.BLOOD_GLUCOSE,
            availability = DeviceAvailability.RECOGNIZED_NOT_IMPLEMENTED,
        )
        internal val EA26_PRO = DeviceSupport(
            id = "sinocare.ea26_pro",
            displayName = "Sinocare EA26 Pro",
            capabilities = emptySet(),
            implemented = emptySet(),
            category = DeviceCategory.BLOOD_GLUCOSE,
            availability = DeviceAvailability.RECOGNIZED_NOT_IMPLEMENTED,
        )
    }

    override val models = listOf(EA19, EA26_PRO)

    override fun supportFor(device: ScannedDeviceInfo): DeviceSupport? = null

    override fun onConnected(user: ScaleUser) {
        setNotifyOn(SinocareGlucoseProtocol.serviceUuid, SinocareGlucoseProtocol.notifyUuid)
        logD("Connected to ${model.displayName}; protocol decoder is diagnostic-only until a glucose record capture is available")
    }

    override fun onNotification(characteristic: UUID, data: ByteArray, user: ScaleUser) {
        if (characteristic != SinocareGlucoseProtocol.notifyUuid) return
        when (val result = SinocareGlucoseProtocol.decode(data)) {
            is SinocareGlucoseProtocol.DecodeResult.KnownFrame ->
                logD("Sinocare frame cmd=0x${result.frame.command.toString(16)} len=${data.size} payload=${result.frame.payload.toHexPreview(result.frame.payload.size)}")
            is SinocareGlucoseProtocol.DecodeResult.Invalid ->
                logE("Invalid Sinocare frame: ${result.reason}; hex=${data.toHexPreview(data.size)}")
        }
    }
}
