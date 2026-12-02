package com.ridedeck.app

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.cos

/**
 * Offline map support. Every map tile the WebView requests is saved to disk the first time it
 * is seen and served from disk afterwards, so anywhere you've already looked at keeps working
 * without signal. [downloadArea] pre-fetches a small area on purpose.
 *
 * Note: tile.openstreetmap.org is a volunteer-run service whose usage policy forbids bulk
 * downloading, so [downloadArea] is deliberately capped to a few hundred tiles. For larger
 * regions, switch the tile URLs here and in map.html to a provider that allows it.
 */
object MapCache {

    const val MAX_TILES_PER_DOWNLOAD = 400
    private const val MAX_CACHE_BYTES = 300L * 1024 * 1024
    private const val USER_AGENT = "RideDeck/0.2 (personal Android ride app)"
    private val hosts = setOf("tile.openstreetmap.org")

    /** Street and dark map styles share the same tiles (dark is applied on the phone). */
    @Suppress("UNUSED_PARAMETER")
    fun tileUrl(style: String, z: Int, x: Int, y: Int): String =
        "https://tile.openstreetmap.org/$z/$x/$y.png"

    private fun dir(ctx: Context): File = File(ctx.filesDir, "tiles").apply { mkdirs() }

    private fun fileFor(ctx: Context, url: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir(ctx), hash)
    }

    /** Called by the WebView for every request; returns null for anything that isn't a map tile. */
    fun intercept(ctx: Context, req: WebResourceRequest): WebResourceResponse? {
        if (req.method != "GET") return null
        val host = req.url.host ?: return null
        if (host !in hosts) return null
        val url = req.url.toString()
        val f = fileFor(ctx, url)
        if (f.exists() && f.length() > 0) return pngResponse(f)
        if (download(url, f)) return pngResponse(f)
        // Offline and not cached: return an empty tile so the map just shows a blank square.
        return WebResourceResponse(
            "image/png", null, 404, "Not Found",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private fun pngResponse(f: File) = WebResourceResponse(
        "image/png", null, 200, "OK",
        mapOf("Access-Control-Allow-Origin" to "*"),
        FileInputStream(f)
    )

    private fun download(url: String, target: File): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != 200) return false
            val tmp = File(target.parentFile, target.name + ".tmp")
            conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
            tmp.renameTo(target)
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /** Deletes the oldest tiles if the cache has grown past its limit. Safe to call at startup. */
    fun trim(ctx: Context) {
        val files = dir(ctx).listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_CACHE_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= MAX_CACHE_BYTES * 8 / 10) break
        }
    }

    private fun lonToX(lon: Double, z: Int): Int =
        floor((lon + 180.0) / 360.0 * 2.0.pow(z)).toInt().coerceIn(0, (1 shl z) - 1)

    private fun latToY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * 2.0.pow(z)).toInt()
            .coerceIn(0, (1 shl z) - 1)
    }

    private fun tilesFor(w: Double, s: Double, e: Double, n: Double, z: Int): List<Pair<Int, Int>> {
        val x0 = lonToX(w, z)
        val x1 = lonToX(e, z)
        val y0 = latToY(n, z)
        val y1 = latToY(s, z)
        val out = ArrayList<Pair<Int, Int>>()
        for (x in min(x0, x1)..max(x0, x1)) for (y in min(y0, y1)..max(y0, y1)) out.add(x to y)
        return out
    }

    /**
     * Downloads the visible area at the current zoom plus a few deeper levels, as many as fit
     * under [MAX_TILES_PER_DOWNLOAD]. Blocking: call from a background thread.
     * Returns the number of tiles now available, or -1 if the area is too large (zoom in first).
     */
    fun downloadArea(
        ctx: Context, style: String,
        west: Double, south: Double, east: Double, north: Double, zoom: Int,
        onProgress: (done: Int, total: Int) -> Unit
    ): Int {
        val startZ = zoom.coerceIn(0, 17)
        val plan = ArrayList<Triple<Int, Int, Int>>()
        var z = startZ
        while (z <= min(startZ + 3, 17)) {
            val t = tilesFor(west, south, east, north, z)
            if (plan.size + t.size > MAX_TILES_PER_DOWNLOAD) break
            t.forEach { plan.add(Triple(z, it.first, it.second)) }
            z++
        }
        if (plan.isEmpty()) return -1
        var done = 0
        for ((tz, x, y) in plan) {
            val url = tileUrl(style, tz, x, y)
            val f = fileFor(ctx, url)
            if (!(f.exists() && f.length() > 0)) {
                download(url, f)
                Thread.sleep(60) // be gentle with the tile server
            }
            done++
            if (done % 10 == 0 || done == plan.size) onProgress(done, plan.size)
        }
        return plan.size
    }
}
