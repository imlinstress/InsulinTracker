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

import android.content.Context

object SettingsStore {
    private const val PREFS = "insulintracker_settings"
    private const val KEY_DOSE = "widget_default_dose"
    private const val KEY_TYPE = "widget_default_type"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun widgetDose(context: Context): Double {
        val value = prefs(context).getString(KEY_DOSE, "4") ?: "4"
        return value.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 } ?: 4.0
    }

    fun setWidgetDose(context: Context, dose: Double) {
        prefs(context).edit().putString(KEY_DOSE, CsvStore.formatNum(dose)).apply()
    }

    fun widgetType(context: Context): String {
        return prefs(context).getString(KEY_TYPE, "Rapid") ?: "Rapid"
    }

    fun setWidgetType(context: Context, type: String) {
        prefs(context).edit().putString(KEY_TYPE, type).apply()
    }

    private const val KEY_DARK = "dark_theme"

    fun isDarkTheme(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DARK, true)
    }

    fun setDarkTheme(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK, dark).apply()
    }

    private const val KEY_BG_COLOR = "widget_bg_color"
    private const val KEY_BG_ALPHA = "widget_bg_alpha"

    fun widgetBgColor(context: Context): Int {
        return prefs(context).getInt(KEY_BG_COLOR, 0)
    }

    fun setWidgetBgColor(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_BG_COLOR, color).apply()
    }

    fun widgetBgAlpha(context: Context): Float {
        return prefs(context).getFloat(KEY_BG_ALPHA, 1f).coerceIn(0.1f, 1f)
    }

    fun setWidgetBgAlpha(context: Context, alpha: Float) {
        prefs(context).edit().putFloat(KEY_BG_ALPHA, alpha.coerceIn(0.1f, 1f)).apply()
    }

    private const val KEY_WIDGET_THEME = "widget_theme_mode" // system|light|dark

    fun widgetThemeMode(context: Context): String {
        return prefs(context).getString(KEY_WIDGET_THEME, "system") ?: "system"
    }

    fun setWidgetThemeMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_WIDGET_THEME, mode).apply()
    }
}
