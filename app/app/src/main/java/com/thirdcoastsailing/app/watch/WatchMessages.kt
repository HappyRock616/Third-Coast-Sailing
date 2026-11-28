package com.thirdcoastsailing.app.watch

import com.thirdcoastsailing.app.Polar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/*
 * Garmin watch link: the fields of each phone -> watch message, built from plain values (PROTOCOL.md section 2).
 * Free of Android so the scaling (tenths, degrees x 1e6, seconds) is unit tested. WatchLink fills them in.
 */
object WatchMessages {
    private const val FT_PER_NM = 6076.12
    /** Anchor trace points per ANCHOR_TRACE chunk. */
    const val TRACE_CHUNK = 60

    /** Tenths, or null. */
    fun t10(v: Double?): Int? = v?.takeIf { it.isFinite() }?.let { (it * 10).roundToInt() }
    /** An angle in tenths of a degree, 0..3599, or null. */
    fun deg10(v: Double?): Int? = v?.takeIf { it.isFinite() }?.let { ((((it % 360) + 360) % 360) * 10).roundToInt() % 3600 }
    /** Degrees x 1e6 (fits a 32-bit Int for any latitude or longitude). */
    fun e6(v: Double): Int = (v * 1e6).roundToInt()
    /** Milliseconds to whole seconds since 1970. */
    fun sec(ms: Long): Int = (ms / 1000).toInt()

    /** STATE: phoneTime, units, magVar, celestial, anchorOn, mobOn, routeOn, outside. */
    fun state(nowMs: Long, units: Int, magVarDeg: Double?, celestial: Int, anchorOn: Boolean, mobOn: Boolean,
              routeOn: Boolean, outside: Boolean): List<Any?> =
        listOf(sec(nowMs), units, t10(magVarDeg) ?: 0, celestial, anchorOn, mobOn, routeOn, outside)

    /** WX: twd, tws, gust, wave height (ft), wave direction, wave period (s), sca, validTime. */
    fun wx(twdDeg: Double?, twsKn: Double?, gustKn: Double?, waveFt: Double?, waveDirDeg: Double?, wavePeriodS: Double?,
           sca: Boolean, validMs: Long): List<Any?> =
        listOf(deg10(twdDeg), t10(twsKn), t10(gustKn), t10(waveFt), deg10(waveDirDeg), t10(wavePeriodS), sca, sec(validMs))

    /** POLAR: tws[], twa[], speed[][] (rows = TWA), all in tenths. Null if it wouldn't fit the wire's 255-item lists. */
    fun polar(p: Polar): List<Any?>? {
        if (p.tws.size > 255 || p.twa.size > 255) return null
        return listOf(p.tws.map { t10(it) }, p.twa.map { t10(it) }, p.speed.map { row -> row.map { t10(it) } })
    }

    /** POLAR_CURVE (Lite watches): the boat speed at TWA 0, 15 ... 180 for one wind speed, in tenths (13 values). */
    fun polarCurve(p: Polar, twsKn: Double): List<Any?> =
        listOf(t10(twsKn), List(13) { i -> t10(p.boatSpeed(twsKn, i * 15.0)) })

    /** ROUTE: index of the next pin, then the pins (pin 0 = start) as [latE6, lonE6]. */
    fun route(next: Int, pins: List<Pair<Double, Double>>): List<Any?> =
        listOf(next, pins.map { (lat, lon) -> listOf(e6(lat), e6(lon)) })

    /** ANCHOR: on, latE6, lonE6, radiusFt, alarm (0 ok, 1 alarm, 2 silenced), silencedUntil, gpsLost. */
    fun anchor(on: Boolean, lat: Double?, lon: Double?, radiusFt: Double, alarming: Boolean, snoozedUntilMs: Long,
               nowMs: Long, gpsLost: Boolean): List<Any?> {
        val alarm = when { alarming -> 1; snoozedUntilMs > nowMs -> 2; else -> 0 }
        return listOf(on, lat?.let { e6(it) }, lon?.let { e6(it) }, radiusFt.roundToInt(), alarm,
            if (snoozedUntilMs > nowMs) sec(snoozedUntilMs) else 0, gpsLost)
    }

    /** Offset of a point from the anchor in feet: (east, north). Flat-earth, fine within a swing circle. */
    fun offsetFt(anchorLat: Double, anchorLon: Double, lat: Double, lon: Double): Pair<Int, Int> {
        val north = (lat - anchorLat) * 60.0 * FT_PER_NM
        val east = (lon - anchorLon) * 60.0 * FT_PER_NM * cos(anchorLat * PI / 180)
        return east.roundToInt().coerceIn(-32768, 32767) to north.roundToInt().coerceIn(-32768, 32767)
    }

    /**
     * ANCHOR_TRACE messages for the last `maxPoints` swing points (oldest first, one every `intervalS` seconds, the
     * newest at `lastMs`): [chunk, chunks, t0, intervalS, [dx, dy, ...]], 60 points per chunk.
     */
    fun anchorTrace(anchorLat: Double, anchorLon: Double, trace: List<Pair<Double, Double>>, lastMs: Long,
                    intervalS: Int, maxPoints: Int): List<List<Any?>> {
        val pts = trace.takeLast(maxPoints)
        if (pts.isEmpty()) return listOf(listOf(0, 1, sec(lastMs), intervalS, emptyList<Int>()))
        val t0 = sec(lastMs) - (pts.size - 1) * intervalS
        val chunks = pts.chunked(TRACE_CHUNK)
        return chunks.mapIndexed { k, c ->
            listOf(k, chunks.size, t0 + k * TRACE_CHUNK * intervalS, intervalS,
                c.flatMap { (lat, lon) -> offsetFt(anchorLat, anchorLon, lat, lon).toList() })
        }
    }

    /** MOB: on, latE6, lonE6, tMark (s), source (0 phone, 1 watch). */
    fun mob(on: Boolean, lat: Double?, lon: Double?, markMs: Long, fromWatch: Boolean): List<Any?> =
        listOf(on, lat?.let { e6(it) }, lon?.let { e6(it) }, if (on) sec(markMs) else 0, if (fromWatch) 1 else 0)

    /** A shot's id as the watch makes it: (mark time in s mod 10,000,000) x 10 + body. */
    fun shotId(tSec: Int, body: Int): Int = (Math.floorMod(tSec, 10_000_000)) * 10 + body
}
