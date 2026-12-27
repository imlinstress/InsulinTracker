# Changelog

All notable changes to Insulin Tracker are documented here. `versionCode` is incremented on every build; all builds share the same debug signing key so app data survives upgrades.

## v5.5 (versionCode 46)

- Restored the complete v5.2 widget label set that was absent in v5.4: `Y`/`T` with `<injections>/<dose>`, `0/6/12/18/24` hours, `D` daily-dose label, `W` weight label, `70/74/79/83` axis labels, and even-day numbers.
- Chart bitmap rendered close to the widget's physical pixel size on update and resize, with canvas-scaled text for sharp labels at any widget size; capped at 120,000 px (~480 KB) to stay below `RemoteViews`' ~800 KB single-parcel limit.
- Exact v4.3 6-view widget layout retained (verified via `aapt dump xmltree` diff), 3 `PendingIntent`s, bottom legend hidden at runtime, daily amount injected bar plot and monthly weight bars intact.
- Published as a public GPL-3.0-or-later repository with the v5.5 APK attached to the GitHub Release.

## v5.4 (versionCode 45)

- Restored the exact v4.3 6-view layout after the 19-view v5.3 layout failed to load; removed bottom text at runtime; added the daily amount injected bar plot; zero bitmap text (all numbers in the native title `TextView`).

## v5.3 (versionCode 44)

- Attempted native auto-sized `TextView` label columns (19 views) for sharpness; caused widget load failure on device.

## v5.2 (versionCode 43)

- Restored the last reliably loading widget design (v4.9) with `<numberOfInjections>/<amountDose>` (e.g. `4/32`) right-side labels on the Y/T 24h bars; 80,000 px bitmap cap.

## v5.1 (versionCode 42)

- Removed bitmap text to fix blurry labels introduced by the larger bitmap in v5.0.

## v5.0 (versionCode 41)

- Raised bitmap cap to 240,000 px (~960 KB); exceeded the `RemoteViews` parcel budget and broke widget loading.

## v4.9 (versionCode 40)

- Fixed widget updates: `InsulinWidgetProvider.onReceive` now calls `super.onReceive` first and `WidgetUpdater.update` uses explicit widget IDs before querying `getAppWidgetIds()`.

## v4.1 – v4.8 (versionCode 37 – 39+)

- Iterated on layout complexity and provider update flow; isolated the 6-view layout as the only reliably loading design.

## v4.0 (versionCode 36 and earlier)

- Added per-day clickable overlay views (31 views + `PendingIntent`s) and two large bitmaps; broke widget loading.

## Earlier releases (v1.1 – v3.9)

- Core injection/weight logging, CSV storage/import/export, month calendar, statistics, partial correlations, light/dark themes, widget quick-add and settings.
- New-entry date/time synced to the device clock with "Now" buttons; local CSV backup saving to `Downloads/InsulinTracker/` in addition to sharing.
