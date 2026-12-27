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

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

data class InsulinEntry(
    val id: Long,
    val dateTime: LocalDateTime,
    val doseUnits: Double,
    val insulinType: String,
    val note: String
)

data class WeightEntry(
    val id: Long,
    val dateTime: LocalDateTime,
    val weightKg: Double,
    val note: String
)

data class DailySummary(
    val date: LocalDate,
    val injectionCount: Int,
    val totalUnits: Double,
    val weightKg: Double? // latest weight for the day, if any
)

data class CalendarValue(val text: String, val color: Color)

data class BackupImport(
    val insulin: List<InsulinEntry>,
    val weights: List<WeightEntry>,
    val warnings: List<String>
)

object CsvStore {
    private const val FILE_NAME = "insulin_log.csv"
    private const val HEADER = "id,date_time,dose_units,insulin_type,note"
    private val DT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun file(context: Context): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        return File(dir, FILE_NAME)
    }

    fun load(context: Context): MutableList<InsulinEntry> {
        val f = file(context)
        if (!f.exists()) return mutableListOf()
        val lines = f.readLines()
        val result = mutableListOf<InsulinEntry>()
        for ((index, line) in lines.withIndex()) {
            if (index == 0 && line.trim().lowercase().startsWith("id,")) continue
            if (line.isBlank()) continue
            parseLine(line)?.let { result.add(it) }
        }
        return result
    }

    fun save(context: Context, entries: List<InsulinEntry>) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        for (e in entries.sortedByDescending { it.dateTime }) {
            sb.appendLine(toLine(e))
        }
        f.writeText(sb.toString())
    }

    fun append(context: Context, entry: InsulinEntry) {
        val entries = load(context)
        entries.add(entry)
        save(context, entries)
    }

    fun delete(context: Context, id: Long): List<InsulinEntry> {
        val entries = load(context).filter { it.id != id }
        save(context, entries)
        return entries.toMutableList()
    }

    fun formatDateTime(dt: LocalDateTime): String = dt.format(DT_FMT)

    fun parseDateTime(value: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(value.trim(), DT_FMT)
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(value.trim())
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    private fun toLine(e: InsulinEntry): String {
        return listOf(
            e.id.toString(),
            escape(formatDateTime(e.dateTime)),
            formatNum(e.doseUnits),
            escape(e.insulinType),
            escape(e.note)
        ).joinToString(",")
    }

    private fun parseLine(line: String): InsulinEntry? {
        val cols = parseCsvLine(line)
        if (cols.size < 4) return null
        val id = cols[0].trim().toLongOrNull() ?: return null
        val dt = parseDateTime(cols[1]) ?: return null
        val dose = cols[2].trim().replace(',', '.').toDoubleOrNull() ?: return null
        val type = cols.getOrNull(3)?.trim().orEmpty()
        val note = cols.getOrNull(4)?.trim().orEmpty()
        return InsulinEntry(id, dt, dose, type, note)
    }

    fun formatNum(value: Double): String {
        val r = round(value * 100.0) / 100.0
        return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
    }

    fun escape(value: String): String {
        val needs = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needs) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"'); i += 2; continue
                }
                c == '"' -> { inQuotes = !inQuotes }
                c == ',' && !inQuotes -> { out.add(cur.toString()); cur.setLength(0) }
                else -> cur.append(c)
            }
            i++
        }
        out.add(cur.toString())
        return out
    }
}

object WeightStore {
    private const val FILE_NAME = "weight_log.csv"
    private const val HEADER = "id,date_time,weight_kg,note"
    private val DT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun file(context: Context): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        return File(dir, FILE_NAME)
    }

    fun load(context: Context): MutableList<WeightEntry> {
        val f = file(context)
        if (!f.exists()) return mutableListOf()
        val result = mutableListOf<WeightEntry>()
        val lines = f.readLines()
        for ((index, line) in lines.withIndex()) {
            if (index == 0 && line.trim().lowercase().startsWith("id,")) continue
            if (line.isBlank()) continue
            parseLine(line)?.let { result.add(it) }
        }
        return result
    }

    fun save(context: Context, entries: List<WeightEntry>) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        for (e in entries.sortedByDescending { it.dateTime }) {
            sb.appendLine(toLine(e))
        }
        f.writeText(sb.toString())
    }

    fun append(context: Context, entry: WeightEntry) {
        val entries = load(context)
        entries.add(entry)
        save(context, entries)
    }

    fun delete(context: Context, id: Long): List<WeightEntry> {
        val entries = load(context).filter { it.id != id }
        save(context, entries)
        return entries.toMutableList()
    }

    private fun toLine(e: WeightEntry): String {
        return listOf(
            e.id.toString(),
            CsvStore.escape(e.dateTime.format(DT_FMT)),
            CsvStore.formatNum(e.weightKg),
            CsvStore.escape(e.note)
        ).joinToString(",")
    }

    private fun parseLine(line: String): WeightEntry? {
        val cols = CsvStore.parseCsvLine(line)
        if (cols.size < 3) return null
        val id = cols[0].trim().toLongOrNull() ?: return null
        val dt = parseDateTime(cols[1]) ?: return null
        val w = cols[2].trim().replace(',', '.').toDoubleOrNull() ?: return null
        val note = cols.getOrNull(3)?.trim().orEmpty()
        return WeightEntry(id, dt, w, note)
    }

    private fun parseDateTime(value: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(value.trim(), DT_FMT)
        } catch (_: DateTimeParseException) {
            try { LocalDateTime.parse(value.trim()) } catch (_: DateTimeParseException) { null }
        }
    }

    fun formatDateTime(dt: LocalDateTime): String = dt.format(DT_FMT)
}

/** Round-trip CSV backup: reads files exported by this app (or compatible CSVs). */
object BackupCsv {
    enum class Kind { INSULIN, WEIGHT, UNKNOWN }

