package com.ridedeck.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Saves finished rides as standard GPX files (timestamps and elevation included), which Strava,
 * Garmin, Komoot and most other apps can import. The ride's start time, distance and duration
 * are encoded in the file name, so no separate database is needed.
 */
object RideStore {

    data class Entry(val file: File, val startedMs: Long, val miles: Double, val seconds: Long) {
        val avgMph: Double get() = if (seconds > 0) miles / (seconds / 3600.0) else 0.0
    }

    private val nameRegex = Regex("ride-(\\d+)-(\\d+)-(\\d+)\\.gpx")

    private fun dir(ctx: Context): File = File(ctx.filesDir, "rides").apply { mkdirs() }

    /** Points are [lat, lon, timeMs, altitude]. Returns null if the ride is too short to keep. */
    fun save(ctx: Context, points: List<DoubleArray>, miles: Double, seconds: Long): Entry? {
        if (points.size < 2) return null
        val start = points.first()[2].toLong()
        val file = File(dir(ctx), "ride-$start-${(miles * 100).roundToInt()}-$seconds.gpx")
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        iso.timeZone = TimeZone.getTimeZone("UTC")
        file.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"RideDeck\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            w.write("<metadata><time>${iso.format(Date(start))}</time></metadata>\n")
            w.write("<trk><name>RideDeck ride</name><type>cycling</type><trkseg>\n")
            for (p in points) {
                w.write(
                    String.format(
                        Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.1f</ele><time>%s</time></trkpt>\n",
                        p[0], p[1], p[3], iso.format(Date(p[2].toLong()))
                    )
                )
            }
            w.write("</trkseg></trk></gpx>\n")
        }
        return Entry(file, start, miles, seconds)
    }

    fun list(ctx: Context): List<Entry> =
        (dir(ctx).listFiles() ?: emptyArray()).mapNotNull { f ->
            val m = nameRegex.matchEntire(f.name) ?: return@mapNotNull null
            Entry(f, m.groupValues[1].toLong(), m.groupValues[2].toDouble() / 100.0, m.groupValues[3].toLong())
        }.sortedByDescending { it.startedMs }

    fun delete(e: Entry): Boolean = e.file.delete()
}
