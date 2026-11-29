package com.thirdcoastsailing.app

import com.thirdcoastsailing.app.watch.WatchJson
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * The user's backup file (menu → Backup), saved by the user to Downloads and read back only when the user picks it.
 * Nothing is backed up by Android or sent anywhere (allowBackup stays false). Pure Kotlin, unit tested (UserBackupTest);
 * the Android side (Downloads, picker, restart) is in UserFiles.
 *
 * TCS-backup-<date>.zip holds:
 *   manifest.json   format, version, app version, date, what is inside
 *   boats.json      every boat: settings, polar template, spinnakers and the owner's measurements (the custom polar)
 *   polars/<name>.pol    custom polars (boats with measurements) in the standard format, for other software; not restored
 *                   (TCS rebuilds them from boats.json). Built-in templates are never included.
 *   track.csv       the trip track (lat,lon[,time ms] per line), restored
 *   track.gpx       the same track as GPX 1.1, for other apps; not restored
 *   baro_log.csv    the barograph log, restored
 *   settings.json   settings, the route, the Celestial workbooks, the trip track's distance and clock ([PREF_KEYS])
 * Left out on purpose: an active anchor watch or MOB (a stale one must not raise an alarm), the paired watch and its
 * key, downloaded weather, currents and charts, and one-time questions (disclaimer, permissions).
 */
object UserBackup {
    const val FORMAT = "tcs-backup"
    const val VERSION = 1
    const val MANIFEST = "manifest.json"
    const val BOATS = "boats.json"
    const val TRACK = "track.csv"
    const val GPX = "track.gpx"
    const val BARO = "baro_log.csv"
    const val SETTINGS = "settings.json"
    const val POLAR_DIR = "polars/"
    /** Files a backup may contain; anything else in a zip is ignored. */
    private val NAMES = setOf(MANIFEST, BOATS, TRACK, GPX, BARO, SETTINGS)
    /** One entry and the whole backup are capped, so a strange file can't fill the phone. */
    const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
    private const val MAX_ENTRIES = 200

    /**
     * Settings that go in, per preferences file; null = every key in that file. Live safety state (anchor point and
     * on/off, MOB), the watch link and one-time questions stay out.
     */
    val PREF_KEYS: Map<String, Set<String>?> = mapOf(
        PREFS to setOf(
            PrefKeys.NIGHT, PrefKeys.OFFLINE, PrefKeys.GAUGE, PrefKeys.GAUGE_X, PrefKeys.GAUGE_Y, PrefKeys.GAUGE_SCALE,
            PrefKeys.WX_COLOR, PrefKeys.WX_BARBS, PrefKeys.WX_WAVES, PrefKeys.WX_CURRENTS,
            PrefKeys.ROUTE_ON_BOAT, PrefKeys.ROUTE_PIN_NEXT, "route",
        ),
        "tcs_celestial" to null,
        "tcs_anchor" to setOf("radiusFt", "offsetFt"),
        "tcs_trip" to setOf("nm", "elapsedBeforeMs", "lastFixMs"),
    )

    /** What manifest.json says. `items` = lines or entries per file (shown before a restore). */
    data class Manifest(val appVersion: String, val createdMs: Long, val items: Map<String, Int>)

    /** One track point; time is null for points recorded before 0.10.2. */
    data class TrackPt(val lat: Double, val lon: Double, val timeMs: Long?)

    // ---- zip

    /** Write the entries (name to bytes) as a zip. */
    fun zip(out: OutputStream, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
    }

