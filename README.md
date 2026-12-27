# Insulin Tracker

Android app for tracking insulin injections and daily weight, with CSV import/export, a month calendar view, statistics (including partial correlations), and a home-screen widget.

**Current release: v5.5 (`versionCode 46`)** — [Download the APK from GitHub Releases](../../releases/tag/v5.5).

## License

This program is free software, licensed under the **GNU General Public License, version 3 or (at your option) any later version** (`GPL-3.0-or-later`). See [`LICENSE`](LICENSE) for the complete license text.

You may copy, redistribute, and modify it under the terms of the GPL; if you distribute modified versions, you must offer the corresponding source under the same license. There is **no warranty** of any kind.

## Features

- **Log insulin injections:** dose (units), insulin type, date/time (with a "Now" button synced to the device clock), and note.
- **Log daily weight:** kilograms with an optional note, also with clock-synced date/time.
- **Automatic CSV storage** in app-private files:
  - `insulin_log.csv`: `id,date_time,dose_units,insulin_type,note`
  - `weight_log.csv`: `id,date_time,weight_kg,note`
- **CSV backup & restore:**
  - **Save locally** writes timestamped copies of both CSVs to `Downloads/InsulinTracker/` (via MediaStore on Android 10+, falling back to the app-specific Downloads directory if shared storage is unavailable).
  - **Share backup** shares both CSV files via the system share sheet.
  - Individual **Export insulin CSV** / **Export weight CSV** buttons remain available.
  - **Import CSV** auto-detects insulin vs. weight format from the header and offers **Merge** (keeps existing rows, assigns fresh IDs to conflicting rows) or **Replace**.
- **Month calendar view** showing per-day injection count, total units, and weight (if recorded). Tapping a day cycles through individual values and returns to the combined view.
- **Statistics:** per-day injection counts and totals, today/yesterday comparisons, averages, min/max doses, weight entries and weight change, Pearson correlations between injections/day, total units/day and weight, and partial correlation between weight and total amount while controlling for injections/day.
- **Edit or remove** existing injections and weight entries (including date/time remapping, dose/weight, type and note).
- **Themes:** light/dark toggle; the status bar follows the selected theme. Widget theme can follow the system or be set independently, with configurable background color and opacity in the gear menu.
- **Home-screen widget:** compact 80s-style monospace design with an auto-sized `[ + ]` quick-add button; tapping the title launches the app, tapping the chart shows the latest weight recorded this month. Updates immediately on data changes, device clock/date changes, and configuration changes.

### Widget design (v5.5)

- **Title:** `LAST HH:mm` (or `MM-dd HH:mm` for older entries), plus `T<injections>/<dose>u` — rendered as a native auto-sized monospace `TextView`.
- **Yesterday / today 24h bars:** time-colored injection stripes with `Y` / `T` labels and `<numberOfInjections>/<amountDose>` totals (e.g. `4/32 u`) on the right, plus `0 / 6 / 12 / 18 / 24` hour markers.
- **Daily amount injected bar plot:** one vertical bar per calendar day showing total units injected that day, with a `D` label and max-dose gridline.
- **Monthly weight bars:** one vertical bar per day with a `W` label, `70 / 74 / 79 / 83` axis labels, and even-day numbers.
- **Bottom legend text is removed** at runtime (`setViewVisibility(R.id.widget_legend, View.GONE)`).
- **Sharpness & reliability:** the chart bitmap is rendered close to the widget's physical pixel size on every update and on resize (`onAppWidgetOptionsChanged`), with text sizes scaled from the canvas dimensions. It is capped at 120,000 px (~480 KB ARGB_8888) to stay safely below Android's `RemoteViews` ~800 KB single-parcel limit. The compiled layout is kept at the exact proven 6-view layout (`widget_insulin.xml`) with 3 `PendingIntent`s, no clickable per-day overlays, guarded CSV/WorkManager calls, and a bitmap-free fallback `RemoteViews` if an update ever throws.

## Requirements

- Android 8.0 (API 26) or higher.
- No network access or account required; all data stays on the device.

## Install

Download `InsulinTracker-v5.5-debug.apk` from [GitHub Releases](../../releases/tag/v5.5) and install it (allow installation from your file manager / Downloads on Android). The APK is signed with a stable debug signing key so upgrades preserve your CSV data.

After upgrading the app, **remove and re-add the widget once** if the launcher cached an older `RemoteViews` layout.

## Build from source

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/InsulinTracker-v5.5-debug.apk`. `versionCode` and `versionName` are defined in `app/build.gradle.kts` and are incremented for every release. Building requires JDK 17+ and the Android SDK with platform 34; set `local.properties` (`sdk.dir=...`) if `ANDROID_HOME` is not set.

## Project layout

- `app/src/main/java/com/example/insulintracker/MainActivity.kt` — UI, entry editing, CSV backup/restore, statistics.
- `app/src/main/java/com/example/insulintracker/WidgetUpdater.kt` — chart rendering and `RemoteViews` construction.
- `app/src/main/java/com/example/insulintracker/InsulinWidgetProvider.kt` — `AppWidgetProvider` callbacks and quick actions.
- `app/src/main/java/com/example/insulintracker/WidgetRefreshWorker.kt` — periodic background refresh.
- `app/src/main/java/com/example/insulintracker/InsulinApplication.kt` — configuration-change redraw hook.
- `app/src/main/java/com/example/insulintracker/SettingsStore.kt` — widget and theme preferences.
- `app/src/main/res/layout/widget_insulin.xml` — 6-view widget layout.

See [`CHANGELOG.md`](CHANGELOG.md) for version history and [`LICENSE`](LICENSE) for licensing terms.
