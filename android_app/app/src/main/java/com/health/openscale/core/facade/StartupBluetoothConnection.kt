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

internal sealed interface StartupBluetoothAttempt {
    data object Skip : StartupBluetoothAttempt
    data object AlreadyConnected : StartupBluetoothAttempt
    data class Started(val job: Job) : StartupBluetoothAttempt
}

internal suspend fun <T> connectFirstAvailableAtStartup(
    devices: List<T>,
    status: StateFlow<ConnectionStatus>,
    timeoutMillis: Long,
    start: suspend (T) -> StartupBluetoothAttempt,
    onFailure: (T) -> Unit
): Boolean {
    for (device in devices) {
        when (val attempt = start(device)) {
            StartupBluetoothAttempt.Skip -> continue
            StartupBluetoothAttempt.AlreadyConnected -> return true
            is StartupBluetoothAttempt.Started -> {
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