    private val ALT_FORMATS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd")
    )

    fun kind(text: String): Kind {
        val first = text.lineSequence().map { it.trimStart('\uFEFF').trim() }.firstOrNull { it.isNotBlank() }
            ?: return Kind.UNKNOWN
        val cells = CsvStore.parseCsvLine(first).map { it.trim().lowercase() }
        if (cells.any { it.contains("dose_units") }) return Kind.INSULIN
        if (cells.any { it.contains("weight_kg") }) return Kind.WEIGHT
        // Headerless CSV: 5 columns = injection, 4 columns = weight.
        return when (cells.size) {
            5 -> Kind.INSULIN
            4 -> Kind.WEIGHT
            else -> Kind.UNKNOWN
        }
    }

    fun parseInsulin(text: String): List<InsulinEntry> {
        val out = mutableListOf<InsulinEntry>()
        var lineNo = 0
        for (raw in text.split('\n', '\r')) {
            lineNo++
            val line = if (lineNo == 1) raw.trimStart('\uFEFF') else raw
            if (line.isBlank()) continue
            val cols = CsvStore.parseCsvLine(line)
            if (lineNo == 1 && isHeader(cols, "dose_units")) continue
            if (cols.size < 4) continue
            val id = cols[0].trim().toLongOrNull() ?: (lineNo.toLong())
            val dt = parseDateTime(cols[1]) ?: continue
            val dose = cols[2].trim().replace(',', '.').toDoubleOrNull() ?: continue
            if (!dose.isFinite() || dose <= 0.0) continue
            val type = cols.getOrNull(3)?.trim().orEmpty()
            val note = cols.getOrNull(4)?.trim().orEmpty()
            out.add(InsulinEntry(id, dt, dose, type, note))
        }
        return out
    }

    fun parseWeight(text: String): List<WeightEntry> {
        val out = mutableListOf<WeightEntry>()
        var lineNo = 0
        for (raw in text.split('\n', '\r')) {
            lineNo++
            val line = if (lineNo == 1) raw.trimStart('\uFEFF') else raw
            if (line.isBlank()) continue
            val cols = CsvStore.parseCsvLine(line)
            if (lineNo == 1 && isHeader(cols, "weight_kg")) continue
            if (cols.size < 3) continue
            val id = cols[0].trim().toLongOrNull() ?: (lineNo.toLong())
            val dt = parseDateTime(cols[1]) ?: continue
            val weight = cols[2].trim().replace(',', '.').toDoubleOrNull() ?: continue
            if (!weight.isFinite() || weight <= 0.0) continue
            val note = cols.getOrNull(3)?.trim().orEmpty()
            out.add(WeightEntry(id, dt, weight, note))
        }
        return out
    }

    private fun isHeader(cols: List<String>, marker: String): Boolean =
        cols.any { it.trim().lowercase().contains(marker) }

    private fun parseDateTime(value: String): LocalDateTime? {
        CsvStore.parseDateTime(value)?.let { return it }
        val s = value.trim()
        for (fmt in ALT_FORMATS) {
            try { return LocalDateTime.parse(s, fmt) } catch (_: DateTimeParseException) { }
            if (fmt == ALT_FORMATS.last()) {
                try { return LocalDate.parse(s, fmt).atStartOfDay() } catch (_: DateTimeParseException) { }
            }
        }
        return null
    }

    /** Merge incoming rows, assigning fresh ids on collision so no existing entry is overwritten. */
    fun mergeInsulin(existing: List<InsulinEntry>, incoming: List<InsulinEntry>): List<InsulinEntry> {
        val out = existing.toMutableList()
        val byId = out.associateBy { it.id }.toMutableMap()
        var nextId = (out.maxOfOrNull { it.id } ?: 0L) + 1L
        for (e in incoming) {
            val cur = byId[e.id]
            if (cur == null) {
                out.add(e); byId[e.id] = e
            } else if (cur != e) {
                val copy = e.copy(id = nextId++)
                out.add(copy); byId[copy.id] = copy
            }
        }
        return out
    }

    fun mergeWeight(existing: List<WeightEntry>, incoming: List<WeightEntry>): List<WeightEntry> {
        val out = existing.toMutableList()
        val byId = out.associateBy { it.id }.toMutableMap()
        var nextId = (out.maxOfOrNull { it.id } ?: 0L) + 1L
        for (e in incoming) {
            val cur = byId[e.id]
            if (cur == null) {
                out.add(e); byId[e.id] = e
            } else if (cur != e) {
                val copy = e.copy(id = nextId++)
                out.add(copy); byId[copy.id] = copy
            }
        }
        return out
    }
}

object Stats {
    fun pearson(xs: List<Double>, ys: List<Double>): Double? {
        if (xs.size != ys.size || xs.size < 3) return null
        val n = xs.size
        val mx = xs.average()
        val my = ys.average()
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        if (sxx <= 0.0 || syy <= 0.0) return null
        return (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0)
    }

    /**
     * Partial correlation between x and y controlling for z.
     * r_xy.z = (r_xy - r_xz * r_yz) / sqrt((1 - r_xz^2) * (1 - r_yz^2))
     */
    fun partialCorrelation(xs: List<Double>, ys: List<Double>, zs: List<Double>): Double? {
        if (xs.size != ys.size || xs.size != zs.size || xs.size < 4) return null
        val rxy = pearson(xs, ys) ?: return null
        val rxz = pearson(xs, zs) ?: return null
        val ryz = pearson(ys, zs) ?: return null
        val denom = sqrt((1 - rxz * rxz) * (1 - ryz * ryz))
        if (denom <= 1e-9) return null
        return ((rxy - rxz * ryz) / denom).coerceIn(-1.0, 1.0)
    }

    fun formatR(r: Double?): String {
        if (r == null || r.isNaN()) return "n/a"
        val v = round(r * 1000.0) / 1000.0
        return String.format(Locale.US, "%.3f", v)
    }

    fun strength(r: Double?): String {
        if (r == null) return "insufficient data"
        val a = abs(r)
        return when {
            a < 0.2 -> "very weak"
            a < 0.4 -> "weak"
            a < 0.6 -> "moderate"
            a < 0.8 -> "strong"
            else -> "very strong"
        }
    }
}

