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

import android.content.Context
import android.util.SparseArray
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.bluetooth.scales.FacadeDriverSettings
import com.health.openscale.core.service.ScannedDeviceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SavedBluetoothDevicesTest {
    private fun settings(): SettingsFacadeImpl {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { File(context.cacheDir, "multi-bt-${System.nanoTime()}.preferences_pb") }
        )
        return SettingsFacadeImpl(store)
    }

    private fun device(address: String, scaleId: String? = null): ScannedDeviceInfo {
        val uuid = UUID.fromString("0000181d-0000-1000-8000-00805f9b34fb")
        val manufacturer = SparseArray<ByteArray>().apply { put(123, byteArrayOf(1, 2)) }
        return ScannedDeviceInfo("Device", address, -42, listOf(uuid), manufacturer, mapOf(uuid to byteArrayOf(3, 4)), scaleId = scaleId)
    }

    @Test
    fun manualModelSelectionIsPersistedAndRecognized() = runTest {
        val settings = settings()
        val selected = device("AA:BB:CC:DD:EE:01").copy(
            scaleId = "sinocare.ea19",
            manualScaleId = "sinocare.ea19",
        )

        settings.saveSavedDevice(selected)

        val restored = settings.observeSavedDevices().first().single()
        assertThat(restored.scaleId).isEqualTo("sinocare.ea19")
        assertThat(restored.manualScaleId).isEqualTo("sinocare.ea19")
        assertThat(settings.observeSavedDevice().first()?.manualScaleId).isEqualTo("sinocare.ea19")
    }

    @Test
    fun addingDevicePreservesLegacySelectionAndAdvertisement() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01", "scale.first")
        settings.saveSetting(SettingsPreferenceKeys.SAVED_BLUETOOTH_DEVICE_ADDRESS.name, first.address)
        settings.saveSetting(SettingsPreferenceKeys.SAVED_BLUETOOTH_DEVICE_NAME.name, first.name)
        settings.saveSetting(SettingsPreferenceKeys.SAVED_BLUETOOTH_DEVICE_SCALE_ID.name, first.scaleId)
        val second = device("AA:BB:CC:DD:EE:02")

        settings.addSavedBluetoothDevice(second)

        assertThat(settings.observeSavedDevice().first()?.address).isEqualTo(first.address)
        assertThat(settings.legacyBluetoothDeviceAddress.first()).isEqualTo(first.address)
        val saved = settings.observeSavedDevices().first()
        assertThat(saved.map { it.address }).containsExactly(first.address, second.address).inOrder()
        assertThat(saved[1].serviceUuids).containsExactlyElementsIn(second.serviceUuids)
        assertThat(saved[1].manufacturerData?.get(123)).isEqualTo(byteArrayOf(1, 2))
        assertThat(saved[1].serviceData.values.single()).isEqualTo(byteArrayOf(3, 4))
    }

    @Test
    fun switchingRestoresPerDeviceDiagnosticAndTuningSettings() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01")
        val second = device("AA:BB:CC:DD:EE:02")
        settings.saveSavedDevice(first)
        settings.setDeveloperModeEnabled(true)
        settings.saveBluetoothTuneProfile("Aggressive")
        settings.addSavedBluetoothDevice(second)

        settings.selectSavedBluetoothDevice(second.address)
        assertThat(settings.developerModeEnabled.first()).isFalse()
        assertThat(settings.savedBluetoothTuneProfile.first()).isNull()
        settings.selectSavedBluetoothDevice(first.address)
        assertThat(settings.developerModeEnabled.first()).isTrue()
        assertThat(settings.savedBluetoothTuneProfile.first()).isEqualTo("Aggressive")
    }

    @Test
    fun selectingDiagnosticDeviceDoesNotChangeOtherDevicesMode() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01")
        val second = device("AA:BB:CC:DD:EE:02")
        settings.saveSavedDevice(first)
        settings.addSavedBluetoothDevice(second, selectForDebug = true)
        assertThat(settings.developerModeEnabled.first()).isTrue()
        settings.selectSavedBluetoothDevice(first.address)
        assertThat(settings.developerModeEnabled.first()).isFalse()
        settings.selectSavedBluetoothDevice(second.address)
        assertThat(settings.developerModeEnabled.first()).isTrue()
    }

    @Test
    fun removingOneDeviceDoesNotRemoveTheOther() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01")
        val second = device("AA:BB:CC:DD:EE:02")
        settings.saveSavedDevice(first)
        settings.addSavedBluetoothDevice(second)
        settings.removeSavedBluetoothDevice(second.address)
        assertThat(settings.observeSavedDevices().first().map { it.address }).containsExactly(first.address)
        assertThat(settings.observeSavedDevice().first()?.address).isEqualTo(first.address)
    }

    @Test
    fun newInstallDoesNotAdoptAnotherDevicesLegacySettings() = runTest {
        val settings = settings()
        settings.saveSavedDevice(device("AA:BB:CC:DD:EE:01"))
        settings.addSavedBluetoothDevice(device("AA:BB:CC:DD:EE:02"))
        assertThat(settings.legacyBluetoothDeviceAddress.first()).isNull()
    }

    @Test
    fun driverSettingsAreIsolatedAndRemovalPreservesOtherDeviceSettings() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01")
        val second = device("AA:BB:CC:DD:EE:02")
        settings.saveSetting(SettingsPreferenceKeys.SAVED_BLUETOOTH_DEVICE_ADDRESS.name, first.address)
        settings.saveSetting("ble/ExampleHandler/user", "first")
        settings.addSavedBluetoothDevice(second)
        settings.saveSetting("ble-device/${second.address}/ExampleHandler/user", "second")
        val firstSettings = FacadeDriverSettings(settings, backgroundScope, "ExampleHandler", null)
        val secondSettings = FacadeDriverSettings(settings, backgroundScope, "ExampleHandler", second.address)

        assertThat(firstSettings.getString("user", null)).isEqualTo("first")
        assertThat(secondSettings.getString("user", null)).isEqualTo("second")
        settings.removeSavedBluetoothDevice(second.address)
        assertThat(settings.observeSetting("ble/ExampleHandler/user", "").first()).isEqualTo("first")
        assertThat(settings.observeSetting("ble-device/${second.address}/ExampleHandler/user", "").first()).isEmpty()
    }

    @Test
    fun removingAnUnmigratedLegacyDeviceRemovesItsOldDriverSettings() = runTest {
        val settings = settings()
        val first = device("AA:BB:CC:DD:EE:01")
        settings.saveSetting(SettingsPreferenceKeys.SAVED_BLUETOOTH_DEVICE_ADDRESS.name, first.address)
        settings.saveSetting("ble/ExampleHandler/user", "first")

        settings.removeSavedBluetoothDevice(first.address)

        assertThat(settings.observeSavedDevices().first()).isEmpty()
        assertThat(settings.observeSetting("ble/ExampleHandler/user", "").first()).isEmpty()
    }
}
