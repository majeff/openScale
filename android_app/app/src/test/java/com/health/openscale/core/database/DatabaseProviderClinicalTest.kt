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
package com.health.openscale.core.database

import android.content.ContentValues
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.health.openscale.core.data.ActivityLevel
import com.health.openscale.core.data.GenderType
import com.health.openscale.core.data.Measurement
import com.health.openscale.core.data.MeasurementType
import com.health.openscale.core.data.MeasurementValue
import com.health.openscale.core.data.User
import com.health.openscale.testutil.RoomTestSupport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertThrows
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseProviderClinicalTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: DatabaseRepository
    private lateinit var provider: DatabaseProvider
    private lateinit var uri: Uri
    private var userId = 0

    @Before
    fun setUp() = runBlocking {
        db = RoomTestSupport.inMemory(ApplicationProvider.getApplicationContext())
        repo = RoomTestSupport.repositoryFor(db)
        repo.insertAllMeasurementTypes(MeasurementType.seedRows())
        userId = repo.insertUser(
            User(name = "test", birthDate = 0, gender = GenderType.MALE, heightCm = 175f,
                activityLevel = ActivityLevel.MODERATE, useAssistedWeighing = false)
        ).toInt()
        provider = Robolectric.buildContentProvider(DatabaseProvider::class.java).create().get()
        DatabaseProvider::class.java.getDeclaredField("databaseRepository").apply {
            isAccessible = true
            set(provider, repo)
        }
        uri = Uri.parse("content://${DatabaseProvider.AUTHORITY}/measurements/$userId")
    }

    @After
    fun tearDown() = db.close()

    private fun values(time: Long, json: String? = null, weight: Float? = null) =
        ContentValues().apply {
            put("datetime", time)
            json?.let { put("values_json", it) }
            weight?.let { put("weight", it) }
        }

    @Test
    fun sameTimestampDifferentProviderSourcesRemainDistinct(): Unit = runBlocking {
        val first = values(1_000L, """[{"identity":"builtin.heart_rate","value":70}]""").apply {
            put("source", "Health Connect?externalId=record-a")
        }
        val second = values(1_000L, """[{"identity":"builtin.heart_rate","value":72}]""").apply {
            put("source", "Health Connect?externalId=record-b")
        }
        provider.insert(uri, first)
        provider.insert(uri, second)

        val saved = repo.getMeasurementsWithValuesForUser(userId).first()
        assertThat(saved).hasSize(2)
        assertThat(saved.map { it.measurement.timestamp }).containsExactly(1_000L, 1_000L)
        assertThat(saved.map { (it.measurement.source as com.health.openscale.core.data.MeasurementSource.Provider).service })
            .containsExactlyElementsIn(setOf(
                "Health Connect?externalId=record-a",
                "Health Connect?externalId=record-b"
            ))
    }

    @Test
    fun insertsClinicalReadingsWithoutInventingWeight() = runBlocking {
        provider.insert(uri, values(1_000L, """[
            {"identity":"builtin.systolic_pressure","value":120},
            {"identity":"builtin.diastolic_pressure","value":80},
            {"identity":"builtin.blood_glucose","value":100},
            {"identity":"builtin.uric_acid","value":6}
        ]"""))

        val saved = repo.getMeasurementsWithValuesForUser(userId).first().single()
        val byKey = saved.values.associate { it.type.key to it.value.floatValue }
        assertThat(byKey[MeasurementType.SYSTOLIC_PRESSURE]).isEqualTo(120f)
        assertThat(byKey[MeasurementType.DIASTOLIC_PRESSURE]).isEqualTo(80f)
        assertThat(byKey[MeasurementType.BLOOD_GLUCOSE]).isEqualTo(100f)
        assertThat(byKey[MeasurementType.URIC_ACID]).isEqualTo(6f)
        assertThat(byKey).doesNotContainKey(MeasurementType.WEIGHT)
    }

    @Test
    fun legacyWeightInsertAndClinicalUpdateKeepWeight() = runBlocking {
        provider.insert(uri, values(2_000L, weight = 70f))
        val changed = provider.update(uri, values(2_000L, """[{"identity":"builtin.blood_glucose","value":95}]"""), null, null)

        assertThat(changed).isEqualTo(1)
        val saved = repo.getMeasurementsWithValuesForUser(userId).first().single()
        val byKey = saved.values.associate { it.type.key to it.value.floatValue }
        assertThat(byKey[MeasurementType.WEIGHT]).isEqualTo(70f)
        assertThat(byKey[MeasurementType.BLOOD_GLUCOSE]).isEqualTo(95f)
    }

    @Test
    fun rejectsEmptyUnknownAndWeightlessFixedComposition() = runBlocking {
        provider.insert(uri, values(3_000L))
        provider.insert(uri, values(4_000L, """[{"identity":"unknown.type","value":1}]"""))
        provider.insert(uri, values(5_000L, """[{"identity":"builtin.blood_glucose","value":100}]""").apply {
            put("fat", 20f)
        })

        assertThat(repo.getMeasurementsWithValuesForUser(userId).first()).isEmpty()
    }

    @Test
    fun rejectsNonCanonicalClinicalUnitsBeforeWritingAnyValues() = runBlocking {
        val wrongUnit = """[{"identity":"builtin.blood_glucose","value":5.5,"unit":"mmol/L"}]"""
        assertThrows(IllegalArgumentException::class.java) {
            provider.insert(uri, values(6_000L, wrongUnit, weight = 70f))
        }
        assertThat(repo.getMeasurementsWithValuesForUser(userId).first()).isEmpty()

        provider.insert(uri, values(7_000L, weight = 70f))
        assertThrows(IllegalArgumentException::class.java) {
            provider.update(uri, values(7_000L, wrongUnit, weight = 80f), null, null)
        }
        val saved = repo.getMeasurementsWithValuesForUser(userId).first().single()
        assertThat(saved.values.first { it.type.key == MeasurementType.WEIGHT }.value.floatValue).isEqualTo(70f)
        assertThat(saved.values.none { it.type.key == MeasurementType.BLOOD_GLUCOSE }).isTrue()
    }

    @Test
    fun acceptsCanonicalClinicalUnits() = runBlocking {
        provider.insert(uri, values(8_000L, """[
            {"identity":"builtin.systolic_pressure","value":120,"unit":"mm[Hg]"},
            {"identity":"builtin.diastolic_pressure","value":80,"unit":"mm[Hg]"},
            {"identity":"builtin.blood_glucose","value":100,"unit":"mg/dL"},
            {"identity":"builtin.uric_acid","value":6,"unit":"mg/dL"}
        ]"""))
        assertThat(repo.getMeasurementsWithValuesForUser(userId).first()).hasSize(1)
    }

    @Test
    fun rejectsInvalidClinicalNumbersBeforeWriting() = runBlocking {
        listOf("0", "-1", "\"NaN\"", "1e100", "1e-100", "null").forEachIndexed { index, number ->
            val json = """[{"identity":"builtin.blood_glucose","value":$number,"unit":"mg/dL"}]"""
            assertThrows(IllegalArgumentException::class.java) {
                provider.insert(uri, values(9_000L + index, json, weight = 70f))
            }
        }
        assertThat(repo.getMeasurementsWithValuesForUser(userId).first()).isEmpty()
    }

    @Test
    fun duplicateValuesFailTheSnapshotInsteadOfReturningPartialData() = runBlocking {
        val weightId = repo.getAllMeasurementTypes().first().first { it.key == MeasurementType.WEIGHT }.id
        val id = repo.insertMeasurement(Measurement(userId = userId, timestamp = 10_000L)).toInt()
        repo.insertMeasurementValue(MeasurementValue(measurementId = id, typeId = weightId, floatValue = 70f))
        repo.insertMeasurementValue(MeasurementValue(measurementId = id, typeId = weightId, floatValue = 71f))

        assertThat(provider.query(uri, null, null, null, null)).isNull()
        assertThat(provider.query(uri, arrayOf("_ID", "datetime", "values_json"), null, null, null)).isNull()
    }

    @Test
    fun snapshotApiReportsV7AndDistinguishesEmptyFromQueryFailure() {
        val metaUri = Uri.parse("content://${DatabaseProvider.AUTHORITY}/meta")
        provider.query(metaUri, null, null, null, null)!!.use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(cursor.getColumnIndexOrThrow("apiVersion"))).isEqualTo(7)
        }

        provider.query(uri, null, null, null, null)!!.use { cursor ->
            assertThat(cursor.count).isEqualTo(0)
        }
        db.close()
        val usersUri = Uri.parse("content://${DatabaseProvider.AUTHORITY}/users")
        assertThat(provider.query(usersUri, null, null, null, null)).isNull()
        assertThat(provider.query(uri, null, null, null, null)).isNull()
    }

    @Test
    fun clinicalMergePersistsFieldSourceWithoutClaimingAnUnchangedManualValue() = runBlocking {
        val time = 11_000L
        provider.insert(uri, values(time, """[{"identity":"builtin.diastolic_pressure","value":80}]""", 70f))
        val incoming = """[
            {"identity":"builtin.systolic_pressure","value":120},
            {"identity":"builtin.diastolic_pressure","value":80}
        ]"""
        provider.update(uri, values(time, incoming).apply {
            put("source", "Health Connect Blood Pressure")
        }, null, null)

        val saved = repo.getMeasurementsWithValuesForUser(userId).first().single()
        val byKey = saved.values.associate { it.type.key to it.value }
        assertThat(byKey.getValue(MeasurementType.WEIGHT).source).isNull()
        assertThat(byKey.getValue(MeasurementType.DIASTOLIC_PRESSURE).source).isNull()
        val source = byKey.getValue(MeasurementType.SYSTOLIC_PRESSURE).source
        assertThat(source).endsWith("/Health Connect Blood Pressure")
        provider.query(uri, null, null, null, null)!!.use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            val json = org.json.JSONArray(cursor.getString(cursor.getColumnIndexOrThrow("values_json")))
            val pressure = (0 until json.length()).map { json.getJSONObject(it) }
                .single { it.getString("identity") == MeasurementType.SYSTOLIC_PRESSURE.identity }
            assertThat(pressure.getString("source")).isEqualTo(source)
        }
    }
}
