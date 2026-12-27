/*
 * Insulin Tracker - Android insulin injection and weight tracker.
 * Copyright (C) 2026 imlinstress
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
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.example.insulintracker

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import java.time.LocalDate
import java.time.LocalDateTime

class InsulinWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        try {
            WidgetUpdater.update(context, appWidgetIds)
            safeEnqueue(context)
        } catch (e: Exception) {
            Log.e(TAG, "onUpdate failed", e)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle?
    ) {
        try {
            WidgetUpdater.update(context, intArrayOf(appWidgetId))
        } catch (e: Exception) {
            Log.e(TAG, "onAppWidgetOptionsChanged failed", e)
        }
    }

    override fun onEnabled(context: Context) {
        try { safeEnqueue(context) } catch (_: Exception) { }
    }

    override fun onDisabled(context: Context) {
        try { WidgetRefreshWorker.cancel(context) } catch (_: Exception) { }
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Match v4.3 (known working): let AppWidgetProvider dispatch standard actions first.
        try {
            super.onReceive(context, intent)
        } catch (e: Exception) {
            Log.e(TAG, "super.onReceive failed", e)
        }

        val action = intent.action ?: return
        try {
            when (action) {
                WidgetUpdater.ACTION_QUICK_ADD -> quickAdd(context)
                WidgetUpdater.ACTION_QUICK_REMOVE -> quickRemove(context)
                WidgetUpdater.ACTION_SHOW_WEIGHT_DAY -> showWeight(context, intent.getIntExtra(WidgetUpdater.EXTRA_DAY, -1))
                AppWidgetManager.ACTION_APPWIDGET_UPDATE,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_DATE_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.intent.action.TIME_SET" -> WidgetUpdater.update(context)
                else -> Unit
            }
        } catch (e: Exception) {
            Log.e(TAG, "onReceive action failed: $action", e)
            try { WidgetUpdater.update(context) } catch (_: Exception) { }
        }
    }

    private fun safeEnqueue(context: Context) {
        try { WidgetRefreshWorker.enqueue(context) } catch (_: Exception) { }
    }

    private fun quickAdd(context: Context) {
        val entry = InsulinEntry(
            id = System.currentTimeMillis(),
            dateTime = LocalDateTime.now(),
            doseUnits = SettingsStore.widgetDose(context),
            insulinType = SettingsStore.widgetType(context),
            note = "Quick add (widget)"
        )
        try {
            CsvStore.append(context, entry)
            WidgetUpdater.update(context)
            Toast.makeText(context, "Injection added: ${CsvStore.formatNum(entry.doseUnits)} u", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e(TAG, "quickAdd failed", e)
            try { Toast.makeText(context, "Could not save injection", Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
        }
    }

    private fun quickRemove(context: Context) {
        try {
            val entries = CsvStore.load(context)
            val last = entries.maxByOrNull { it.dateTime } ?: entries.maxByOrNull { it.id }
            if (last == null) {
                Toast.makeText(context, "No injection to remove", Toast.LENGTH_SHORT).show()
            } else {
                CsvStore.delete(context, last.id)
                WidgetUpdater.update(context)
                Toast.makeText(
                    context,
                    "Removed ${CsvStore.formatNum(last.doseUnits)} u (${CsvStore.formatDateTime(last.dateTime)})",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "quickRemove failed", e)
            try { Toast.makeText(context, "Could not remove injection", Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
        }
    }

    private fun showWeight(context: Context, day: Int) {
        try {
            val today = LocalDate.now()
            val monthStart = today.withDayOfMonth(1)
            val weights = WeightStore.load(context)
            val entry = if (day > 0) {
                val date = today.withDayOfMonth(day)
                weights.filter { it.dateTime.toLocalDate() == date }.maxByOrNull { it.dateTime }
            } else {
                weights.filter { !it.dateTime.toLocalDate().isBefore(monthStart) }
                    .maxByOrNull { it.dateTime }
            }
            val text = when {
                entry != null -> "${if (day > 0) "Day $day" else "Day ${entry.dateTime.dayOfMonth}"}: ${CsvStore.formatNum(entry.weightKg)} kg"
                day > 0 -> "Day $day: no weight"
                else -> "No weight this month"
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e(TAG, "showWeight failed", e)
            try { Toast.makeText(context, "Could not read weight log", Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
        }
    }

    companion object {
        private const val TAG = "InsulinWidget"
    }
}
