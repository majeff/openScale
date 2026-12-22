/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.ui.screen.components

import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.Measurement
import com.health.openscale.core.data.MeasurementType
import com.health.openscale.core.data.MeasurementValue
import com.health.openscale.core.model.AggregatedMeasurement
import com.health.openscale.core.model.EnrichedMeasurement
import com.health.openscale.core.model.MeasurementValueWithType
import com.health.openscale.core.model.MeasurementWithValues
import com.health.openscale.core.model.ValueWithDifference
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MeasurementChartSeriesTest {
    private val type = MeasurementType.seedRows()
        .first { it.key == MeasurementType.SYSTOLIC_PRESSURE }.copy(id = 1)

    private fun measurement(timestamp: Long, number: Float): EnrichedMeasurement {
        val value = MeasurementValueWithType(
            MeasurementValue(measurementId = 1, typeId = type.id, floatValue = number),
            type
        )
        return EnrichedMeasurement(
            measurementWithValues = MeasurementWithValues(Measurement(userId = 1, timestamp = timestamp), listOf(value)),
            measurementWithValuesProjected = emptyList(),
            valuesWithTrend = listOf(ValueWithDifference(currentValue = value))
        )
    }

    @Test
    fun sameDayMeasurementsKeepDistinctPositionsAndSelectionTimestamps() {
        val first = Instant.parse("2026-10-01T12:00:00Z").toEpochMilli()
        val second = first + 1
        val items = listOf(measurement(second, 130f), measurement(first, 120f))

        for (series in listOf(items.toRawChartSeries(listOf(type)), items.toSmoothedChartSeries(listOf(type)))) {
            val points = series.single().points
            assertThat(points.map { it.timestamp }).containsExactly(first, second).inOrder()
            assertThat(points[0].x).isLessThan(points[1].x)
            assertThat(chartSelectionTimestamp(series, points[0].x)).isEqualTo(first)
            assertThat(chartSelectionTimestamp(series, points[1].x)).isEqualTo(second)
            assertThat(chartSelectionTimestamp(series, points[1].x + 1)).isNull()
        }
    }

    @Test
    fun chartUsesRawTimestampsButPlacesAggregatesAtPeriodStart() {
        val first = Instant.parse("2026-10-01T12:00:00Z").toEpochMilli()
        val start = Instant.parse("2026-10-01T00:00:00Z").toEpochMilli()
        fun entry(timestamp: Long, id: Int) = AggregatedMeasurement(
            enriched = measurement(timestamp, 120f).let {
                it.copy(measurementWithValues = it.measurementWithValues.copy(
                    measurement = it.measurementWithValues.measurement.copy(id = id),
                ))
            },
            aggregatedFromCount = 1,
            periodStartMillis = start,
            periodEndMillis = start + 86_400_000,
            periodKey = "day",
        )
        val raw = listOf(entry(first, 1).forChart(), entry(first + 1, 2).forChart())
        val series = raw.toRawChartSeries(listOf(type)).single()
        assertThat(series.points.map { it.timestamp }).containsExactly(first, first + 1).inOrder()
        assertThat(chartSelectionTimestamp(listOf(series), series.points[1].x)).isEqualTo(first + 1)
        assertThat(entry(first, -1).forChart().measurementWithValues.measurement.timestamp).isEqualTo(start)
    }

    @Test
    fun coordinateRemainsOrderedAcrossDaylightSavingTransitions() {
        val zone = ZoneId.of("America/New_York")
        for ((earlier, later) in listOf(
            "2026-03-08T06:59:00Z" to "2026-03-08T07:00:00Z",
            "2026-11-01T05:30:00Z" to "2026-11-01T06:30:00Z"
        )) {
            val first = Instant.parse(earlier).toEpochMilli()
            val second = Instant.parse(later).toEpochMilli()
            assertThat(chartTimeCoordinate(first, zone)).isLessThan(chartTimeCoordinate(second, zone))
            assertThat(chartTimeCoordinate(first, zone).toLong())
                .isEqualTo(Instant.ofEpochMilli(first).atZone(zone).toLocalDate().toEpochDay())
        }
    }
}
