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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Builds and pushes the home-screen widget.
 *
 * Reliability rules (from v4.0/v4.4/v5.0/v5.3 load failures):
 *  - Keep the exact v4.3 6-view layout in widget_insulin.xml (no added views/overlays).
 *  - Keep the single chart bitmap under RemoteViews' ~800,000-byte parcel limit.
 *  - Render the chart at near display pixel size (redrawn on resize) so all labels and
 *    numbers — Y/T <injections>/<dose>, hours, dose plot, weight axis, day numbers —
 *    stay sharp instead of being upscaled from a tiny bitmap.
 *  - Never let an update throw out of an AppWidgetProvider callback; on failure push a
 *    bitmap-free fallback.
 */
object WidgetUpdater {
    const val ACTION_QUICK_ADD = "com.example.insulintracker.QUICK_ADD_INJECTION"
    const val ACTION_QUICK_REMOVE = "com.example.insulintracker.QUICK_REMOVE_INJECTION"
    const val ACTION_SHOW_WEIGHT_DAY = "com.example.insulintracker.SHOW_WEIGHT_DAY"
    const val EXTRA_DAY = "weight_day"

    private const val TAG = "InsulinWidget"
    // ~480 KB as ARGB_8888: sharper than v5.2's 80,000 px cap, safely below
    // RemoteViews' ~800 KB single-parcel limit (240,000 px / ~960 KB broke v5.0).
    private const val MAX_CHART_PIXELS = 120_000
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    private fun providerName(ctx: Context) = ComponentName(ctx.packageName, InsulinWidgetProvider::class.java.name)

    fun currentDark(context: Context): Boolean {
        return when (SettingsStore.widgetThemeMode(context.applicationContext)) {
            "dark" -> true
            "light" -> false
            else -> {
                val uiMode = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                uiMode == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun update(context: Context, ids: IntArray? = null) {
        val ctx = context.applicationContext
        try {
            pushUpdate(ctx, ids)
        } catch (e: Exception) {
            Log.e(TAG, "Widget update failed", e)
            try { pushFallback(ctx, ids) } catch (e2: Exception) {
                Log.e(TAG, "Widget fallback update failed", e2)
            }
        }
    }

    private fun widgetIds(ctx: Context): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(providerName(ctx))

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun fmtDose(entries: List<InsulinEntry>): String =
        CsvStore.formatNum(entries.sumOf { it.doseUnits })

    private fun pushUpdate(ctx: Context, explicitIds: IntArray?) {
        val manager = AppWidgetManager.getInstance(ctx)
        val ids = explicitIds?.takeIf { it.isNotEmpty() } ?: widgetIds(ctx)
        if (ids.isEmpty()) return

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val yesterday = today.minusDays(1)
        val entries = try { CsvStore.load(ctx) } catch (e: Exception) {
            Log.w(TAG, "Could not read insulin_log.csv", e)
            mutableListOf<InsulinEntry>()
        }
        val weights = try { WeightStore.load(ctx) } catch (e: Exception) {
            Log.w(TAG, "Could not read weight_log.csv", e)
            mutableListOf<WeightEntry>()
        }.filter { it.weightKg.isFinite() }

        val todayEntries = entries.filter { it.dateTime.toLocalDate() == today }
        val ydayEntries = entries.filter { it.dateTime.toLocalDate() == yesterday }
        val todayDose = fmtDose(todayEntries)
        val ydayDose = fmtDose(ydayEntries)

        val daysInMonth = today.lengthOfMonth()
        val monthStart = today.withDayOfMonth(1)
        val monthWeights = Array<WeightEntry?>(daysInMonth + 1) { null }
        for (w in weights) {
            val d = w.dateTime.toLocalDate()
            if (d.year == monthStart.year && d.month == monthStart.month) {
                val day = d.dayOfMonth
                val prev = monthWeights[day]
                if (prev == null || w.dateTime.isAfter(prev.dateTime)) monthWeights[day] = w
            }
        }
        val monthDoses = DoubleArray(daysInMonth + 1)
        for (e in entries) {
            val d = e.dateTime.toLocalDate()
            if (d.year == monthStart.year && d.month == monthStart.month) {
                monthDoses[d.dayOfMonth] += e.doseUnits
            }
        }

        val dark = currentDark(ctx)
        val views = RemoteViews(ctx.packageName, R.layout.widget_insulin)

        val last = entries.maxByOrNull { it.dateTime }
        val lastLabel = last?.let {
            if (it.dateTime.toLocalDate() == today) it.dateTime.format(TIME_FMT)
            else it.dateTime.format(DATE_TIME_FMT)
        } ?: "--:--"
        views.setTextViewText(
            R.id.widget_title,
            "LAST $lastLabel  T${todayEntries.size}/${todayDose}u"
        )
        views.setViewVisibility(R.id.widget_legend, View.GONE)

        // Colors and custom background
        val muted = if (dark) Color.parseColor("#8A8A7A") else Color.parseColor("#666660")
        val addColor = if (dark) Color.parseColor("#39FF14") else Color.parseColor("#1B5E20")
        val customColor = SettingsStore.widgetBgColor(ctx)
        val bg = if (customColor != 0) customColor else Color.parseColor(if (dark) "#0D0D0D" else "#F5F5F0")
        val alpha = (SettingsStore.widgetBgAlpha(ctx) * 255).toInt().coerceIn(0, 255)
        views.setInt(R.id.widget_title, "setTextColor", muted)
        views.setInt(R.id.widget_add, "setTextColor", addColor)
        views.setInt(R.id.widget_root, "setBackgroundColor", (alpha shl 24) or (bg and 0xFFFFFF))
        views.setCharSequence(R.id.widget_add, "setText", "[ + ]")

        // Render chart near the widget's exact pixel size (redrawn on resize), capped to stay
        // below the RemoteViews parcel limit. Labels scale with canvas so they stay sharp.
        val opts = manager.getAppWidgetOptions(ids[0])
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        val padPx = 4f * density
        val marginPx = 2f * density
        val minWdp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
        val maxWdp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWdp)
        val minHdp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        val maxHdp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHdp)
        val widgetWpx = ((minWdp + maxWdp) / 2f) * density
        val widgetHpx = ((minHdp + maxHdp) / 2f) * density
        var w = (widgetWpx - 2f * padPx).toInt().coerceIn(280, 1400)
        var h = ((widgetHpx - 2f * padPx - marginPx) * (5f / 6f)).toInt().coerceIn(140, 800)
        val pixels = w * h
        if (pixels > MAX_CHART_PIXELS) {
            val factor = sqrt(MAX_CHART_PIXELS.toFloat() / pixels)
            w = (w * factor).toInt().coerceAtLeast(280)
            h = (h * factor).toInt().coerceAtLeast(140)
        }
        views.setImageViewBitmap(
            R.id.widget_bars,
            drawBars(
                todayEntries, ydayEntries, todayDose, ydayDose, monthDoses, monthWeights,
                daysInMonth, today.dayOfMonth, dark, w, h
            )
        )

        val flags = pendingFlags()
        views.setOnClickPendingIntent(
            R.id.widget_add,
            PendingIntent.getBroadcast(ctx, 100, Intent(ctx, InsulinWidgetProvider::class.java).apply {
                action = ACTION_QUICK_ADD
            }, flags)
        )
        views.setOnClickPendingIntent(
            R.id.widget_bars,
            PendingIntent.getBroadcast(ctx, 101, Intent(ctx, InsulinWidgetProvider::class.java).apply {
                action = ACTION_SHOW_WEIGHT_DAY
                putExtra(EXTRA_DAY, -1)
            }, flags)
        )
        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }?.let { launch ->
            val pi = PendingIntent.getActivity(ctx, 102, launch, flags)
            views.setOnClickPendingIntent(R.id.widget_title, pi)
        }

        manager.updateAppWidget(ids, views)
    }

