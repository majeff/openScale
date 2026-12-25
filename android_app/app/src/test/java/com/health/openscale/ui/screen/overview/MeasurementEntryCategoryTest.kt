/*
 * openScale
 * Copyright (C) 2026 openScale contributors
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
package com.health.openscale.ui.screen.overview

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.MeasurementType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MeasurementEntryCategoryTest {
    private val types = MeasurementType.seedRows().mapIndexed { index, type -> type.copy(id = index + 1) }
    private fun type(key: MeasurementType.Key<*>) = types.first { it.key == key }
    private fun value(key: MeasurementType.Key<*>, text: String) = type(key).id to text

    @Test
    fun clinicalFormsExcludeWeightAndUnrelatedMetrics() {
        val weight = type(MeasurementType.WEIGHT)
        val pressure = type(MeasurementType.SYSTOLIC_PRESSURE)
        val pulse = type(MeasurementType.HEART_RATE)
        val glucose = type(MeasurementType.BLOOD_GLUCOSE)
        val uricAcid = type(MeasurementType.URIC_ACID)
        assertThat(MeasurementEntryCategory.BLOOD_PRESSURE.includes(weight)).isFalse()
        assertThat(MeasurementEntryCategory.BLOOD_PRESSURE.includes(pressure)).isTrue()
        assertThat(MeasurementEntryCategory.BLOOD_PRESSURE.includes(pulse)).isTrue()
        assertThat(MeasurementEntryCategory.BLOOD_PRESSURE.includes(glucose)).isFalse()
        assertThat(MeasurementEntryCategory.GLUCOSE_URIC_ACID.includes(weight)).isFalse()
        assertThat(MeasurementEntryCategory.GLUCOSE_URIC_ACID.includes(glucose)).isTrue()
        assertThat(MeasurementEntryCategory.GLUCOSE_URIC_ACID.includes(uricAcid)).isTrue()
        assertThat(MeasurementEntryCategory.BODY.includes(weight)).isTrue()
        assertThat(MeasurementEntryCategory.BODY.includes(glucose)).isFalse()
        assertThat(MeasurementEntryCategory.BODY.includes(type(MeasurementType.GLUCOSE_MEAL_CONTEXT))).isFalse()
        assertThat(MeasurementEntryCategory.GLUCOSE_URIC_ACID.includes(type(MeasurementType.GLUCOSE_MEAL_CONTEXT))).isTrue()
        assertThat(MeasurementEntryCategory.ALL.includes(glucose)).isTrue()
    }

    @Test
    fun healthCategoriesKeepOnlyTheirOwnMetricsAndAcceptOnePositiveReading() {
        assertThat(MeasurementEntryCategory.VITALS.includes(type(MeasurementType.HEART_RATE))).isTrue()
        assertThat(MeasurementEntryCategory.VITALS.includes(type(MeasurementType.STEPS))).isFalse()
        assertThat(MeasurementEntryCategory.ACTIVITY.includes(type(MeasurementType.STEPS))).isTrue()
        assertThat(MeasurementEntryCategory.ACTIVITY.includes(type(MeasurementType.SLEEP_DURATION))).isFalse()
        assertThat(MeasurementEntryCategory.SLEEP.includes(type(MeasurementType.SLEEP_DURATION))).isTrue()
        assertThat(
            MeasurementEntryCategory.ACTIVITY.isComplete(
                types,
                mapOf(value(MeasurementType.STEPS, "1250")),
            )
        ).isTrue()
        assertThat(
            MeasurementEntryCategory.SLEEP.isComplete(
                types,
                mapOf(value(MeasurementType.SLEEP_DURATION, "0")),
            )
        ).isFalse()
    }

    @Test
    fun clinicalFormsRequirePositiveFiniteReadingsAndCompletePressurePair() {
        val bloodPressure = MeasurementEntryCategory.BLOOD_PRESSURE
        val sys = value(MeasurementType.SYSTOLIC_PRESSURE, "120")
        val dia = value(MeasurementType.DIASTOLIC_PRESSURE, "80")
        assertThat(bloodPressure.isComplete(types, mapOf(sys))).isFalse()
        assertThat(bloodPressure.isComplete(types, mapOf(sys, dia))).isTrue()
        assertThat(bloodPressure.isComplete(types, mapOf(sys, value(MeasurementType.DIASTOLIC_PRESSURE, "0")))).isFalse()
        val metabolic = MeasurementEntryCategory.GLUCOSE_URIC_ACID
        assertThat(metabolic.isComplete(types, emptyMap())).isFalse()
        assertThat(metabolic.isComplete(types, mapOf(value(MeasurementType.BLOOD_GLUCOSE, "NaN")))).isFalse()
        assertThat(metabolic.isComplete(types, mapOf(value(MeasurementType.URIC_ACID, "6.2")))).isTrue()
        val meal = value(MeasurementType.GLUCOSE_MEAL_CONTEXT, "after_meal")
        assertThat(metabolic.isComplete(types, mapOf(value(MeasurementType.URIC_ACID, "6.2"), meal))).isFalse()
        assertThat(metabolic.isComplete(types, mapOf(value(MeasurementType.BLOOD_GLUCOSE, "100"), meal))).isTrue()
    }

    @Test
    fun overviewCategoriesUseClinicalReadingsRatherThanSharedMetadataOrPulseAsAnchors() {
        val pressure = listOf(type(MeasurementType.SYSTOLIC_PRESSURE), type(MeasurementType.HEART_RATE))
        val glucose = listOf(type(MeasurementType.BLOOD_GLUCOSE), type(MeasurementType.COMMENT))
        val mixed = pressure + type(MeasurementType.WEIGHT) + type(MeasurementType.URIC_ACID)

        assertThat(MeasurementOverviewCategory.BLOOD_PRESSURE.matches(pressure)).isTrue()
        assertThat(MeasurementOverviewCategory.BODY.matches(pressure)).isFalse()
        assertThat(MeasurementOverviewCategory.GLUCOSE_URIC_ACID.matches(glucose)).isTrue()
        assertThat(MeasurementOverviewCategory.BODY.matches(glucose)).isFalse()
        assertThat(MeasurementOverviewCategory.BODY.matches(listOf(type(MeasurementType.GLUCOSE_MEAL_CONTEXT)))).isFalse()
        assertThat(MeasurementOverviewCategory.BODY.matches(listOf(type(MeasurementType.HEART_RATE)))).isFalse()
        assertThat(MeasurementOverviewCategory.VITALS.matches(listOf(type(MeasurementType.HEART_RATE)))).isTrue()
        assertThat(MeasurementOverviewCategory.BLOOD_PRESSURE.matches(listOf(type(MeasurementType.HEART_RATE)))).isFalse()
        assertThat(MeasurementOverviewCategory.ACTIVITY.matches(listOf(type(MeasurementType.STEPS)))).isTrue()
        assertThat(MeasurementOverviewCategory.SLEEP.matches(listOf(type(MeasurementType.SLEEP_DURATION)))).isTrue()
        assertThat(MeasurementOverviewCategory.BODY.matches(listOf(type(MeasurementType.STEPS)))).isFalse()
        assertThat(MeasurementOverviewCategory.BODY.matches(listOf(type(MeasurementType.SLEEP_DURATION)))).isFalse()
        assertThat(MeasurementOverviewCategory.BLOOD_PRESSURE.matches(mixed)).isTrue()
        assertThat(MeasurementOverviewCategory.GLUCOSE_URIC_ACID.matches(mixed)).isTrue()
    }
}
