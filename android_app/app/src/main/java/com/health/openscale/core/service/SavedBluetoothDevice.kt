/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.core.service

import android.util.Base64
import android.util.SparseArray
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.Locale

internal data class SavedBluetoothDevice(
    val device: ScannedDeviceInfo,
    val developerMode: Boolean,
    val tuningProfile: String?
)

internal object SavedBluetoothDeviceCodec {
    fun encode(devices: List<SavedBluetoothDevice>): String = JSONArray().apply {
        devices.forEach { saved ->
            val device = saved.device
            val manufacturer = JSONObject()
            device.manufacturerData?.let { values ->
                for (i in 0 until values.size()) {
                    manufacturer.put(
                        values.keyAt(i).toString(),
                        Base64.encodeToString(values.valueAt(i), Base64.NO_WRAP)
                    )
                }
            }
            val service = JSONObject()
            device.serviceData.forEach { (uuid, bytes) ->
                service.put(uuid.toString(), Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
            put(JSONObject().apply {
                put("address", device.address)
                put("name", device.name)
                put("rssi", device.rssi)
                put("serviceUuids", JSONArray(device.serviceUuids.map(UUID::toString)))
                put("manufacturerData", manufacturer)
                put("serviceData", service)
                put("scaleId", device.scaleId ?: JSONObject.NULL)
                put("manualScaleId", device.manualScaleId ?: JSONObject.NULL)
                put("developerMode", saved.developerMode)
                put("tuningProfile", saved.tuningProfile ?: JSONObject.NULL)
            })
        }
    }.toString()

    fun decode(encoded: String): List<SavedBluetoothDevice> {
        val array = JSONArray(encoded)
        val addresses = mutableSetOf<String>()
        return (0 until array.length()).map { index ->
            val value = array.getJSONObject(index)
            val address = value.getString("address")
            require(address.isNotBlank() && addresses.add(address.uppercase(Locale.ROOT))) {
                "Invalid or duplicate saved Bluetooth address"
            }
            val uuidArray = value.getJSONArray("serviceUuids")
            val uuids = (0 until uuidArray.length()).map { UUID.fromString(uuidArray.getString(it)) }
            val manufacturerJson = value.getJSONObject("manufacturerData")
            val manufacturer = SparseArray<ByteArray>()
            manufacturerJson.keys().forEach { key ->
                manufacturer.put(key.toInt(), Base64.decode(manufacturerJson.getString(key), Base64.NO_WRAP))
            }
            val serviceJson = value.getJSONObject("serviceData")
            val service = mutableMapOf<UUID, ByteArray>()
            serviceJson.keys().forEach { key ->
                service[UUID.fromString(key)] = Base64.decode(serviceJson.getString(key), Base64.NO_WRAP)
            }
            SavedBluetoothDevice(
                device = ScannedDeviceInfo(
                    name = value.getString("name"),
                    address = address,
                    rssi = value.getInt("rssi"),
                    serviceUuids = uuids,
                    manufacturerData = if (manufacturer.size() == 0) null else manufacturer,
                    serviceData = service,
                    scaleId = if (value.isNull("scaleId")) null else value.getString("scaleId"),
                    manualScaleId = if (value.opt("manualScaleId") == null || value.isNull("manualScaleId")) null else value.getString("manualScaleId")
                ),
                developerMode = value.getBoolean("developerMode"),
                tuningProfile = if (value.isNull("tuningProfile")) null else value.getString("tuningProfile")
            )
        }
    }
}
