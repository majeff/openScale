/*
 * openScale
 * Copyright (C) 2025 olie.xdev <olie.xdeveloper@googlemail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.health.openscale.core.service

import android.annotation.SuppressLint
import com.health.openscale.R
import com.health.openscale.core.bluetooth.BluetoothEvent
import com.health.openscale.core.bluetooth.ScaleCommunicator
import com.health.openscale.core.bluetooth.ScaleFactory
import com.health.openscale.core.bluetooth.scales.DeviceSupport
import com.health.openscale.core.bluetooth.data.ScaleMeasurement
import com.health.openscale.core.data.ConnectionStatus
import com.health.openscale.core.data.Measurement
import com.health.openscale.core.data.MeasurementSource
import com.health.openscale.core.data.MeasurementType
import com.health.openscale.core.facade.MeasurementFacade
import com.health.openscale.core.utils.LogManager
import com.health.openscale.ui.shared.SnackbarEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

/**
 * Manages Bluetooth connections to scale devices, handling the connection lifecycle,
 * data reception, and error reporting. It interacts with [com.health.openscale.core.bluetooth.ScaleCommunicator] instances
 * created by [com.health.openscale.core.bluetooth.ScaleFactory] and updates UI state via [com.health.openscale.ui.shared.SharedViewModel] and observable Flows.
 *
 * This class is designed to be used within a [kotlinx.coroutines.CoroutineScope], typically from a ViewModel.
 * It implements [AutoCloseable] to ensure resources are released when it's no longer needed.
 *
 * @param scope The [kotlinx.coroutines.CoroutineScope] in which background operations like connection and
 *              event observation will be launched (e.g., `viewModelScope` from BluetoothViewModel).
 * @param scaleFactory A factory for creating [com.health.openscale.core.bluetooth.ScaleCommunicator] instances based on device information.
 * @param measurementFacade Facade for handling measurement-related operations.
 * @param getCurrentUserId Callback function to retrieve the id of the selected app user.
 */
internal fun aggregateBluetoothStatus(statuses: Collection<ConnectionStatus>): ConnectionStatus = when {
    statuses.any { it == ConnectionStatus.DISCONNECTING } -> ConnectionStatus.DISCONNECTING
    statuses.any { it == ConnectionStatus.CONNECTING } -> ConnectionStatus.CONNECTING
    statuses.any { it == ConnectionStatus.BROADCAST_LISTENING } -> ConnectionStatus.BROADCAST_LISTENING
    statuses.any { it == ConnectionStatus.CONNECTED } -> ConnectionStatus.CONNECTED
    statuses.any { it == ConnectionStatus.FAILED } -> ConnectionStatus.FAILED
    else -> ConnectionStatus.DISCONNECTED
}

internal fun isActiveBluetoothStatus(status: ConnectionStatus?) = status in setOf(
    ConnectionStatus.CONNECTING,
    ConnectionStatus.CONNECTED,
    ConnectionStatus.BROADCAST_LISTENING,
)

