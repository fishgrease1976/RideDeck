# RideDeck Android prototype

A landscape-first Android bike dashboard starter project featuring:
- OSM map in a WebView, plus a full-screen **MAP + NAV** screen (search a destination, turn-by-turn directions, car/bike routing, street/dark styles, recenter)
- **Offline maps**: tiles are cached as you browse, and *SAVE OFFLINE* pre-downloads the visible area (capped at 400 tiles per save). Leaflet itself is bundled at build time.
- GPS speed, distance while a ride is active, elapsed ride time, average speed
- Start/stop ride toggle; a foreground service keeps recording with the screen off
- **Now-playing music card**: shows the track, artist, album art and progress of whatever app is playing, with previous/play-pause/next and volume. Tap the card to open the music app.

## One-time setup on the phone
Open RideDeck, tap **ENABLE** on the music card and turn on *Notification access* for RideDeck. Android requires this before any app may see what another app is playing. RideDeck does not read your notifications.

## Build
1. Install Android Studio (recent stable release).
2. Open this folder as a project.
3. Let Gradle sync.
4. Run on a real Android phone; allow location permission.

## Prototype limitations / next steps
- Offline tiles come from the public OpenStreetMap/CARTO servers, whose policies forbid bulk downloads, hence the small cap. For whole-region offline maps, use a tile provider that allows it.
- Search and routing use the free Nominatim and OSRM demo servers (light personal use only), and need a connection. Routing is not available offline.
- GPS ride data currently exists only in memory and isn't saved after app closes.
- Strava OAuth/API route import and activity upload are not yet implemented. A Strava developer application and API credentials are required, and API usage must follow Strava's terms.
- No spoken directions yet.
- Add Bluetooth LE heart-rate/cadence sensor support in a later version.

## Project
`MainActivity.kt` is the dashboard, `MapActivity.kt` the full-screen map and navigation, `NowPlaying.kt`/`MusicPanel.kt` the music player, `RideTracker.kt` GPS + ride stats, `MapCache.kt` offline tiles, `Navigation.kt` search and routing, and `assets/map.html` the map page.
