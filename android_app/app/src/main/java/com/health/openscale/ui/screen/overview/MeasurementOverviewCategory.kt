/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.ui.screen.overview

import androidx.annotation.StringRes
import com.health.openscale.R
import com.health.openscale.core.data.MeasurementType

internal enum class MeasurementOverviewCategory(@StringRes val title: Int) {
    ALL(R.string.measurement_category_all),
    BODY(R.string.measurement_category_body),
    BLOOD_PRESSURE(R.string.measurement_category_blood_pressure),
    GLUCOSE_URIC_ACID(R.string.measurement_category_glucose_uric_acid);

    fun includes(type: MeasurementType): Boolean =
        MeasurementEntryCategory.valueOf(name).includes(type)

    fun matches(types: List<MeasurementType>): Boolean {
        val keys = types.map { it.key }
        val hasPressure = keys.any { it in pressure }
        return when (this) {
            ALL -> true
            BODY -> types.any {
                it.key !in pressure && it.key !in metabolic && it.key !in common &&
                    it.key != MeasurementType.GLUCOSE_MEAL_CONTEXT &&
                    (it.key != MeasurementType.HEART_RATE || !hasPressure)
            }
            BLOOD_PRESSURE -> hasPressure
            GLUCOSE_URIC_ACID -> keys.any { it in metabolic }
        }
    }

    val defaultChartKeys: Set<MeasurementType.Key<*>>?
        get() = when (this) {
            ALL -> null
            BODY -> setOf(MeasurementType.WEIGHT, MeasurementType.BODY_FAT)
            BLOOD_PRESSURE -> pressure
            GLUCOSE_URIC_ACID -> metabolic
        }

    fun chartSelectionContext(base: String): String =
        if (this == ALL) base else "${base}_category_${name.lowercase()}"

    companion object {
        private val pressure = setOf(MeasurementType.SYSTOLIC_PRESSURE, MeasurementType.DIASTOLIC_PRESSURE)
        private val metabolic = setOf(MeasurementType.BLOOD_GLUCOSE, MeasurementType.URIC_ACID)
        private val common = setOf(
            MeasurementType.DATE, MeasurementType.TIME, MeasurementType.USER,
            MeasurementType.SOURCE, MeasurementType.COMMENT
        )

        fun fromRoute(value: String?): MeasurementOverviewCategory =
            entries.firstOrNull { it.name == value } ?: ALL
    }
}
