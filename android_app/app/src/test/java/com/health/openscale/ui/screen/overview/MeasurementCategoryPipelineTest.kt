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

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.ActivityLevel
import com.health.openscale.core.data.AggregationLevel
import com.health.openscale.core.data.GenderType
import com.health.openscale.core.data.Measurement
import com.health.openscale.core.data.MeasurementType
import com.health.openscale.core.data.MeasurementValue
import com.health.openscale.core.data.SmoothingAlgorithm
import com.health.openscale.core.data.User
import com.health.openscale.core.database.AppDatabase
import com.health.openscale.core.database.DatabaseRepository
import com.health.openscale.core.facade.MeasurementFacade
import com.health.openscale.core.model.AggregatedMeasurement
import com.health.openscale.testutil.Fixtures
import com.health.openscale.testutil.RoomTestSupport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MeasurementCategoryPipelineTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: AppDatabase
    private lateinit var repo: DatabaseRepository
    private lateinit var facade: MeasurementFacade
    private lateinit var types: List<MeasurementType>
    private var userId = 0
    private val day = Fixtures.ts(2025, 4, 7)
    private val nextDay = Fixtures.ts(2025, 4, 8)

    @Before
    fun setUp() = runBlocking {
        db = RoomTestSupport.inMemory(app)
        repo = RoomTestSupport.repositoryFor(db)
        repo.insertAllMeasurementTypes(MeasurementType.seedRows())
        types = repo.getAllMeasurementTypes().first()
        val settings = RoomTestSupport.settingsFacadeFor(
            scope, File(app.cacheDir, "category-${System.nanoTime()}.preferences_pb")
        )
        facade = RoomTestSupport.facadesFor(app, repo, settings).measurementFacade
        userId = repo.insertUser(
            User(
                name = "u", birthDate = 0L, gender = GenderType.MALE, heightCm = 175f,
                activityLevel = ActivityLevel.MODERATE, useAssistedWeighing = false,
            )
        ).toInt()
        insert(day + 1_000, pressure(120f), pulse(60))
        insert(day + 2_000, weight(70f), pulse(100))
        insert(day + 3_000, pressure(122f), pulse(80))
        insert(day + 4_000, pulse(120))
        insert(day + 5_000, weight(71f), pressure(124f), pulse(90))
        insert(day + 6_000, float(MeasurementType.BLOOD_GLUCOSE, 95f))
        insert(nextDay, pressure(125f), pulse(75))
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun type(key: MeasurementType.Key<*>) = types.first { it.key == key }
    private fun float(key: MeasurementType.Key<*>, value: Float) =
        MeasurementValue(measurementId = 0, typeId = type(key).id, floatValue = value)
    private fun pressure(value: Float) = float(MeasurementType.SYSTOLIC_PRESSURE, value)
    private fun weight(value: Float) = float(MeasurementType.WEIGHT, value)
    private fun pulse(value: Int) =
        MeasurementValue(measurementId = 0, typeId = type(MeasurementType.HEART_RATE).id, intValue = value)

    private suspend fun insert(timestamp: Long, vararg values: MeasurementValue) {
        val id = repo.insertMeasurement(Measurement(userId = userId, timestamp = timestamp)).toInt()
        values.forEach { repo.insertMeasurementValue(it.copy(measurementId = id)) }
    }

    private suspend fun pipeline(
        category: MeasurementOverviewCategory,
        level: AggregationLevel,
        start: Long? = null,
        end: Long? = null,
    ): List<AggregatedMeasurement> = facade.pipeline(
        userId = userId,
        measurementTypesFlow = flowOf(types),
        startTimeMillisFlow = flowOf(start),
        endTimeMillisFlow = flowOf(end),
        typesToSmoothFlow = flowOf(emptySet()),
        algorithmFlow = flowOf(SmoothingAlgorithm.NONE),
        alphaFlow = flowOf(0.5f),
        windowFlow = flowOf(5),
        maxGapDaysFlow = flowOf(7),
        aggregationLevelFlow = flowOf(level),
        measurementFilter = if (category == MeasurementOverviewCategory.ALL) null else {
            { measurement -> category.matches(measurement.values.map { it.type }) }
        },
    ).first()

    private fun AggregatedMeasurement.pulse(): Int? =
        enriched.measurementWithValues.values.first { it.type.key == MeasurementType.HEART_RATE }.value.intValue

    @Test
    fun categoryIsAppliedBeforeDailyAveragingAndCounting() = runBlocking {
        val pressure = pipeline(MeasurementOverviewCategory.BLOOD_PRESSURE, AggregationLevel.DAY).last()
        val body = pipeline(MeasurementOverviewCategory.BODY, AggregationLevel.DAY).single()
        val vitals = pipeline(MeasurementOverviewCategory.VITALS, AggregationLevel.DAY).last()
        val all = pipeline(MeasurementOverviewCategory.ALL, AggregationLevel.DAY).last()

        assertThat(pressure.aggregatedFromCount).isEqualTo(3)
        assertThat(pressure.pulse()).isEqualTo(77)
        assertThat(body.aggregatedFromCount).isEqualTo(2)
        assertThat(body.pulse()).isEqualTo(95)
        assertThat(vitals.aggregatedFromCount).isEqualTo(5)
        assertThat(vitals.pulse()).isEqualTo(90)
        assertThat(all.aggregatedFromCount).isEqualTo(6)
        assertThat(all.pulse()).isEqualTo(90)

        val raw = pipeline(
            MeasurementOverviewCategory.BLOOD_PRESSURE, AggregationLevel.NONE,
            pressure.periodStartMillis, pressure.periodEndMillis - 1,
        )
        assertThat(raw).hasSize(pressure.aggregatedFromCount)
        assertThat(raw.map { it.enriched.measurementWithValues.measurement.timestamp })
            .containsExactly(day + 1_000, day + 3_000, day + 5_000)
        Unit
    }

    @Test
    fun categoryIsAppliedBeforeCalculatingRawTrends() = runBlocking {
        val raw = pipeline(MeasurementOverviewCategory.BLOOD_PRESSURE, AggregationLevel.NONE)
        val entry = raw.first { it.enriched.measurementWithValues.measurement.timestamp == day + 3_000 }
        val difference = entry.enriched.valuesWithTrend.first {
            it.currentValue.type.key == MeasurementType.HEART_RATE
        }.difference
        assertThat(difference).isEqualTo(20f)
    }
}
