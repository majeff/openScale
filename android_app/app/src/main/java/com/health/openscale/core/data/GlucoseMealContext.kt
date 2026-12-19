/*
 * openScale
 * Copyright (C) 2026 openScale contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.health.openscale.core.data

import android.content.Context
import androidx.annotation.StringRes
import com.health.openscale.R

enum class GlucoseMealContext(val storedValue: String, @StringRes val label: Int) {
    FASTING("fasting", R.string.glucose_meal_fasting),
    BEFORE_MEAL("before_meal", R.string.glucose_meal_before),
    AFTER_MEAL("after_meal", R.string.glucose_meal_after),
    GENERAL("general", R.string.glucose_meal_general);

    companion object {
        fun fromStoredValue(value: String?): GlucoseMealContext? =
            entries.firstOrNull { it.storedValue == value }

        fun display(context: Context, value: String): String =
            fromStoredValue(value)?.let { context.getString(it.label) } ?: value
    }
}
