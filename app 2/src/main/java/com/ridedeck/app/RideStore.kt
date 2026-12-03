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
 * are encoded in the file name; a ride's custom name lives in a small ".name" file beside it
 * and is also written into the GPX itself, so shared files carry the name.
 */
object RideStore {

    data class Entry(val file: File, val startedMs: Long, val miles: Double, val seconds: Long, val name: String) {
        val avgMph: Double get() = if (seconds > 0) miles / (seconds / 3600.0) else 0.0
    }

    private val nameRegex = Regex("ride-(\\d+)-(\\d+)-(\\d+)\\.gpx")

    private fun dir(ctx: Context): File = File(ctx.filesDir, "rides").apply { mkdirs() }

    private fun nameFile(gpx: File) = File(gpx.path + ".name")

    fun defaultName(startedMs: Long): String =
        "Ride " + SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault()).format(Date(startedMs))

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /**
     * Points are [lat, lon, timeMs, altitude, segment]; a new segment starts after each pause.
     * Returns null if the ride is too short to keep.
     */
    fun save(ctx: Context, points: List<DoubleArray>, miles: Double, seconds: Long): Entry? {
        if (points.size < 2) return null
        val start = points.first()[2].toLong()
        val name = defaultName(start)
        val file = File(dir(ctx), "ride-$start-${(miles * 100).roundToInt()}-$seconds.gpx")
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        iso.timeZone = TimeZone.getTimeZone("UTC")
        file.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"beSPOKE\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            w.write("<metadata><time>${iso.format(Date(start))}</time></metadata>\n")
            w.write("<trk><name>${xml(name)}</name><type>cycling</type>")
            var seg = -1
            for (p in points) {
                val s = if (p.size > 4) p[4].toInt() else 0
                if (s != seg) {
                    if (seg != -1) w.write("</trkseg>")
                    w.write("<trkseg>\n")
                    seg = s
                }
                w.write(
                    String.format(
                        Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.1f</ele><time>%s</time></trkpt>\n",
                        p[0], p[1], p[3], iso.format(Date(p[2].toLong()))
                    )
                )
            }
            w.write("</trkseg></trk></gpx>\n")
        }
        return Entry(file, start, miles, seconds, name)
    }

    /** Gives a saved ride a new name (blank restores the date-based default). */
    fun rename(e: Entry, newName: String): Entry {
        val name = newName.trim().take(80).ifEmpty { defaultName(e.startedMs) }
        try {
            nameFile(e.file).writeText(name)
            val text = e.file.readText()
            val from = text.indexOf("<trk><name>")
            val to = text.indexOf("</name>", from)
            val updated = if (from >= 0 && to > from) text.substring(0, from) + "<trk><name>" + xml(name) + text.substring(to) else text
            e.file.writeText(updated)
        } catch (ex: Exception) {
            // The GPX name couldn't be updated; the list still shows the new name.
        }
        return e.copy(name = name)
    }

    fun list(ctx: Context): List<Entry> =
        (dir(ctx).listFiles() ?: emptyArray()).mapNotNull { f ->
            val m = nameRegex.matchEntire(f.name) ?: return@mapNotNull null
            val start = m.groupValues[1].toLong()
            val saved = try { nameFile(f).takeIf { it.exists() }?.readText()?.trim() } catch (e: Exception) { null }
            Entry(f, start, m.groupValues[2].toDouble() / 100.0, m.groupValues[3].toLong(),
                if (saved.isNullOrEmpty()) defaultName(start) else saved)
        }.sortedByDescending { it.startedMs }

    fun delete(e: Entry): Boolean {
        nameFile(e.file).delete()
        return e.file.delete()
    }
}
