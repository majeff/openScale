package com.health.openscale.core.service

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.ConnectionStatus
import org.junit.Test

class BleConnectorSessionStateTest {

    @Test
    fun `one failed device does not hide another connected device`() {
        assertThat(
            aggregateBluetoothStatus(
                listOf(ConnectionStatus.FAILED, ConnectionStatus.CONNECTED)
            )
        ).isEqualTo(ConnectionStatus.CONNECTED)
    }

    @Test
    fun `connecting and listening are both active`() {
        assertThat(isActiveBluetoothStatus(ConnectionStatus.CONNECTING)).isTrue()
        assertThat(isActiveBluetoothStatus(ConnectionStatus.BROADCAST_LISTENING)).isTrue()
        assertThat(isActiveBluetoothStatus(ConnectionStatus.CONNECTED)).isTrue()
        assertThat(isActiveBluetoothStatus(ConnectionStatus.FAILED)).isFalse()
    }

    @Test
    fun `empty sessions are disconnected`() {
        assertThat(aggregateBluetoothStatus(emptyList())).isEqualTo(ConnectionStatus.DISCONNECTED)
    }
}