    /**
     * Read a backup zip: only known names (and polars/<name>.pol, skipped), each and all capped. Throws
     * IllegalArgumentException with a short reason when it isn't a TCS backup.
     */
    fun unzip(input: InputStream): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var count = 0
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                require(++count <= MAX_ENTRIES) { "too many files in it" }
                val name = e.name
                if (e.isDirectory || name !in NAMES) { z.closeEntry(); continue }      // polars/ and anything else
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var n = 0L
                while (true) {
                    val r = z.read(chunk); if (r < 0) break
                    n += r; total += r
                    require(n <= MAX_ENTRY_BYTES) { "$name is too big" }
                    require(total <= MAX_TOTAL_BYTES) { "the backup is too big" }
                    buf.write(chunk, 0, r)
                }
                out[name] = buf.toByteArray()
            }
        }
        val m = out[MANIFEST] ?: throw IllegalArgumentException("not a Third Coast Sailing backup")
        parseManifest(m.decodeToString())
        return out
    }

    // ---- manifest

    fun manifestJson(m: Manifest): String = WatchJson.write(mapOf(
        "format" to FORMAT, "version" to VERSION, "app" to m.appVersion,
        "created" to Instant.ofEpochMilli(m.createdMs).toString(), "createdMs" to m.createdMs.toString(),
        "items" to m.items,
    ))

    /** The manifest, or IllegalArgumentException when it isn't a TCS backup this version can read. */
    fun parseManifest(text: String): Manifest {
        val o = runCatching { WatchJson.parse(text) }.getOrNull() as? Map<*, *>
            ?: throw IllegalArgumentException("not a Third Coast Sailing backup")
        require(o["format"] == FORMAT) { "not a Third Coast Sailing backup" }
        val v = o["version"] as? Int ?: 0
        require(v in 1..VERSION) { "made by a newer version of the app: update first" }
        val items = (o["items"] as? Map<*, *>)?.entries?.mapNotNull { (k, n) -> (k as? String)?.let { key -> (n as? Int)?.let { key to it } } }?.toMap()
            ?: emptyMap()
        return Manifest(o["app"] as? String ?: "?", (o["createdMs"] as? String)?.toLongOrNull() ?: 0L, items)
    }

    // ---- settings

    /**
     * The chosen settings as JSON: {"file": {"key": [type, value]}}. Types: s (text), b, i, l, f (as text, exact),
     * ss (a list of texts). Only the keys in [PREF_KEYS] are kept.
     */
    fun settingsJson(prefs: Map<String, Map<String, Any?>>): String {
        val out = LinkedHashMap<String, Any?>()
        for ((file, keys) in PREF_KEYS) {
            val all = prefs[file] ?: continue
            val m = LinkedHashMap<String, Any?>()
            for ((k, v) in all) {
                if (keys != null && k !in keys) continue
                when (v) {
                    is String -> m[k] = listOf("s", v)
                    is Boolean -> m[k] = listOf("b", v.toString())
                    is Int -> m[k] = listOf("i", v.toString())
                    is Long -> m[k] = listOf("l", v.toString())
                    is Float -> m[k] = listOf("f", v.toString())
                    is Set<*> -> m[k] = listOf("ss", v.filterIsInstance<String>().sorted())
                }
            }
            out[file] = m
        }
        return WatchJson.write(out)
    }

    /** Settings from a backup, typed again; files and keys not in [PREF_KEYS] are dropped. */
    fun parseSettings(text: String): Map<String, Map<String, Any>> {
        val o = runCatching { WatchJson.parse(text) }.getOrNull() as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, Any>>()
        for ((file, keys) in PREF_KEYS) {
            val m = o[file] as? Map<*, *> ?: continue
            val typed = LinkedHashMap<String, Any>()
            for ((k, tv) in m) {
                val key = k as? String ?: continue
                if (keys != null && key !in keys) continue
                val l = tv as? List<*> ?: continue
                val s = l.getOrNull(1)
                val v: Any? = when (l.getOrNull(0)) {
                    "s" -> s as? String
                    "b" -> (s as? String)?.toBooleanStrictOrNull()
                    "i" -> (s as? String)?.toIntOrNull()
                    "l" -> (s as? String)?.toLongOrNull()
                    "f" -> (s as? String)?.toFloatOrNull()
                    "ss" -> (s as? List<*>)?.filterIsInstance<String>()?.toSet()
                    else -> null
                }
                if (v != null) typed[key] = v
            }
            out[file] = typed
        }
        return out
    }

    // ---- track

    /** One line of trip_track.csv ("lat,lon" or "lat,lon,timeMs"), or null if it isn't one. */
    fun parseTrackLine(line: String): TrackPt? {
        val p = line.trim().split(',')
        val lat = p.getOrNull(0)?.toDoubleOrNull() ?: return null
        val lon = p.getOrNull(1)?.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return TrackPt(lat, lon, p.getOrNull(2)?.toLongOrNull()?.takeIf { it > 0 })
    }

    /** The track as GPX 1.1 (one track, one segment); points without a time get no <time>. */
    fun trackGpx(points: List<TrackPt>, createdMs: Long, appVersion: String): String {
        val b = StringBuilder()
        b.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        b.append("<gpx version=\"1.1\" creator=\"Third Coast Sailing ").append(xml(appVersion))
            .append("\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        b.append("  <metadata><name>Third Coast Sailing track</name><time>").append(Instant.ofEpochMilli(createdMs)).append("</time></metadata>\n")
        b.append("  <trk>\n    <name>Third Coast Sailing track</name>\n    <trkseg>\n")
        for (p in points) {
            b.append("      <trkpt lat=\"").append(coord(p.lat)).append("\" lon=\"").append(coord(p.lon)).append('"')
            if (p.timeMs != null) b.append("><time>").append(Instant.ofEpochMilli(p.timeMs)).append("</time></trkpt>\n")
            else b.append("/>\n")
        }
        b.append("    </trkseg>\n  </trk>\n</gpx>\n")
        return b.toString()
    }

    private fun coord(v: Double) = String.format(Locale.US, "%.6f", v)
    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** "TCS-backup-2026-11-29_1432.zip" for a local date-time string "2026-11-29_1432". */
    fun fileName(stamp: String) = "TCS-backup-$stamp.zip"
}
