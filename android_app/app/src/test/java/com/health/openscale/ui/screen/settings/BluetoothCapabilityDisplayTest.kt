package com.health.openscale.ui.screen.settings

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.bluetooth.scales.DeviceCapability
import com.health.openscale.core.bluetooth.scales.DeviceSupport
import org.junit.Test

class BluetoothCapabilityDisplayTest {
    @Test
    fun showsOnlyImplementedCapabilities() {
        val support = DeviceSupport(
            id = "test.device",
            displayName = "Test",
            capabilities = setOf(
                DeviceCapability.BODY_COMPOSITION,
                DeviceCapability.HISTORY_READ,
                DeviceCapability.TIME_SYNC,
            ),
            implemented = setOf(DeviceCapability.BODY_COMPOSITION),
        )

        assertThat(displayedCapabilities(support))
            .containsExactly(DeviceCapability.BODY_COMPOSITION)
    }
}
