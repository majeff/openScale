package com.health.openscale.core.service

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.bluetooth.scales.DeviceAvailability
import com.health.openscale.core.bluetooth.scales.DeviceCategory
import com.health.openscale.core.bluetooth.scales.DeviceSupport
import com.health.openscale.core.bluetooth.ScaleRegistry
import com.health.openscale.core.bluetooth.ScaleFactory
import com.health.openscale.R
import org.junit.Test

class ScannedDeviceInfoTest {
    @Test
    fun recognizedDeviceWithoutDecoderIsNotConnectableButRetainsClinicalCategory() {
        val device = ScannedDeviceInfo(
            name = "SN-612345",
            address = "AA:BB:CC:DD:EE:FF",
            rssi = -50,
            serviceUuids = emptyList(),
            manufacturerData = null,
            scaleId = "sinocare.ea19",
            deviceCategory = DeviceCategory.BLOOD_GLUCOSE,
            deviceAvailability = DeviceAvailability.RECOGNIZED_NOT_IMPLEMENTED,
        )

        assertThat(device.isRecognized).isTrue()
        assertThat(device.isSupported).isFalse()
        assertThat(device.deviceCategory).isEqualTo(DeviceCategory.BLOOD_GLUCOSE)
    }

    @Test
    fun unavailableClinicalDecoderHasSpecificMessage() {
        val model = DeviceSupport(
            id = "future.clinical_meter",
            displayName = "Future clinical meter",
            capabilities = emptySet(),
            implemented = emptySet(),
            category = DeviceCategory.BLOOD_GLUCOSE,
            availability = DeviceAvailability.RECOGNIZED_NOT_IMPLEMENTED,
        )
        val device = ScannedDeviceInfo("SN-612345", "AA:BB:CC:DD:EE:FF", -50, emptyList(), null)
            .copy(manualScaleId = model.id)
        val failure = BleConnector.unavailableCommunicatorFailure(model, device)

        assertThat(failure.messageResId).isEqualTo(R.string.bluetooth_connector_recognized_decoder_unavailable)
        assertThat(failure.message).contains("not implemented yet")
        assertThat(failure.message).doesNotContain("internal error")
    }
}