    /** Minimal, bitmap-free RemoteViews pushed only if a normal update throws. */
    private fun pushFallback(ctx: Context, explicitIds: IntArray?) {
        val ids = explicitIds?.takeIf { it.isNotEmpty() } ?: widgetIds(ctx)
        if (ids.isEmpty()) return
        val views = RemoteViews(ctx.packageName, R.layout.widget_insulin)
        views.setTextViewText(R.id.widget_title, "INSULIN TRACKER")
        views.setViewVisibility(R.id.widget_legend, View.GONE)
        views.setTextViewText(R.id.widget_add, "[ + ]")
        views.setOnClickPendingIntent(
            R.id.widget_add,
            PendingIntent.getBroadcast(ctx, 100, Intent(ctx, InsulinWidgetProvider::class.java).apply {
                action = ACTION_QUICK_ADD
            }, pendingFlags())
        )
        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }?.let { launch ->
            val pi = PendingIntent.getActivity(ctx, 102, launch, pendingFlags())
            views.setOnClickPendingIntent(R.id.widget_title, pi)
        }
        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, views)
    }

    private fun colorForTime(hour: Int, dark: Boolean): Int = when (hour) {
        in 0..5 -> Color.parseColor(if (dark) "#3D5AFE" else "#304FFE")
        in 6..11 -> Color.parseColor(if (dark) "#FFB300" else "#FF8F00")
        in 12..17 -> Color.parseColor(if (dark) "#00E5FF" else "#00ACC1")
        else -> Color.parseColor(if (dark) "#D500F9" else "#AA00FF")
    }

    /**
     * All labels from v5.2 restored (Y/T, injections/dose, 0/6/12/18/24, D, W,
     * 70/74/79/83, even-day numbers) plus the daily amount injected bar plot.
     * Text sizes scale from the physical canvas dimensions so labels are sharp at any size.
     */
    private fun drawBars(
        today: List<InsulinEntry>,
        yesterday: List<InsulinEntry>,
        todayDose: String,
        ydayDose: String,
        monthDoses: DoubleArray,
        monthWeights: Array<WeightEntry?>,
        daysInMonth: Int,
        todayDay: Int,
        dark: Boolean,
        canvasW: Int,
        canvasH: Int
    ): Bitmap {
        val scale = min(canvasW / 700f, canvasH / 320f).coerceIn(0.55f, 2.4f)
        val bmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val labelColor = Color.parseColor(if (dark) "#F5F5F0" else "#111111")
        val muted = Color.parseColor(if (dark) "#F0F0E8" else "#111111")
        val track = Color.parseColor(if (dark) "#252525" else "#DCDCD4")
        val grid = Color.parseColor(if (dark) "#777777" else "#777770")

        fun monoPaint(size: Float, color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
        val labelPaint = monoPaint((30f * scale).coerceIn(13f, 44f), labelColor)
        val smallPaint = monoPaint((20f * scale).coerceIn(9f, 30f), muted)
        val countPaint = monoPaint((26f * scale).coerceIn(12f, 38f), labelColor)
        val gridLabelPaint = monoPaint((16f * scale).coerceIn(9f, 24f), muted).apply { textAlign = Paint.Align.RIGHT }
        val dayLabelPaint = monoPaint((16f * scale).coerceIn(9f, 24f), muted)

        val yLabel = "${yesterday.size}/$ydayDose"
        val tLabel = "${today.size}/$todayDose"
        val leftColW = max(labelPaint.measureText("W"), gridLabelPaint.measureText("83")) + 10f * scale
        val rightColW = max(countPaint.measureText(yLabel), countPaint.measureText(tLabel)) + 10f * scale
        val barLeft = leftColW + 6f * scale
        val barRight = (canvasW - rightColW - 4f * scale).coerceAtLeast(barLeft + 40f * scale)
        val barW = barRight - barLeft
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = max(1f, 1.2f * scale) }
        val slotW = barW / daysInMonth.toFloat()
        val barPad = max(1f, 1.2f * scale)

        // --- yesterday / today 24h injection bars (Y / T, count/dose at right) ---
        val injBarH = canvasH * 0.14f
        val injGap = canvasH * 0.025f
        val yTop = canvasH * 0.02f
        val tTop = yTop + injBarH + injGap
        fun drawInjectionBar(top: Float, label: String, totalLabel: String, list: List<InsulinEntry>) {
            val rect = RectF(barLeft, top, barRight, top + injBarH)
            canvas.drawRoundRect(rect, 6f * scale, 6f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = track })
            for (hour in listOf(6, 12, 18)) {
                val x = barLeft + (hour / 24f) * barW
                canvas.drawLine(x, top, x, top + injBarH, gridPaint)
            }
            val stripeW = max(6f * scale, barW / 120f)
            for (e in list.sortedBy { it.dateTime.toLocalTime() }) {
                val minutes = e.dateTime.hour * 60 + e.dateTime.minute
                val xCenter = barLeft + (minutes / 1440f) * barW
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorForTime(e.dateTime.hour, dark) }
                val left = (xCenter - stripeW / 2f).coerceAtLeast(barLeft + 2f * scale)
                val right = (xCenter + stripeW / 2f).coerceAtMost(barRight - 2f * scale)
                canvas.drawRoundRect(RectF(left, top + 2f * scale, right, top + injBarH - 2f * scale), 3f * scale, 3f * scale, p)
            }
            canvas.drawRoundRect(rect, 6f * scale, 6f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, 1.2f * scale)
                color = Color.parseColor(if (dark) "#AAAAAA" else "#555555")
            })
            val baseline = top + injBarH * 0.70f
            canvas.drawText(label, 4f * scale, baseline, labelPaint)
            canvas.drawText("$totalLabel u", barRight + 4f * scale, baseline, countPaint)
        }
        drawInjectionBar(yTop, "Y", yLabel, yesterday)
        drawInjectionBar(tTop, "T", tLabel, today)

        // --- hour labels ---
        val hourY = tTop + injBarH + 13f * scale
        canvas.drawText("0", barLeft - smallPaint.measureText("0") / 2f, hourY, smallPaint)
        canvas.drawText("6", barLeft + barW * 0.25f - smallPaint.measureText("6") / 2f, hourY, smallPaint)
        canvas.drawText("12", barLeft + barW * 0.5f - smallPaint.measureText("12") / 2f, hourY, smallPaint)
        canvas.drawText("18", barLeft + barW * 0.75f - smallPaint.measureText("18") / 2f, hourY, smallPaint)
        canvas.drawText("24", barRight - smallPaint.measureText("24"), hourY, smallPaint)

        // --- daily amount injected bar plot (D) ---
        val doseTop = hourY + 5f * scale
        val doseBottom = canvasH * 0.63f
        val dosePlotH = (doseBottom - doseTop).coerceAtLeast(24f * scale)
        val maxDose = (max(40.0, (monthDoses.maxOrNull() ?: 0.0) * 1.1) / 10.0).let { ceil(it) * 10.0 }
        for (frac in listOf(0f, 0.5f, 1f)) {
            val y = doseBottom - frac * dosePlotH
            canvas.drawLine(barLeft, y, barRight, y, gridPaint)
        }
        for (day in 1..daysInMonth) {
            val dose = monthDoses[day]
            if (dose <= 0.0) continue
            val norm = (dose / maxDose).toFloat().coerceIn(0f, 1f)
            val left = barLeft + (day - 1) * slotW + barPad
            val right = barLeft + day * slotW - barPad
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = doseColor(norm, dark, day == todayDay) }
            canvas.drawRoundRect(RectF(left, doseBottom - norm * dosePlotH, right.coerceAtLeast(left + 1f), doseBottom), 2f * scale, 2f * scale, p)
        }
        canvas.drawText("D", 4f * scale, doseTop + dosePlotH * 0.68f, labelPaint)
        canvas.drawText(CsvStore.formatNum(maxDose), barLeft - 4f * scale, doseTop + dosePlotH * 0.32f, gridLabelPaint)

        // --- monthly weight bars (W, previous design) ---
        val wTop = canvasH * 0.66f
        val wBottom = canvasH - 18f * scale
        val wPlotH = (wBottom - wTop).coerceAtLeast(30f * scale)
        val minW = 70.0
        val maxWkg = 83.0
        val range = maxWkg - minW
        fun yFor(kg: Double): Float = wBottom - ((kg - minW) / range).toFloat().coerceIn(0f, 1f) * wPlotH
        val gridKg = listOf(70.0, 74.33, 78.67, 83.0)
        val gridLabels = listOf("70", "74", "79", "83")
        for (i in gridKg.indices) {
            val y = yFor(gridKg[i])
            canvas.drawLine(barLeft, y, barRight, y, gridPaint)
            canvas.drawText(gridLabels[i], barLeft - 4f * scale, y + gridLabelPaint.textSize * 0.32f, gridLabelPaint)
        }
        for (day in 1..daysInMonth) {
            val entry = monthWeights[day] ?: continue
            val norm = ((entry.weightKg - minW) / range).toFloat().coerceIn(0f, 1f)
            val left = barLeft + (day - 1) * slotW + barPad
            val right = barLeft + day * slotW - barPad
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = weightColor(norm, dark, day == todayDay) }
            canvas.drawRoundRect(RectF(left, yFor(entry.weightKg), right.coerceAtLeast(left + 1f), wBottom), 2f * scale, 2f * scale, p)
        }
        canvas.drawText("W", 4f * scale, wTop + wPlotH * 0.68f, labelPaint)

        // --- day numbers ---
        for (day in 2..daysInMonth step 2) {
            val x = barLeft + ((day - 0.5f) / daysInMonth.toFloat()) * barW
            val label = day.toString()
            val tw = dayLabelPaint.measureText(label)
            canvas.drawText(label, (x - tw / 2f).coerceIn(barLeft, barRight - tw), canvasH - 3f * scale, dayLabelPaint)
        }
        return bmp
    }

    private fun doseColor(norm: Float, dark: Boolean, isToday: Boolean): Int {
        val boost = if (isToday) 40 else 0
        val dim = if (dark) 0 else -15
        return Color.rgb(
            (lerp(0, 255, norm) + boost + dim).coerceIn(0, 255),
            (lerp(190, 120, norm) + boost + dim).coerceIn(0, 255),
            (lerp(255, 40, norm) + boost + dim).coerceIn(0, 255)
        )
    }

    private fun weightColor(norm: Float, dark: Boolean, isToday: Boolean): Int {
        val r: Int
        val g: Int
        val b: Int
        if (norm < 0.5f) {
            val t = norm / 0.5f
            r = lerp(0, 102, t)
            g = lerp(200, 220, t)
            b = lerp(180, 80, t)
        } else {
            val t = (norm - 0.5f) / 0.5f
            r = lerp(102, 255, t)
            g = lerp(220, 160, t)
            b = lerp(80, 0, t)
        }
        val boost = if (isToday) 30 else 0
        val dim = if (dark) 0 else -20
        return Color.rgb(
            (r + boost + dim).coerceIn(0, 255),
            (g + boost + dim).coerceIn(0, 255),
            (b + boost + dim).coerceIn(0, 255)
        )
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).toInt()
}
