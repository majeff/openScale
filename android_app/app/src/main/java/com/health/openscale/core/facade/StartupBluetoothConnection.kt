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

import com.health.openscale.core.data.ConnectionStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface BluetoothConnectionAttempt {
    data object Skip : BluetoothConnectionAttempt
    data object AlreadyConnected : BluetoothConnectionAttempt
    data class Started(val job: Job) : BluetoothConnectionAttempt
}

internal suspend fun <T> connectFirstAvailableDevice(
    devices: List<T>,
    status: StateFlow<ConnectionStatus>,
    timeoutMillis: Long,
    start: suspend (T) -> BluetoothConnectionAttempt,
    onFailure: (T) -> Unit
): Boolean {
    for (device in devices) {
        when (val attempt = start(device)) {
            BluetoothConnectionAttempt.Skip -> continue
            BluetoothConnectionAttempt.AlreadyConnected -> return true
            is BluetoothConnectionAttempt.Started -> {
                val result = withTimeoutOrNull(timeoutMillis) {
                    attempt.job.join()
                    status.first {
                        it == ConnectionStatus.CONNECTED ||
                            it == ConnectionStatus.BROADCAST_LISTENING ||
                            it == ConnectionStatus.FAILED ||
                            it == ConnectionStatus.DISCONNECTED
                    }
                }
                if (result == ConnectionStatus.CONNECTED || result == ConnectionStatus.BROADCAST_LISTENING) {
                    return true
                }
                if (result == null) attempt.job.cancel()
                onFailure(device)
            }
        }
    }
    return false
}
