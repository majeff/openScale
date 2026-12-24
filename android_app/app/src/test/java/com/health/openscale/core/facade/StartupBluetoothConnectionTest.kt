/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.core.facade

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.ConnectionStatus
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StartupBluetoothConnectionTest {
    private fun completedJob(): CompletableJob = Job().apply { complete() }

    @Test
    fun skipsUnsupportedDeviceAndStopsAfterFirstSuccessfulConnection() = runTest {
        val status = MutableStateFlow(ConnectionStatus.NONE)
        val attempted = mutableListOf<Int>()
        val failed = mutableListOf<Int>()

        val connected = connectFirstAvailableDevice(listOf(1, 2, 3, 4), status, 1_000, { device ->
            attempted += device
            when (device) {
                1 -> BluetoothConnectionAttempt.Skip
                2 -> {
                    status.value = ConnectionStatus.FAILED
                    BluetoothConnectionAttempt.Started(completedJob())
                }
                else -> {
                    status.value = ConnectionStatus.CONNECTED
                    BluetoothConnectionAttempt.Started(completedJob())
                }
            }
        }, { failed += it })

        assertThat(connected).isTrue()
        assertThat(attempted).containsExactly(1, 2, 3).inOrder()
        assertThat(failed).containsExactly(2)
    }

    @Test
    fun timedOutDeviceIsFollowedByNextDevice() = runTest {
        val status = MutableStateFlow(ConnectionStatus.NONE)
        val attempted = mutableListOf<Int>()
        val failed = mutableListOf<Int>()
        val result = async {
            connectFirstAvailableDevice(listOf(1, 2), status, 1_000, { device ->
                attempted += device
                status.value = if (device == 1) ConnectionStatus.CONNECTING else ConnectionStatus.BROADCAST_LISTENING
                BluetoothConnectionAttempt.Started(completedJob())
            }, { failed += it })
        }

        runCurrent()
        assertThat(attempted).containsExactly(1)
        advanceTimeBy(1_001)
        runCurrent()
        assertThat(result.await()).isTrue()
        assertThat(attempted).containsExactly(1, 2).inOrder()
        assertThat(failed).containsExactly(1)
    }

    @Test
    fun selectedDeviceIsAttemptedBeforeOtherSavedDevices() = runTest {
        val status = MutableStateFlow(ConnectionStatus.NONE)
        val attempted = mutableListOf<String>()
        val selected = "selected"
        val ordered = listOf("other", "selected").sortedWith(compareByDescending { it == selected })

        val connected = connectFirstAvailableDevice(ordered, status, 1_000, { device ->
            attempted += device
            status.value = ConnectionStatus.CONNECTED
            BluetoothConnectionAttempt.Started(completedJob())
        }, {})

        assertThat(connected).isTrue()
        assertThat(attempted).containsExactly("selected")
    }

    @Test
    fun cancellationDoesNotStartAnotherDevice() = runTest {
        val status = MutableStateFlow(ConnectionStatus.CONNECTING)
        val attempted = mutableListOf<Int>()
        val result = async {
            connectFirstAvailableDevice(listOf(1, 2), status, 1_000, { device ->
                attempted += device
                BluetoothConnectionAttempt.Started(completedJob())
            }, {})
        }
        runCurrent()
        result.cancel()
        advanceTimeBy(1_001)
        runCurrent()
        assertThat(attempted).containsExactly(1)
    }
}
