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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.health.openscale.core.data

import androidx.room.*

@Entity(
    foreignKeys = [
        ForeignKey(
            entity = User::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("userId"),
        Index(value = ["userId", "timestamp", "source"], unique = true)
    ]
)
data class Measurement(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val userId: Int,
    val timestamp: Long = System.currentTimeMillis(),
    /** interval/session 的結束時間；instant record 為 null。 */
    val endTimestamp: Long? = null,
    /** 原始 record 的時間語意；日彙總只在查詢與 UI 層產生。 */
    val recordKind: MeasurementRecordKind = MeasurementRecordKind.INSTANT,
    /** Where the measurement came from; kept when it is edited. */
    val source: MeasurementSource = MeasurementSource.Unknown,
)

enum class MeasurementRecordKind { INSTANT, INTERVAL, SESSION }