fun buildDailySummaries(entries: List<InsulinEntry>, weights: List<WeightEntry>): List<DailySummary> {
    val byDayInj = entries.groupBy { it.dateTime.toLocalDate() }
    val byDayW = weights.groupBy { it.dateTime.toLocalDate() }
    val allDates = (byDayInj.keys + byDayW.keys).toSet()
    return allDates.map { date ->
        val inj = byDayInj[date].orEmpty()
        val ws = byDayW[date].orEmpty().sortedBy { it.dateTime }
        DailySummary(
            date = date,
            injectionCount = inj.size,
            totalUnits = inj.sumOf { it.doseUnits },
            weightKg = ws.lastOrNull()?.weightKg
        )
    }.sortedByDescending { it.date }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var darkTheme by remember { mutableStateOf(SettingsStore.isDarkTheme(this)) }
            val colors = if (darkTheme) darkColorScheme() else lightColorScheme()
            val activity = LocalContext.current as Activity
            DisposableEffect(darkTheme) {
                val window = activity.window
                window.statusBarColor = if (darkTheme) android.graphics.Color.parseColor("#121212")
                                        else android.graphics.Color.parseColor("#FFFFFF")
                WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightStatusBars = !darkTheme
                onDispose { }
            }
            MaterialTheme(colorScheme = colors) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    InsulinApp(darkTheme = darkTheme, onToggleTheme = {
                        darkTheme = !darkTheme
                        SettingsStore.setDarkTheme(this@MainActivity, darkTheme)
                        WidgetUpdater.update(this@MainActivity)
                    })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsulinApp(darkTheme: Boolean, onToggleTheme: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<InsulinEntry>>(CsvStore.load(context)) }
    var weights by remember { mutableStateOf<List<WeightEntry>>(WeightStore.load(context)) }

    // Injection form
    var doseText by remember { mutableStateOf("") }
    var insulinType by remember { mutableStateOf("Rapid") }
    var note by remember { mutableStateOf("") }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var selectedTime by remember { mutableStateOf(LocalTime.now().withSecond(0).withNano(0)) }
    var typeExpanded by remember { mutableStateOf(false) }
    val typeOptions = listOf("Rapid", "Long-acting", "Intermediate", "Mixed", "Other")

    // Weight form
    var weightText by remember { mutableStateOf("") }
    var weightDate by remember { mutableStateOf(LocalDate.now()) }
    var weightNote by remember { mutableStateOf("") }

    // Keep the new-entry date/time synchronized with the real clock unless the user picked a custom value.
    var injectionDateAuto by remember { mutableStateOf(true) }
    var injectionTimeAuto by remember { mutableStateOf(true) }
    var weightDateAuto by remember { mutableStateOf(true) }

    fun syncFormsToNow() {
        val now = LocalDateTime.now()
        if (injectionDateAuto) selectedDate = now.toLocalDate()
        if (injectionTimeAuto) selectedTime = now.toLocalTime().withSecond(0).withNano(0)
        if (weightDateAuto) weightDate = now.toLocalDate()
    }

    fun resetFormsToNow() {
        val now = LocalDateTime.now()
        selectedDate = now.toLocalDate()
        selectedTime = now.toLocalTime().withSecond(0).withNano(0)
        weightDate = now.toLocalDate()
        injectionDateAuto = true
        injectionTimeAuto = true
        weightDateAuto = true
    }

    // Widget settings
    var showWidgetSettings by remember { mutableStateOf(false) }
    var widgetDoseText by remember { mutableStateOf(CsvStore.formatNum(SettingsStore.widgetDose(context))) }
    var widgetType by remember { mutableStateOf(SettingsStore.widgetType(context)) }
    var widgetTypeExpanded by remember { mutableStateOf(false) }
    var widgetThemeMode by remember { mutableStateOf(SettingsStore.widgetThemeMode(context)) }
    val storedWidgetBg = SettingsStore.widgetBgColor(context)
    var widgetBgR by remember { mutableStateOf(if (storedWidgetBg == 0) 13 else android.graphics.Color.red(storedWidgetBg)) }
    var widgetBgG by remember { mutableStateOf(if (storedWidgetBg == 0) 13 else android.graphics.Color.green(storedWidgetBg)) }
    var widgetBgB by remember { mutableStateOf(if (storedWidgetBg == 0) 13 else android.graphics.Color.blue(storedWidgetBg)) }
    var widgetBgAlpha by remember { mutableStateOf(SettingsStore.widgetBgAlpha(context)) }

    // Calendar state
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(LocalDate.now()) }

    // Foldable sections (folded by default on launch)
    var showNewInjection by remember { mutableStateOf(false) }
    var showDailyWeight by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showInjectionHistory by remember { mutableStateOf(false) }
    var showWeightHistory by remember { mutableStateOf(false) }

    // Edit dialog state
    var editingInjection by remember { mutableStateOf<InsulinEntry?>(null) }
    var editingWeight by remember { mutableStateOf<WeightEntry?>(null) }
    var editDoseText by remember { mutableStateOf("") }
    var editInjectionType by remember { mutableStateOf("Rapid") }
    var editInjectionNote by remember { mutableStateOf("") }
    var editInjectionDate by remember { mutableStateOf(LocalDate.now()) }
    var editInjectionTime by remember { mutableStateOf(LocalTime.of(8, 0)) }
    var editWeightText by remember { mutableStateOf("") }
    var editWeightNote by remember { mutableStateOf("") }
    var editWeightDate by remember { mutableStateOf(LocalDate.now()) }
    var editTypeExpanded by remember { mutableStateOf(false) }

    // Backup & restore
    var pendingImport by remember { mutableStateOf<BackupImport?>(null) }

    val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun refresh() {
        entries = CsvStore.load(context)
        weights = WeightStore.load(context)
        WidgetUpdater.update(context)
    }

    LaunchedEffect(Unit) {
        resetFormsToNow()
        WidgetUpdater.update(context)
        try { WidgetRefreshWorker.enqueue(context) } catch (_: Exception) { }
    }

    // While an entry form is open, refresh auto date/time so it always matches the device clock,
    // even if the app stays in the foreground across minute/day boundaries.
    LaunchedEffect(showNewInjection, showDailyWeight) {
        if (showNewInjection || showDailyWeight) {
            while (true) {
                syncFormsToNow()
                delay(15_000)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                syncFormsToNow()
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun pickDate(current: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, day ->
            onPick(LocalDate.of(y, m + 1, day))
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    fun pickTime() {
        val t = selectedTime
        TimePickerDialog(context, { _, h, min ->
            injectionTimeAuto = false
            selectedTime = LocalTime.of(h, min)
        }, t.hour, t.minute, true).show()
    }

    fun saveEntry() {
        val dose = doseText.trim().replace(',', '.').toDoubleOrNull()
        if (dose == null || dose <= 0) {
            Toast.makeText(context, "Enter a valid dose (units)", Toast.LENGTH_SHORT).show()
            return
        }
        val dt = LocalDateTime.of(selectedDate, selectedTime)
        val entry = InsulinEntry(
            id = System.currentTimeMillis(),
            dateTime = dt,
            doseUnits = dose,
            insulinType = insulinType,
            note = note.trim()
        )
        CsvStore.append(context, entry)
        doseText = ""
        note = ""
        resetFormsToNow()
        refresh()
        Toast.makeText(context, "Injection saved to CSV", Toast.LENGTH_SHORT).show()
    }

    fun saveWeight() {
        val w = weightText.trim().replace(',', '.').toDoubleOrNull()
        if (w == null || w <= 0) {
            Toast.makeText(context, "Enter a valid weight (kg)", Toast.LENGTH_SHORT).show()
            return
        }
        val dt = LocalDateTime.of(weightDate, LocalTime.of(8, 0))
        val entry = WeightEntry(
            id = System.currentTimeMillis(),
            dateTime = dt,
            weightKg = w,
            note = weightNote.trim()
        )
        WeightStore.append(context, entry)
        weightText = ""
        weightNote = ""
        weightDate = LocalDate.now()
        weightDateAuto = true
        refresh()
        Toast.makeText(context, "Weight saved to CSV", Toast.LENGTH_SHORT).show()
    }

    fun saveWidgetSettings() {
        val dose = widgetDoseText.trim().replace(',', '.').toDoubleOrNull()
        if (dose == null || dose <= 0) {
            Toast.makeText(context, "Enter a valid widget dose", Toast.LENGTH_SHORT).show()
            return
        }
        SettingsStore.setWidgetDose(context, dose)
        SettingsStore.setWidgetType(context, widgetType)
        SettingsStore.setWidgetThemeMode(context, widgetThemeMode)
        // Leave the background unset when it matches the default, so dark/light mode controls it.
        val isDefaultBg = widgetBgR == 13 && widgetBgG == 13 && widgetBgB == 13 && widgetBgAlpha >= 0.99f
        val rgb = if (isDefaultBg) 0 else (255 shl 24) or (widgetBgR shl 16) or (widgetBgG shl 8) or widgetBgB
        SettingsStore.setWidgetBgColor(context, rgb)
        SettingsStore.setWidgetBgAlpha(context, widgetBgAlpha)
        WidgetUpdater.update(context)
        Toast.makeText(context, "Widget settings updated", Toast.LENGTH_SHORT).show()
    }

    fun resetWidgetBackground() {
        SettingsStore.setWidgetBgColor(context, 0)
        SettingsStore.setWidgetBgAlpha(context, 1f)
        widgetBgR = 13
        widgetBgG = 13
        widgetBgB = 13
        widgetBgAlpha = 1f
        WidgetUpdater.update(context)
    }

    fun startEditInjection(entry: InsulinEntry) {
        editingInjection = entry
        editDoseText = CsvStore.formatNum(entry.doseUnits)
        editInjectionType = entry.insulinType
        editInjectionNote = entry.note
        editInjectionDate = entry.dateTime.toLocalDate()
        editInjectionTime = entry.dateTime.toLocalTime()
    }

    fun saveEditedInjection() {
        val original = editingInjection ?: return
        val dose = editDoseText.trim().replace(',', '.').toDoubleOrNull()
        if (dose == null || dose <= 0) {
            Toast.makeText(context, "Enter a valid dose (units)", Toast.LENGTH_SHORT).show()
            return
        }
        val updated = original.copy(
            dateTime = LocalDateTime.of(editInjectionDate, editInjectionTime),
            doseUnits = dose,
            insulinType = editInjectionType,
            note = editInjectionNote.trim()
        )
        val current = CsvStore.load(context)
        val index = current.indexOfFirst { it.id == original.id }
        if (index >= 0) current[index] = updated else current.add(updated)
        CsvStore.save(context, current)
        editingInjection = null
        refresh()
        Toast.makeText(context, "Injection updated", Toast.LENGTH_SHORT).show()
    }

    fun startEditWeight(entry: WeightEntry) {
        editingWeight = entry
        editWeightText = CsvStore.formatNum(entry.weightKg)
        editWeightNote = entry.note
        editWeightDate = entry.dateTime.toLocalDate()
    }

    fun saveEditedWeight() {
        val original = editingWeight ?: return
        val w = editWeightText.trim().replace(',', '.').toDoubleOrNull()
        if (w == null || w <= 0) {
            Toast.makeText(context, "Enter a valid weight (kg)", Toast.LENGTH_SHORT).show()
            return
        }
        val updated = original.copy(
            dateTime = LocalDateTime.of(editWeightDate, original.dateTime.toLocalTime()),
            weightKg = w,
            note = editWeightNote.trim()
        )
        val current = WeightStore.load(context)
        val index = current.indexOfFirst { it.id == original.id }
        if (index >= 0) current[index] = updated else current.add(updated)
        WeightStore.save(context, current)
        editingWeight = null
        refresh()
        Toast.makeText(context, "Weight updated", Toast.LENGTH_SHORT).show()
    }

    fun shareAll() {
        // ensure files exist
        CsvStore.save(context, entries)
        WeightStore.save(context, weights)
        val f = CsvStore.file(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Insulin log CSV")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export / Share insulin CSV"))
    }

    fun shareWeights() {
        WeightStore.save(context, weights)
        val f = WeightStore.file(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Weight log CSV")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export / Share weight CSV"))
    }

    fun exportBackup() {
        CsvStore.save(context, entries)
        WeightStore.save(context, weights)
        val uris = arrayListOf(
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", CsvStore.file(context)),
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", WeightStore.file(context))
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/csv"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Insulin Tracker CSV backup")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Export CSV backup"))
        } catch (_: Exception) {
            shareAll()
        }
    }

    fun saveBackupLocally() {
        CsvStore.save(context, entries)
        WeightStore.save(context, weights)
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
        val dirName = "InsulinTracker"
        val files = listOf(
            "insulin_log_$stamp.csv" to CsvStore.file(context).readText(),
            "weight_log_$stamp.csv" to WeightStore.file(context).readText()
        )
        try {
            for ((name, content) in files) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$dirName")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("MediaStore insert failed")
                    try {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(content.toByteArray(Charsets.UTF_8))
                        } ?: throw IOException("Could not open output stream")
                    } catch (e: Exception) {
                        context.contentResolver.delete(uri, null, null)
                        throw e
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), dirName)
                    if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create backup folder")
                    File(dir, name).writeText(content)
                }
            }
            Toast.makeText(
                context,
                "Backup saved to Downloads/$dirName (${files.joinToString { it.first }})",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            // Scoped-storage fallback: always writable, still visible to file managers under Downloads.
            try {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), dirName)
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create backup folder")
                for ((name, content) in files) File(dir, name).writeText(content)
                Toast.makeText(
                    context,
                    "Backup saved to app Downloads/$dirName (shared storage blocked: ${e.message})",
                    Toast.LENGTH_LONG
                ).show()
            } catch (_: Exception) {
                Toast.makeText(context, "Could not save backup: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importCsvFiles(uris: List<Uri>) {
        val importedInsulin = mutableListOf<InsulinEntry>()
        val importedWeights = mutableListOf<WeightEntry>()
        val warnings = mutableListOf<String>()
        for (uri in uris) {
            val name = uri.lastPathSegment ?: "CSV"
            try {
                val text = context.contentResolver.openInputStream(uri)?.use {
                    it.bufferedReader(Charsets.UTF_8).readText()
                } ?: run {
                    warnings.add("$name: could not read file")
                    continue
                }
                when (BackupCsv.kind(text)) {
                    BackupCsv.Kind.INSULIN -> {
                        val rows = BackupCsv.parseInsulin(text)
                        importedInsulin.addAll(rows)
                        if (rows.isEmpty()) warnings.add("$name: no valid injection rows")
                    }
                    BackupCsv.Kind.WEIGHT -> {
                        val rows = BackupCsv.parseWeight(text)
                        importedWeights.addAll(rows)
                        if (rows.isEmpty()) warnings.add("$name: no valid weight rows")
                    }
                    BackupCsv.Kind.UNKNOWN -> warnings.add("$name: unrecognized CSV format")
                }
            } catch (e: Exception) {
                warnings.add("$name: ${e.message ?: "read error"}")
            }
        }
        if (importedInsulin.isEmpty() && importedWeights.isEmpty()) {
            Toast.makeText(context, "No valid CSV data found to import", Toast.LENGTH_LONG).show()
            return
        }
        pendingImport = BackupImport(importedInsulin, importedWeights, warnings)
    }

    fun applyImport(replace: Boolean) {
        val data = pendingImport ?: return
        if (data.insulin.isNotEmpty()) {
            val target = if (replace) data.insulin
                         else BackupCsv.mergeInsulin(CsvStore.load(context), data.insulin)
            CsvStore.save(context, target)
        }
        if (data.weights.isNotEmpty()) {
            val target = if (replace) data.weights
                         else BackupCsv.mergeWeight(WeightStore.load(context), data.weights)
            WeightStore.save(context, target)
        }
        pendingImport = null
        refresh()
        Toast.makeText(
            context,
            "Imported ${data.insulin.size} injections, ${data.weights.size} weights",
            Toast.LENGTH_LONG
        ).show()
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> if (uris.isNotEmpty()) importCsvFiles(uris) }
    )

    val summaries = remember(entries, weights) { buildDailySummaries(entries, weights) }
    val summaryByDate = remember(summaries) { summaries.associateBy { it.date } }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Insulin Tracker", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showWidgetSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Widget settings")
                    }
                    TextButton(onClick = onToggleTheme) {
                        Text(if (darkTheme) "Light" else "Dark")
                    }
                }
            )
        }
    ) { innerPadding ->
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text(
                "Logs saved as CSV in: ${CsvStore.file(context).parent}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Backup & restore (CSV round-trip)
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Backup & restore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Save both CSV files locally to Downloads/InsulinTracker, share them, or import previously exported CSV files back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { saveBackupLocally() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save locally")
                        }
                        OutlinedButton(
                            onClick = { exportBackup() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Share backup")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("text/csv", "application/vnd.ms-excel", "text/plain", "*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import CSV")
                    }
                }
            }
        }

        // Injection input
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            showNewInjection = !showNewInjection
                            if (showNewInjection) resetFormsToNow()
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("New injection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(if (showNewInjection) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (showNewInjection) {
                    OutlinedTextField(
                        value = doseText,
                        onValueChange = { doseText = it },
                        label = { Text("Dose (units)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenuBox(expanded = typeExpanded, onExpandedChange = { typeExpanded = !typeExpanded }) {
                        OutlinedTextField(
                            value = insulinType,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Insulin type") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                            typeOptions.forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = {
                                    insulinType = option
                                    typeExpanded = false
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            pickDate(selectedDate) {
                                injectionDateAuto = false
                                selectedDate = it
                            }
                        }, modifier = Modifier.weight(1f)) {
                            Text("Date: ${selectedDate.format(dateFormatter)}")
                        }
                        OutlinedButton(onClick = { pickTime() }, modifier = Modifier.weight(1f)) {
                            Text("Time: ${selectedTime.format(timeFormatter)}")
                        }
                        OutlinedButton(onClick = { resetFormsToNow() }) {
                            Text("Now")
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { saveEntry() }) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save injection")
                        }
                        OutlinedButton(onClick = { shareAll() }) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Export insulin CSV")
                        }
                    }
                    }
                }
            }
        }

        // Weight input
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            showDailyWeight = !showDailyWeight
                            if (showDailyWeight) resetFormsToNow()
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Daily weight", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(if (showDailyWeight) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (showDailyWeight) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = { Text("Weight (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            pickDate(weightDate) {
                                weightDateAuto = false
                                weightDate = it
                            }
                        }, modifier = Modifier.weight(1f)) {
                            Text("Date: ${weightDate.format(dateFormatter)}")
                        }
                        OutlinedButton(onClick = { resetFormsToNow() }) {
                            Text("Now")
                        }
                    }
                    OutlinedTextField(
                        value = weightNote,
                        onValueChange = { weightNote = it },
                        label = { Text("Note (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { saveWeight() }) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save weight")
                        }
                        OutlinedButton(onClick = { shareWeights() }) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Export weight CSV")
                        }
                    }
                    }
                }
            }
        }


        // Calendar month view
        item {
            CalendarCard(
                month = month,
                summaryByDate = summaryByDate,
                selectedDay = selectedDay,
                expanded = showCalendar,
                onToggle = { showCalendar = !showCalendar },
                onPrev = { month = month.minusMonths(1) },
                onNext = { month = month.plusMonths(1) },
                onSelect = { selectedDay = it }
            )
        }

        // Stats & correlations
        item {
            StatsCard(entries = entries, weights = weights, summaries = summaries, expanded = showStats, onToggle = { showStats = !showStats })
        }

        // History
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { showInjectionHistory = !showInjectionHistory },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Injection history (${entries.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (showInjectionHistory) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showInjectionHistory) {
            if (entries.isEmpty()) {
                item { Text("No injections yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(entries.sortedByDescending { it.dateTime }, key = { it.id }) { entry ->
                    HistoryRow(
                        entry = entry,
                        onEdit = { startEditInjection(entry) },
                        onDelete = { entries = CsvStore.delete(context, entry.id); refresh() }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().clickable { showWeightHistory = !showWeightHistory },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Weight history (${weights.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (showWeightHistory) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showWeightHistory) {
            if (weights.isEmpty()) {
                item { Text("No weight entries yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(weights.sortedByDescending { it.dateTime }, key = { "w-${it.id}" }) { entry ->
                    WeightRow(
                        entry = entry,
                        onEdit = { startEditWeight(entry) },
                        onDelete = { weights = WeightStore.delete(context, entry.id); refresh() }
                    )
                }
            }
        }

    }
    }

    if (showWidgetSettings) {
        AlertDialog(
            onDismissRequest = { showWidgetSettings = false },
            title = { Text("Widget settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "The widget [ + ] logs an injection at the current time without opening the app. The widget shows 24h bars for yesterday/today and a monthly weight chart by calendar day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text("Widget theme", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("system", "light", "dark").forEach { mode ->
                            val selected = widgetThemeMode == mode
                            if (selected) {
                                Button(onClick = {
                                    widgetThemeMode = mode
                                    SettingsStore.setWidgetThemeMode(context, mode)
                                    WidgetUpdater.update(context)
                                }) { Text(mode.replaceFirstChar { it.uppercase() }) }
                            } else {
                                OutlinedButton(onClick = {
                                    widgetThemeMode = mode
                                    SettingsStore.setWidgetThemeMode(context, mode)
                                    WidgetUpdater.update(context)
                                }) { Text(mode.replaceFirstChar { it.uppercase() }) }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = widgetDoseText,
                        onValueChange = { widgetDoseText = it },
                        label = { Text("Quick-add dose (units)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    ExposedDropdownMenuBox(expanded = widgetTypeExpanded, onExpandedChange = { widgetTypeExpanded = !widgetTypeExpanded }) {
                        OutlinedTextField(
                            value = widgetType,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Default insulin type") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = widgetTypeExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = widgetTypeExpanded, onDismissRequest = { widgetTypeExpanded = false }) {
                            typeOptions.forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = {
                                    widgetType = option
                                    widgetTypeExpanded = false
                                })
                            }
                        }
                    }

                    Text("Widget background", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .background(
                                Color(widgetBgR, widgetBgG, widgetBgB, (widgetBgAlpha * 255).toInt()),
                                RoundedCornerShape(8.dp)
                            )
                    )
                    Text("Red: $widgetBgR")
                    Slider(value = widgetBgR.toFloat(), onValueChange = { widgetBgR = it.toInt() }, valueRange = 0f..255f)
                    Text("Green: $widgetBgG")
                    Slider(value = widgetBgG.toFloat(), onValueChange = { widgetBgG = it.toInt() }, valueRange = 0f..255f)
                    Text("Blue: $widgetBgB")
                    Slider(value = widgetBgB.toFloat(), onValueChange = { widgetBgB = it.toInt() }, valueRange = 0f..255f)
                    Text("Opacity: ${(widgetBgAlpha * 100).toInt()}%")
                    Slider(value = widgetBgAlpha, onValueChange = { widgetBgAlpha = it }, valueRange = 0.1f..1f)
                    TextButton(onClick = { resetWidgetBackground() }) {
                        Text("Use system default background")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    saveWidgetSettings()
                    showWidgetSettings = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showWidgetSettings = false }) { Text("Cancel") }
            }
        )
    }

    pendingImport?.let { data ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Import CSV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Found ${data.insulin.size} injection(s) and ${data.weights.size} weight(s).")
                    Text(
                        "Merge adds new entries and keeps existing ones (conflicting ids get new ids). Replace overwrites the current logs of the imported type(s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (data.warnings.isNotEmpty()) {
                        Text(
                            data.warnings.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { applyImport(replace = false) }) { Text("Merge") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { applyImport(replace = true) }) { Text("Replace") }
                    TextButton(onClick = { pendingImport = null }) { Text("Cancel") }
                }
            }
        )
    }

    // Edit dialogs
    editingInjection?.let { original ->
        EditInjectionDialog(
            entry = original,
            doseText = editDoseText,
            onDoseChange = { editDoseText = it },
            insulinType = editInjectionType,
            onTypeChange = { editInjectionType = it },
            note = editInjectionNote,
            onNoteChange = { editInjectionNote = it },
            date = editInjectionDate,
            onDatePick = { pickDate(editInjectionDate) { editInjectionDate = it } },
            time = editInjectionTime,
            onTimePick = {
                TimePickerDialog(context, { _, h, m -> editInjectionTime = LocalTime.of(h, m) },
                    editInjectionTime.hour, editInjectionTime.minute, true).show()
            },
            onDismiss = { editingInjection = null },
            onSave = { saveEditedInjection() },
            onDelete = {
                entries = CsvStore.delete(context, original.id)
                editingInjection = null
                refresh()
                Toast.makeText(context, "Injection deleted", Toast.LENGTH_SHORT).show()
            },
            typeOptions = typeOptions,
            typeExpanded = editTypeExpanded,
            onTypeExpandedChange = { editTypeExpanded = it },
            dateFormatter = dateFormatter,
            timeFormatter = timeFormatter
        )
    }

    editingWeight?.let { original ->
        EditWeightDialog(
            entry = original,
            weightText = editWeightText,
            onWeightChange = { editWeightText = it },
            note = editWeightNote,
            onNoteChange = { editWeightNote = it },
            date = editWeightDate,
            onDatePick = { pickDate(editWeightDate) { editWeightDate = it } },
            onDismiss = { editingWeight = null },
            onSave = { saveEditedWeight() },
            onDelete = {
                weights = WeightStore.delete(context, original.id)
                editingWeight = null
                refresh()
                Toast.makeText(context, "Weight entry deleted", Toast.LENGTH_SHORT).show()
            },
            dateFormatter = dateFormatter
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditInjectionDialog(
    entry: InsulinEntry,
    doseText: String,
    onDoseChange: (String) -> Unit,
    insulinType: String,
    onTypeChange: (String) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    date: LocalDate,
    onDatePick: () -> Unit,
    time: LocalTime,
    onTimePick: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    typeOptions: List<String>,
    typeExpanded: Boolean,
    onTypeExpandedChange: (Boolean) -> Unit,
    dateFormatter: DateTimeFormatter,
    timeFormatter: DateTimeFormatter
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit injection") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ID: ${entry.id} — original: ${CsvStore.formatDateTime(entry.dateTime)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = doseText, onValueChange = onDoseChange, label = { Text("Dose (units)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(expanded = typeExpanded, onExpandedChange = { onTypeExpandedChange(!typeExpanded) }) {
                    OutlinedTextField(value = insulinType, onValueChange = {}, readOnly = true, label = { Text("Insulin type") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { onTypeExpandedChange(false) }) {
                        typeOptions.forEach { option -> DropdownMenuItem(text = { Text(option) }, onClick = { onTypeChange(option); onTypeExpandedChange(false) }) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDatePick, modifier = Modifier.weight(1f)) { Text(date.format(dateFormatter)) }
                    OutlinedButton(onClick = onTimePick, modifier = Modifier.weight(1f)) { Text(time.format(timeFormatter)) }
                }
                OutlinedTextField(value = note, onValueChange = onNoteChange, label = { Text("Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun EditWeightDialog(
    entry: WeightEntry,
    weightText: String,
    onWeightChange: (String) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    date: LocalDate,
    onDatePick: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    dateFormatter: DateTimeFormatter
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit weight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ID: ${entry.id} — original: ${WeightStore.formatDateTime(entry.dateTime)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = weightText, onValueChange = onWeightChange, label = { Text("Weight (kg)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = onDatePick, modifier = Modifier.fillMaxWidth()) { Text(date.format(dateFormatter)) }
                OutlinedTextField(value = note, onValueChange = onNoteChange, label = { Text("Note") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun FoldableSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                content()
            }
        }
    }
}

@Composable
fun CalendarCard(
    month: YearMonth,
    summaryByDate: Map<LocalDate, DailySummary>,
    selectedDay: LocalDate?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelect: (LocalDate) -> Unit
) {
    var expandStep by remember { mutableStateOf(0) }

    fun valuesFor(summary: DailySummary?, primary: Color, tertiary: Color): List<CalendarValue> {
        if (summary == null) return emptyList()
        val out = mutableListOf<CalendarValue>()
        if (summary.injectionCount > 0) {
            out.add(CalendarValue("${summary.injectionCount} inj", primary))
        }
        if (summary.totalUnits > 0.0) {
            out.add(CalendarValue("${CsvStore.formatNum(summary.totalUnits)}u", primary))
        }
        if (summary.weightKg != null) {
            out.add(CalendarValue("${CsvStore.formatNum(summary.weightKg)}kg", tertiary))
        }
        return out
    }

    fun handleTap(date: LocalDate, primary: Color, tertiary: Color) {
        val count = valuesFor(summaryByDate[date], primary, tertiary).size
        expandStep = if (selectedDay == date) {
            if (count == 0 || expandStep >= count) 0 else expandStep + 1
        } else {
            if (count == 0) 0 else 1
        }
        onSelect(date)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().clickable { onToggle() }, verticalAlignment = Alignment.CenterVertically) {
                Text("Month view", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (expanded) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onPrev) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month") }
                Text(
                    month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                IconButton(onClick = onNext) { Icon(Icons.Default.ChevronRight, contentDescription = "Next month") }
            }

            val daysOfWeek = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            Row(modifier = Modifier.fillMaxWidth()) {
                for (d in daysOfWeek) {
                    Text(
                        d,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val first = month.atDay(1)
            val last = month.atEndOfMonth()
            val startOffset = (first.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7 // 0=Mon
            val totalDays = last.dayOfMonth
            val totalCells = startOffset + totalDays
            val rows = (totalCells + 6) / 7

            var dayNum = 1
            for (row in 0 until rows) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (col in 0 until 7) {
                        val cellIndex = row * 7 + col
                        if (cellIndex < startOffset || dayNum > totalDays) {
                            Box(modifier = Modifier.weight(1f).height(76.dp))
                        } else {
                            val date = month.atDay(dayNum)
                            val summary = summaryByDate[date]
                            val isSelected = selectedDay == date
                            val hasData = summary != null && (summary.injectionCount > 0 || summary.weightKg != null)
                            val primaryColor = MaterialTheme.colorScheme.primary
                            val tertiaryColor = MaterialTheme.colorScheme.tertiary
                            val bg = when {
                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                hasData -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                else -> Color.Transparent
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(76.dp)
                                    .padding(1.dp)
                                    .background(bg, RoundedCornerShape(6.dp))
                                    .border(
                                        width = if (isSelected) 2.dp else if (hasData) 1.dp else 0.dp,
                                        color = when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            hasData -> MaterialTheme.colorScheme.outlineVariant
                                            else -> Color.Transparent
                                        },
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable { handleTap(date, primaryColor, tertiaryColor) }
                                    .padding(2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Text(
                                    text = dayNum.toString(),
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                val vals = valuesFor(summary, primaryColor, tertiaryColor)
                                if (isSelected && expandStep > 0 && expandStep <= vals.size) {
                                    val v = vals[expandStep - 1]
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .background(v.color.copy(alpha = 0.18f), RoundedCornerShape(6.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = v.text,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = v.color,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip
                                        )
                                    }
                                } else {
                                    if (summary != null && summary.injectionCount > 0) {
                                        Text(
                                            text = "${summary.injectionCount} inj",
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${CsvStore.formatNum(summary.totalUnits)}u",
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Spacer(Modifier.height(20.dp))
                                    }
                                    if (summary != null && summary.weightKg != null) {
                                        Text(
                                            text = "${CsvStore.formatNum(summary.weightKg)}kg",
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Text(
                                            text = "—",
                                            fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            dayNum++
                        }
                    }
                }
            }

            val sel = selectedDay
            if (sel != null && YearMonth.from(sel) == month) {
                val s = summaryByDate[sel]
                HorizontalDivider()
                Text("Selected: ${sel.format(DateTimeFormatter.ofPattern("EEE, yyyy-MM-dd"))}", fontWeight = FontWeight.Medium)
                if (s == null) {
                    Text("No data for this day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("Injections: ${s.injectionCount} time(s)", style = MaterialTheme.typography.bodySmall)
                    Text("Total dose: ${CsvStore.formatNum(s.totalUnits)} units", style = MaterialTheme.typography.bodySmall)
                    Text("Weight: ${s.weightKg?.let { CsvStore.formatNum(it) + " kg" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    val prev = summaryByDate[sel.minusDays(1)]
                    if (prev != null) {
                        val dDose = s.totalUnits - prev.totalUnits
                        val dCount = s.injectionCount - prev.injectionCount
                        Text(
                            "Vs previous day: ${formatSigned(dDose)} units, ${formatSignedInt(dCount)} injections" +
                                    (if (s.weightKg != null && prev.weightKg != null) ", ${formatSigned(s.weightKg - prev.weightKg)} kg" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Text(
                "Cell shows: injection count, total units (u), and weight (kg). Tap a day to enlarge one value at a time; after the last value it returns to all values.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            }
        }
    }
}

private fun formatSigned(v: Double): String {
    val r = round(v * 100.0) / 100.0
    val sign = if (r > 0) "+" else ""
    return "$sign${CsvStore.formatNum(r)}"
}

private fun formatSignedInt(v: Int): String {
    val sign = if (v > 0) "+" else ""
    return "$sign$v"
}

@Composable
fun StatsCard(entries: List<InsulinEntry>, weights: List<WeightEntry>, summaries: List<DailySummary>, expanded: Boolean, onToggle: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().clickable { onToggle() }, verticalAlignment = Alignment.CenterVertically) {
                Text("Statistics & correlations", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (expanded) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {

            if (entries.isEmpty() && weights.isEmpty()) {
                Text("Add entries to see statistics.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }

            val today = LocalDate.now()
            val yesterday = today.minusDays(1)
            val byDay = entries.groupBy { it.dateTime.toLocalDate() }
            val dayTotals = byDay.mapValues { (_, list) -> list.sumOf { it.doseUnits } }
            val dayCounts = byDay.mapValues { (_, list) -> list.size }

            val todayTotal = dayTotals[today] ?: 0.0
            val todayCount = dayCounts[today] ?: 0
            val yesterdayTotal = dayTotals[yesterday] ?: 0.0
            val yesterdayCount = dayCounts[yesterday] ?: 0

            StatRow("Today", "${CsvStore.formatNum(todayTotal)} units, $todayCount injection(s)")
            StatRow("Yesterday", "${CsvStore.formatNum(yesterdayTotal)} units, $yesterdayCount injection(s)")

            val activeDays = dayTotals.keys.size
            val totalInjections = entries.size
            val avgInjPerActiveDay = if (activeDays > 0) totalInjections.toDouble() / activeDays else 0.0
            val avgUnitsPerActiveDay = if (activeDays > 0) dayTotals.values.sum() / activeDays else 0.0
            val avgUnitsPerInjection = if (totalInjections > 0) entries.sumOf { it.doseUnits } / totalInjections else 0.0

            HorizontalDivider()
            StatRow("Days with injections", "$activeDays")
            StatRow("Total injections", "$totalInjections")
            StatRow("Avg injections/day (active days)", CsvStore.formatNum(avgInjPerActiveDay))
            StatRow("Avg total units/day (active days)", CsvStore.formatNum(avgUnitsPerActiveDay))
            StatRow("Avg units/injection", CsvStore.formatNum(avgUnitsPerInjection))

            if (weights.isNotEmpty()) {
                val latest = weights.maxByOrNull { it.dateTime }
                val first = weights.minByOrNull { it.dateTime }
                HorizontalDivider()
                StatRow("Weight entries", "${weights.size}")
                if (latest != null) StatRow("Latest weight", "${CsvStore.formatNum(latest.weightKg)} kg (${latest.dateTime.toLocalDate()})")
                if (first != null && latest != null && first.id != latest.id) {
                    val delta = latest.weightKg - first.weightKg
                    StatRow("Weight change (first→latest)", "${formatSigned(delta)} kg")
                }
            }

            // Correlations
            HorizontalDivider()
            Text("Correlations", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Pearson r is shown. For weight vs dose/amount, a partial correlation is also shown that controls for number of injections per day (to correct for the obvious injections↔amount relationship).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Days with injection data (for injections-amount correlation)
            val injDays = summaries.filter { it.injectionCount > 0 }
            val nInj = injDays.map { it.injectionCount.toDouble() }
            val aInj = injDays.map { it.totalUnits }

            val rInjAmt = Stats.pearson(nInj, aInj)
            CorrelationRow(
                label = "Injections/day ↔ total amount/day",
                r = rInjAmt,
                n = injDays.size,
                note = "expected positive (more injections usually means more total units)"
            )

            // Days with both weight and injection data
            val bothDays = summaries.filter { it.injectionCount > 0 && it.weightKg != null }
            val w = bothDays.map { it.weightKg!! }
            val inj = bothDays.map { it.injectionCount.toDouble() }
            val amt = bothDays.map { it.totalUnits }

            val rWeightAmt = Stats.pearson(w, amt)
            val rWeightInj = Stats.pearson(w, inj)
            val rWeightAmtCtrlInj = Stats.partialCorrelation(w, amt, inj) // weight vs amount controlling for injections
            val rWeightInjCtrlAmt = Stats.partialCorrelation(w, inj, amt) // weight vs injections controlling for amount

            Spacer(Modifier.height(4.dp))
            Text("Using days with both weight and injection data (n=${bothDays.size}):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)

            CorrelationRow(
                label = "Weight ↔ total amount/day (raw)",
                r = rWeightAmt,
                n = bothDays.size,
                note = "uncorrected"
            )
            CorrelationRow(
                label = "Weight ↔ injections/day (raw)",
                r = rWeightInj,
                n = bothDays.size,
                note = "uncorrected"
            )
            CorrelationRow(
                label = "Weight ↔ total amount/day (partial)",
                r = rWeightAmtCtrlInj,
                n = bothDays.size,
                note = "controls for injections/day (corrects injections↔amount confound)"
            )
            CorrelationRow(
                label = "Weight ↔ injections/day (partial)",
                r = rWeightInjCtrlAmt,
                n = bothDays.size,
                note = "controls for total amount/day"
            )

            if (bothDays.size < 4) {
                Text(
                    "Need at least 4 days with both weight and injection data for partial correlations (more is better).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            }
        }
    }
}

@Composable
fun CorrelationRow(label: String, r: Double?, n: Int, note: String) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
            "r = ${Stats.formatR(r)}  (${Stats.strength(r)}, n=$n)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StatRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun HistoryRow(entry: InsulinEntry, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${CsvStore.formatNum(entry.doseUnits)} units — ${entry.insulinType}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    CsvStore.formatDateTime(entry.dateTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.note.isNotBlank()) {
                    Text(entry.note, style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = "Edit")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun WeightRow(entry: WeightEntry, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${CsvStore.formatNum(entry.weightKg)} kg",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    WeightStore.formatDateTime(entry.dateTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entry.note.isNotBlank()) {
                    Text(entry.note, style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = "Edit")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}