@OptIn(FlowPreview::class) // debounce
class BleConnector(
    private val scope: CoroutineScope,
    private val scaleFactory: ScaleFactory,
    private val measurementFacade: MeasurementFacade,
    private val getCurrentUserId: () -> Int?,
    ) : AutoCloseable {

    internal companion object {
        const val TAG = "BleConnector"
        const val DISCONNECT_TIMEOUT_MS = 3000L // Timeout for forceful disconnect if no event received.

        data class CommunicatorFailure(val modelName: String, val message: String, val messageResId: Int)

        fun unavailableCommunicatorFailure(
            model: DeviceSupport?,
            device: ScannedDeviceInfo,
        ): CommunicatorFailure {
            val modelName = model?.displayName ?: device.name.ifEmpty { device.address }
            return if (model != null) {
                CommunicatorFailure(
                    modelName,
                    "Protocol decoder for $modelName is not implemented yet.",
                    R.string.bluetooth_connector_recognized_decoder_unavailable,
                )
            } else {
                CommunicatorFailure(
                    modelName,
                    "Device $modelName is not recognized as a supported Bluetooth device.",
                    R.string.bluetooth_connector_scale_not_recognized,
                )
            }
        }
    }

    private val _snackbarEvents = MutableSharedFlow<SnackbarEvent>(replay = 0, extraBufferCapacity = 1)
    val snackbarEvents: SharedFlow<SnackbarEvent> = _snackbarEvents.asSharedFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)

    private val _connectedDeviceAddress = MutableStateFlow<String?>(null)
    /** Emits the MAC address of the currently connected device, or null if not connected. */
    val connectedDeviceAddress: StateFlow<String?> = _connectedDeviceAddress.asStateFlow()

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    /** Emits the current [ConnectionStatus] of the Bluetooth device. */
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _connectionError = MutableStateFlow<String?>(null)
    /** Emits an error message if a connection or operational error occurs, null otherwise. */
    val connectionError: StateFlow<String?> = _connectionError.asStateFlow()

    private val _userInteractionRequiredEvent =
        MutableStateFlow<BluetoothEvent.UserInteractionRequired?>(null)
    private var pendingInteractionAddress: String? = null
    val userInteractionRequiredEvent: StateFlow<BluetoothEvent.UserInteractionRequired?> = _userInteractionRequiredEvent.asStateFlow()

    private data class Session(
        val device: ScannedDeviceInfo,
        val communicator: ScaleCommunicator,
        var observerJob: Job? = null,
        var disconnectTimeoutJob: Job? = null,
        var status: ConnectionStatus = ConnectionStatus.CONNECTING,
    )

    private val sessions = linkedMapOf<String, Session>()

    private fun sessionKey(address: String) = address.uppercase()

    private val savedBurstSignal = MutableSharedFlow<Unit>(replay = 0, extraBufferCapacity = 64)
    private val pendingSavedCount = AtomicInteger(0)
    @Volatile private var lastSavedMessageResId: Int = R.string.bluetooth_connector_measurement_saved
    @Volatile private var lastSavedArgs: List<Any> = emptyList()

    init {
        scope.launch {
            savedBurstSignal
                .debounce(700.milliseconds)
                .collect {
                    val count = pendingSavedCount.getAndSet(0)
                    if (count <= 0) return@collect

                    if (count == 1) {
                        _snackbarEvents.emit(
                            SnackbarEvent(
                                messageResId = lastSavedMessageResId,
                                messageFormatArgs = lastSavedArgs
                            )
                        )
                    } else {
                        _snackbarEvents.tryEmit(
                            SnackbarEvent(
                                messageResId = R.string.saved_measurements_message,
                                messageFormatArgs = listOf(count)
                            )
                        )
                    }
                }
        }
    }


    /**
     * Attempts to connect to the specified Bluetooth device.
     * This function is suspendable and performs operations in the [scope] provided during construction.
     *
     * Note: Bluetooth permissions and enabled status should be checked by the caller (ViewModel)
     * before invoking this method, as this manager cannot display UI prompts for them.
     *
     * @param deviceInfo Information about the scanned device to connect to.
     */
    @SuppressLint("MissingPermission")
    fun connectToDevice(deviceInfo: ScannedDeviceInfo): Job =
        scope.launch {
            val key = sessionKey(deviceInfo.address)
            releaseSession(key, logPrefix = "重新建立裝置連線：")

            val communicator = scaleFactory.createCommunicator(deviceInfo.scaleId, deviceInfo.address)
            if (communicator == null) {
                val failure = unavailableCommunicatorFailure(scaleFactory.resolve(deviceInfo), deviceInfo)
                LogManager.w(TAG, "No communicator for ${failure.modelName} (${deviceInfo.scaleId}).")
                _connectionError.value = failure.message
                _snackbarEvents.tryEmit(
                    SnackbarEvent(messageResId = failure.messageResId, messageFormatArgs = listOf(failure.modelName))
                )
                publishSessionState()
                return@launch
            }

            val session = Session(deviceInfo, communicator)
            sessions[key] = session
            observeSession(key, session)
            publishSessionState()
            communicator.connect(deviceInfo.address)
        }

    /** 為每台裝置建立獨立事件 observer。 */
    private fun observeSession(key: String, session: Session) {
        session.observerJob?.cancel()
        session.observerJob = scope.launch {
            launch {
                session.communicator.isConnected.collect { isConnected ->
                    if (isConnected && session.status == ConnectionStatus.CONNECTING) {
                        session.status = ConnectionStatus.CONNECTED
                        session.disconnectTimeoutJob?.cancel()
                        publishSessionState(key)
                    }
                }
            }
            launch {
                session.communicator.getEventsFlow().collect { event ->
                    handleBluetoothEvent(event, session.device)
                }
            }
        }
    }

    /**
     * 處理單一裝置 session 收到的 [BluetoothEvent]。
     * Updates connection status, handles measurements, errors, and other device interactions.
     *
     * @param event The [BluetoothEvent] to handle.
     * @param deviceInfo Information about the device that emitted the event.
     */
    private fun handleBluetoothEvent(event: BluetoothEvent, deviceInfo: ScannedDeviceInfo) {
        val key = sessionKey(deviceInfo.address)
        val session = sessions[key] ?: return
        val deviceDisplayName = deviceInfo.name
        LogManager.d(TAG, "BluetoothEvent received: $event for $deviceDisplayName")

        when (event) {
            is BluetoothEvent.Listening -> {
                // Broadcast-only: scan started for target MAC (no GATT connection)
                LogManager.i(TAG, "Event: Listening for broadcasts from ${event.deviceAddress}")
                session.disconnectTimeoutJob?.cancel()
                session.status = ConnectionStatus.BROADCAST_LISTENING
                publishSessionState(key)
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_listening_for_device,
                        messageFormatArgs = listOf(deviceDisplayName)
                    )
                )
            }

            is BluetoothEvent.BroadcastComplete -> {
                // Broadcast-only: final/stabilized value was processed; adapter stopped scanning
                LogManager.i(TAG, "Event: BroadcastComplete for ${event.deviceAddress}")
                session.disconnectTimeoutJob?.cancel()
                session.status = ConnectionStatus.DISCONNECTED
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_broadcast_complete,
                        messageFormatArgs = listOf(deviceDisplayName)
                    )
                )
                releaseSession(key, logPrefix = "廣播完成：")
                publishSessionState()
            }

            is BluetoothEvent.Connected -> {
                LogManager.i(TAG, "Event: Connected to ${event.deviceName} (${event.deviceAddress})")
                session.disconnectTimeoutJob?.cancel()
                if (session.status != ConnectionStatus.CONNECTED) {
                    session.status = ConnectionStatus.CONNECTED
                    publishSessionState(key)
                    _snackbarEvents.tryEmit(
                        SnackbarEvent(
                            messageResId = R.string.bluetooth_connector_connected_to,
                            messageFormatArgs = listOf(event.deviceName)
                        )
                    )
                    _connectionError.value = null
                }
            }

            is BluetoothEvent.Disconnected -> {
                LogManager.i(TAG, "Event: Disconnected from ${event.deviceAddress}. Reason: ${event.reason}")
                session.disconnectTimeoutJob?.cancel()
                session.status = ConnectionStatus.DISCONNECTED
                releaseSession(key, logPrefix = "裝置已斷線：")
                publishSessionState()
            }

            is BluetoothEvent.ConnectionFailed -> {
                LogManager.w(TAG, "Event: Connection failed for ${event.deviceAddress}. Reason: ${event.error}")
                session.disconnectTimeoutJob?.cancel()
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_connection_failed,
                        messageFormatArgs = listOf(deviceDisplayName, event.error)
                    )
                )
                session.status = ConnectionStatus.FAILED
                _connectionError.value = "Connection to $deviceDisplayName failed: ${event.error}"
                releaseSession(key, logPrefix = "連線失敗：")
                publishSessionState()
            }

            is BluetoothEvent.MeasurementReceived -> {
                LogManager.i(TAG, "Event: Measurement received from $deviceDisplayName: ${event.measurement.values.keys.joinToString { it.identity }}")
                saveMeasurementFromEvent(event.measurement, deviceDisplayName, deviceInfo.scaleId)
            }

            is BluetoothEvent.DeviceMessage -> {
                LogManager.d(TAG, "Event: Message from $deviceDisplayName: ${event.message}")
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_device_message,
                        messageFormatArgs = listOf(deviceDisplayName, event.message)
                    )
                )
            }

            is BluetoothEvent.Error -> {
                LogManager.e(TAG, "Event: Error from $deviceDisplayName: ${event.error}")

                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_device_error,
                        messageFormatArgs = listOf(deviceDisplayName, event.error)
                    )
                )

                _connectionError.value = "Error with $deviceDisplayName: ${event.error}"
                if (session.status == ConnectionStatus.CONNECTING ||
                    session.status == ConnectionStatus.BROADCAST_LISTENING
                ) {
                    session.status = ConnectionStatus.FAILED
                    publishSessionState(key)
                }
            }

            is BluetoothEvent.UserInteractionRequired -> {
                val actualDeviceIdentifier = event.deviceIdentifier
                LogManager.i(TAG, "Event: UserInteractionRequired (${event.interactionType}) for $actualDeviceIdentifier. Data: ${event.data}")
                pendingInteractionAddress = key
                _userInteractionRequiredEvent.value = event
            }
        }
    }


    /**
     * Forwards the user's feedback from an interaction to the active [ScaleCommunicator].
     *
     * @param interactionType The type of interaction this feedback corresponds to.
     * @param appUserId The ID of the current application user.
     * @param feedbackData Data provided by the user.
     */
    fun provideUserInteractionFeedback(
        interactionType: BluetoothEvent.UserInteractionType,
        appUserId: Int,
        feedbackData: Any
    ) {
        val address = pendingInteractionAddress
        val communicator = address?.let { sessions[it]?.communicator }
        scope.launch {
            communicator?.let { comm ->
                LogManager.d(TAG, "Forwarding user interaction feedback to communicator: type=$interactionType, appUserId=$appUserId")
                comm.processUserInteractionFeedback(interactionType, appUserId, feedbackData)
            } ?: LogManager.w(TAG, "provideUserInteractionFeedback called but no originating communicator.")
        }
    }

    /**
     * Saves a [com.health.openscale.core.bluetooth.data.ScaleMeasurement] received from a device to the DB.
     *
     * ## What this does
     * 1) Validates that an app user is selected.
     * 2) Builds a `Measurement` row and associated `MeasurementValue` rows.
     * 3) **Converts units** from the scale's **raw units** into the **target display units**
     *    defined by each `MeasurementType`'s `unit` field before persisting.
     *
     * ### Raw units assumed for ScaleMeasurement
     * - WEIGHT, BONE, LBM  → **KG**
     * - BODY_FAT, WATER, MUSCLE, VISCERAL_FAT → **PERCENT**
     *
     * Other fields in `ScaleMeasurement` (if added later) should be appended here with the correct raw unit.
     *
     * @param measurementData Raw measurement from the scale (weight etc.)
     * @param deviceName      Human-friendly device name (for snackbar/logging).
     * @param scaleId         The scale model it came from, recorded as the measurement's source.
     */
    private fun saveMeasurementFromEvent(
        measurementData: ScaleMeasurement,
        deviceName: String,
        scaleId: String?,
    ) {
        val currentAppUserId = getCurrentUserId()
        if (currentAppUserId == 0) {
            LogManager.e(TAG, "($deviceName): No App User ID to save measurement.")
            _snackbarEvents.tryEmit(
                SnackbarEvent(
                    messageResId = R.string.bluetooth_connector_measurement_user_missing,
                    messageFormatArgs = listOf(deviceName)
                )
            )
            return
        }
        LogManager.i(TAG, "($deviceName): Saving measurement for App User ID $currentAppUserId.")

        // Perform DB work on IO dispatcher.
        scope.launch(Dispatchers.IO) {
            val newDbMeasurement = Measurement(
                userId = currentAppUserId ?: 0,
                timestamp = measurementData.dateTime?.time ?: System.currentTimeMillis(),
                source = scaleId?.let(MeasurementSource::Ble) ?: MeasurementSource.Unknown,
            )

            // The model's declared range also applies when the handler wrote through a key without it.
            measurementData.removeOutOfRange { key -> measurementFacade.validRangeFor(key, newDbMeasurement.source) }
                .forEach { (key, value) -> LogManager.w(TAG, "($deviceName): Dropping implausible ${key.identity} = $value.") }

            // Load all measurement types once: predefined ones are resolved from this
            // snapshot, device-contributed ones are created on first use.
            val types = measurementFacade.getAllMeasurementTypes().firstOrNull()
                ?: run {
                    LogManager.e(TAG, "Could not load MeasurementTypes from DB for $deviceName.")
                    _snackbarEvents.tryEmit(
                        SnackbarEvent(
                            messageResId = R.string.bluetooth_connector_measurement_types_not_loaded
                        )
                    )
                    return@launch
                }
            val typesByIdentity = types.associateBy { it.identity }

            // ScaleMeasurement.set already dropped values that never describe a real
            // measurement, so what is in the map is worth persisting — which is also why
            // resolving (and thus creating) a device type only happens for values that
            // survived: a broken packet must not leave an empty type behind.
            // Derived values (BMI, BMR, …) are always openScale's own calculation, so what a
            // scale reports for them is dropped.
            val values = measurementData.toStored { key ->
                if (key.isDerived) return@toStored null
                typesByIdentity[key.identity]
                    ?: measurementFacade.resolveOrCreateMeasurementType(key)
                    ?: run {
                        LogManager.w(TAG, "($deviceName): Skipping ${key.identity}, type unavailable.")
                        null
                    }
            }

            if (values.isEmpty()) {
                LogManager.w(TAG, "No valid values from measurement of $deviceName to save.")
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_measurement_no_values,
                        messageFormatArgs = listOf(deviceName)
                    )
                )
                return@launch
            }

            try {
                if (measurementFacade.saveMeasurementFromBleDevice(newDbMeasurement, values)) {
                    LogManager.i(TAG, "Measurement from $deviceName for User $currentAppUserId saved. Values: ${values.size}")
                    pendingSavedCount.incrementAndGet()
                    val weight = measurementData[MeasurementType.WEIGHT]?.value
                    if (weight != null) {
                        lastSavedMessageResId = R.string.bluetooth_connector_measurement_saved
                        lastSavedArgs = listOf(weight, deviceName)
                    } else {
                        lastSavedMessageResId = R.string.bluetooth_connector_clinical_measurement_saved
                        lastSavedArgs = listOf(deviceName)
                    }
                    savedBurstSignal.tryEmit(Unit)
                }
            } catch (e: Exception) {
                LogManager.e(TAG, "Error saving measurement from $deviceName.", e)
                _snackbarEvents.tryEmit(
                    SnackbarEvent(
                        messageResId = R.string.bluetooth_connector_measurement_save_error,
                        messageFormatArgs = listOf(deviceName)
                    )
                )
            }
        }
    }


    /** 未指定 address 時停止全部裝置；指定 address 時只停止該裝置。 */
    fun isActive(address: String): Boolean =
        isActiveBluetoothStatus(sessions[sessionKey(address)]?.status)

    fun disconnect(address: String? = null) {
        if (address == null) {
            sessions.keys.toList().forEach(::disconnectSession)
            return
        }
        disconnectSession(sessionKey(address))
    }

    private fun disconnectSession(key: String) {
        val session = sessions[key] ?: return
        if (session.status == ConnectionStatus.DISCONNECTED) {
            releaseSession(key)
            return
        }
        session.status = ConnectionStatus.DISCONNECTING
        publishSessionState(key)
        session.communicator.disconnect()
        session.disconnectTimeoutJob?.cancel()
        session.disconnectTimeoutJob = scope.launch {
            delay(DISCONNECT_TIMEOUT_MS.milliseconds)
            if (sessions[key] === session && session.status == ConnectionStatus.DISCONNECTING) {
                releaseSession(key, logPrefix = "中斷逾時：")
                publishSessionState()
            }
        }
    }

    private fun releaseSession(key: String, logPrefix: String = "") {
        val session = sessions.remove(key) ?: return
        session.observerJob?.cancel()
        session.disconnectTimeoutJob?.cancel()
        try {
            (session.communicator as? AutoCloseable)?.close()
        } catch (e: Exception) {
            LogManager.e(TAG, "${logPrefix}關閉 communicator 失敗：${session.device.address}", e)
        }
        if (pendingInteractionAddress == key) {
            pendingInteractionAddress = null
            _userInteractionRequiredEvent.value = null
        }
    }

    /** 將多裝置狀態投影成既有 UI 使用的單一摘要。 */
    private fun publishSessionState(preferredKey: String? = null) {
        val selected = preferredKey?.let(sessions::get)
            ?: sessions.values.firstOrNull { it.status == ConnectionStatus.CONNECTED }
            ?: sessions.values.firstOrNull { it.status == ConnectionStatus.BROADCAST_LISTENING }
            ?: sessions.values.lastOrNull()
        _connectedDeviceAddress.value = selected?.device?.address
        _connectedDeviceName.value = selected?.device?.name
        _connectionStatus.value = aggregateBluetoothStatus(sessions.values.map { it.status })
    }

    /**
     * Clears any existing connection error message.
     */
    fun clearConnectionError() {
        if (_connectionError.value != null) {
            _connectionError.value = null
        }
    }

    fun clearUserInteractionEvent() {
        pendingInteractionAddress = null
        _userInteractionRequiredEvent.value = null
    }

    /**
     * Cleans up resources when the BluetoothConnectionManager is no longer needed.
     * This typically involves disconnecting any active connection and releasing the communicator.
     * It's important to call this (e.g., from ViewModel's `onCleared()`) to prevent resource leaks.
     */
    override fun close() {
        LogManager.i(TAG, "Closing BluetoothConnectionManager.")
        sessions.values.forEach { it.communicator.disconnect() }
        sessions.keys.toList().forEach { releaseSession(it, logPrefix = "關閉管理器：") }
        publishSessionState()
        LogManager.i(TAG, "BluetoothConnectionManager closed.")
    }
}
