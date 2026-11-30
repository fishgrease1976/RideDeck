# RideDeck Android prototype

A landscape-first Android bike dashboard starter project featuring:
- OSM map in a WebView (internet required)
- GPS speed, distance while a ride is active, elapsed ride time, average speed
- Start/stop ride toggle
- Basic Android media key controls

## Build
1. Install Android Studio (recent stable release).
2. Open this folder as a project.
3. Let Gradle sync.
4. Run on a real Android phone; allow location permission.

## Prototype limitations / next steps
- Map tiles and Leaflet are loaded from the internet. For offline maps, implement downloaded map regions.
- GPS ride data currently exists only in memory and isn't saved after app closes.
- Music controls send Android media key events; behavior depends on the active media app/device.
- Strava OAuth/API route import and activity upload are not yet implemented. A Strava developer application and API credentials are required, and API usage must follow Strava's terms.
- No turn-by-turn routing yet; the current map shows the live location and a breadcrumb trail during ride tracking.
- Add foreground service + persistent notification before relying on recording with the screen off.
- Add Bluetooth LE heart-rate/cadence sensor support in a later version.

## Project
`app/src/main/java/com/ridedeck/app/MainActivity.kt` contains the native dashboard; `app/src/main/assets/map.html` is the map.
