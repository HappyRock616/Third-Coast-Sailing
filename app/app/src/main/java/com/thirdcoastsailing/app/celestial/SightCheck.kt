package com.thirdcoastsailing.app.celestial

import kotlin.math.abs
import kotlin.math.min

/*
 * Training-mode checks on sights, worked from the almanac tables (pure Kotlin, unit tested):
 *  - BodyId: which body the navigator most likely shot, from the time, the sextant reading, the position and how the
 *    altitude is changing, with up to 3 alternates. Only bodies that can be seen at that time of day are listed:
 *    by day the Sun, the Moon and Venus; in twilight and at night the Moon, the planets and the navigational stars.
 *  - SightQuality: plain-language flags for weak sights and weak fixes, shown as soon as they can be.
 */

/** Daylight, twilight (Sun 0.8°–12° below the horizon: stars and a horizon) or night, from the Sun's altitude. */
enum class SkyTime(val title: String) { DAY("Daytime"), TWILIGHT("Twilight"), NIGHT("Night") }

/** One body the sight may have been of: its calculated altitude and bearing, and how well it matches. */
data class BodyCandidate(
    val body: SkyBody,
    val hcDeg: Double,
    val znDeg: Double,
    val offMin: Double,             // |Ho (approx.) − Hc| in arc-minutes
    val rateOk: Boolean?,           // rising / falling as the shots show; null with too few shots to tell
    val bearingOk: Boolean? = null, // in the direction the navigator faced (within 50°); null if not recorded
)

/** The most likely body first, then up to 3 alternates; `sky` says which bodies were considered. */
data class BodyGuess(val sky: SkyTime, val candidates: List<BodyCandidate>, val facingDeg: Double? = null) {
    val best: BodyCandidate? get() = candidates.firstOrNull()
}

object BodyId {
    /** Candidates further than this from the reading are not listed (a DR 60 nm out moves Hc by about 1°). */
    const val MAX_OFF_DEG = 5.0
    /** Venus is the only planet usually seen (and shot) by day. */
    private const val DAY_PLANET = "Venus"
    /** A body this far from the way the navigator faced is unlikely (the facing is rough: 8 compass points). */
    const val FACING_TOL_DEG = 50.0
    /** Stars fainter than this are hard to find in twilight with a sextant. */
    private const val TWILIGHT_MAG = 2.6

    /** Day, twilight or night at a place and time. */
    fun skyTime(pos: LatLon, ms: Long): SkyTime {
        val sun = SightReduction.altAz(SkyBody.Sun, pos, ms).hcDeg
        return when { sun > -0.83 -> SkyTime.DAY; sun > -12.0 -> SkyTime.TWILIGHT; else -> SkyTime.NIGHT }
    }

    /** The bodies that can be seen at this time of day. */
    fun visible(sky: SkyTime, ms: Long): List<SkyBody> = when (sky) {
        SkyTime.DAY -> listOf(SkyBody.Sun, SkyBody.Moon) + SkyBody.planets.filter { it.name == DAY_PLANET }
        SkyTime.TWILIGHT -> listOf(SkyBody.Moon) + SkyBody.planets +
            SkyBody.stars.filter { runCatching { Almanac.entry(it, ms).mag }.getOrDefault(9.0) <= TWILIGHT_MAG }
        SkyTime.NIGHT -> listOf(SkyBody.Moon) + SkyBody.planets + SkyBody.stars
    }

    /**
     * Which body the shots were most likely of. `shots` are one sight's readings (Hs) with their position; the
     * altitude is corrected roughly (dip and refraction, and the semi-diameter for a lower-limb Sun or Moon) before
     * comparing with Hc, so a match within a few minutes means the right body. With 2 or more shots a minute or more
     * apart, a body rising when the readings fall (or the other way) is marked and put after the others.
     */
    fun guess(shots: List<Shot>, heightOfEyeFt: Double, maxAlternates: Int = 3): BodyGuess? {
        val valid = shots.filter { it.hsDeg.isFinite() }.sortedBy { it.timeMs }
        if (valid.isEmpty()) return null
        val mid = valid[valid.size / 2]
        val pos = mid.dr
        val sky = runCatching { skyTime(pos, mid.timeMs) }.getOrNull() ?: return null
        val dipDeg = SightReduction.dipMin(heightOfEyeFt) / 60.0
        val ha = mid.hsDeg + dipDeg
        val hoRough = ha - SightReduction.refractionMin(ha) / 60.0
        // the readings' own trend (arc-minutes per minute), if the shots span a minute or more
        val span = (valid.last().timeMs - valid.first().timeMs) / 60_000.0
        val obsRate = if (valid.size >= 2 && span >= 1.0) (valid.last().hsDeg - valid.first().hsDeg) * 60.0 / span else null
        val facing = meanBearing(valid.mapNotNull { it.bearingDeg })
        val list = visible(sky, mid.timeMs).mapNotNull { b ->
            runCatching {
                val h = SightReduction.altAz(b, pos, mid.timeMs)
                if (h.hcDeg < -1.0) return@runCatching null                         // below the horizon
                // lower limb of the Sun or Moon reads about one semi-diameter low
                val sd = if (b == SkyBody.Sun || b == SkyBody.Moon) Almanac.entry(b, mid.timeMs, withMagnitude = false).sd / 60.0 else 0.0
                val off = abs(hoRough + sd - h.hcDeg) * 60.0
                if (off > MAX_OFF_DEG * 60.0) return@runCatching null
                val rateOk = obsRate?.takeIf { abs(it) >= 0.3 }?.let { r ->
                    val a = SightReduction.altAz(b, pos, mid.timeMs - 60_000L).hcDeg
                    val c = SightReduction.altAz(b, pos, mid.timeMs + 60_000L).hcDeg
                    val bodyRate = (c - a) * 60.0 / 2.0
                    abs(bodyRate) < 0.3 || (bodyRate > 0) == (r > 0)
                }
                val bearingOk = facing?.let { angleBetween(h.znDeg, it) <= FACING_TOL_DEG }
                BodyCandidate(b, h.hcDeg, h.znDeg, off, rateOk, bearingOk)
            }.getOrNull()
        }
        val sorted = list.sortedWith(compareBy<BodyCandidate> { it.bearingOk == false }.thenBy { it.rateOk == false }.thenBy { it.offMin })
        return BodyGuess(sky, sorted.take(1 + maxAlternates), facing)
    }

    /** The angle between two bearings (0–180°). */
    fun angleBetween(a: Double, b: Double): Double = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)

    /** Average of bearings around the circle, or null if there are none. */
    fun meanBearing(b: List<Double>): Double? {
        if (b.isEmpty()) return null
        val x = b.sumOf { kotlin.math.sin(Math.toRadians(it)) }; val y = b.sumOf { kotlin.math.cos(Math.toRadians(it)) }
        return (Math.toDegrees(kotlin.math.atan2(x, y)) + 360.0) % 360.0
    }
}

/** How serious a quality flag is. */
enum class Severity { NOTE, WARN }

data class QualityFlag(val severity: Severity, val text: String)

object SightQuality {
    /** Below this the refraction is uncertain. */
    const val LOW_DEG = 15.0
    /** Above this the body is hard to swing for and the line bends. */
    const val HIGH_DEG = 75.0
    /** A reading this far from the body's Hc (from GPS) usually means the wrong body or a misread sextant. */
    const val MISMATCH_MIN = 20.0
    /** Lines crossing at less than this make a weak fix. */
    const val CROSS_MIN_DEG = 30.0
    /** A running fix over a longer gap than this leans on the DR between the sights. */
    const val RUN_MAX_H = 4.0

    /** Flags for one worked sight. `best` is the Training body guess, if any. */
    fun sight(w: SightWork, best: BodyCandidate?): List<QualityFlag> = buildList {
        val valid = w.sight.shots.filter { it.hsDeg.isFinite() }
        if (valid.isEmpty()) return@buildList
        val timeOnly = w.sight.shots.size - valid.size
        if (timeOnly > 0) add(QualityFlag(Severity.NOTE, "$timeOnly shot${if (timeOnly > 1) "s have" else " has"} a time but no angle yet."))
        if (valid.size == 1) add(QualityFlag(Severity.NOTE, "One shot only: allowed, but a misreading can't be caught. 3 to 5 shots are better."))
        val dropped = valid.size - w.shotsUsed
        if (dropped > 0) add(QualityFlag(Severity.WARN, "$dropped shot${if (dropped > 1) "s are" else " is"} off the trend and left out."))
        w.shot?.let { sh ->
            val sky = runCatching { BodyId.skyTime(sh.dr, sh.timeMs) }.getOrNull()
            if (sky == SkyTime.NIGHT && w.sight.body != SkyBody.Moon)
                add(QualityFlag(Severity.WARN, "Full night: the horizon is hard to see, so this sight is unreliable. Stars are best in twilight (the Plan tab shows when)."))
        }
        val ho = w.line(Field.HO)?.expected
        if (ho != null && ho < LOW_DEG) add(QualityFlag(Severity.WARN, "Low body (%.0f°): refraction near the horizon is uncertain. Above 15° is better.".format(ho)))
        if (ho != null && ho > HIGH_DEG) add(QualityFlag(Severity.WARN, "High body (%.0f°): hard to swing the sextant and find the bottom of the arc.".format(ho)))
        val a = w.lop?.interceptNm
        val hc = w.line(Field.HC)?.expected
        if (hc != null && hc < 0.0 && w.lop?.drIsGps == true)
            add(QualityFlag(Severity.WARN, "${w.sight.body.name} is below the horizon at that time: it must be another body (see Which body?)."))
        else if (a != null && w.lop.drIsGps && abs(a) > MISMATCH_MIN)
            add(QualityFlag(Severity.WARN, "The reading is %.0f′ from where ${w.sight.body.name} should be: check the body, the time and the sextant reading.".format(abs(a))))
        if (best != null && best.body.name != w.sight.body.name && best.offMin < 30.0)
            add(QualityFlag(Severity.WARN, "This reading matches ${best.body.name} better than ${w.sight.body.name}."))
    }

    /** Flags for the fix: few lines, a poor crossing angle, a long running fix. */
    fun fix(lops: List<WorkLop>): List<QualityFlag> = buildList {
        if (lops.size < 2) return@buildList
        if (lops.size == 2) add(QualityFlag(Severity.NOTE, "Two lines: they always cross, so a mistake in either can't be seen. A third body checks them."))
        var best = 0.0
        for (i in lops.indices) for (j in i + 1 until lops.size) best = maxOf(best, crossAngle(lops[i].znDeg, lops[j].znDeg))
        if (best < CROSS_MIN_DEG) add(QualityFlag(Severity.WARN, "The lines cross at only %.0f°: a small error moves the fix a long way. Bodies 60–120° apart are best.".format(best)))
        val spanH = (lops.maxOf { it.timeMs } - lops.minOf { it.timeMs }) / 3_600_000.0
        if (spanH > RUN_MAX_H) add(QualityFlag(Severity.NOTE, "Running fix over %.1f h: the course and speed between the sights add their own error.".format(spanH)))
        if (lops.map { it.bodyName }.distinct().size == 1 && lops.size >= 2)
            add(QualityFlag(Severity.NOTE, "Every line is from ${lops.first().bodyName}: a running fix (advanced by the boat's track)."))
    }

    /** The angle at which two lines of position cross (0–90°), from their azimuths. */
    fun crossAngle(zn1: Double, zn2: Double): Double {
        val d = abs(((zn1 - zn2) % 180.0 + 180.0) % 180.0)
        return min(d, 180.0 - d)
    }
}

/** One line of the fix workbook: what it is, the equation, and the numbers («…» marks sextant and table values). */
data class FixLine(val label: String, val formula: String, val worked: String)

/** The final workbook: every reduced body brought together into the fix, then compared with GPS (or the DR). */
object FixWorking {
    private fun hms(ms: Long): String {
        val s = Math.floorMod(ms, 86_400_000L) / 1000
        return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
    }

    /** `truth`: the GPS position at the fix time, when it is to be compared (Training, or Navigator after "Compare"). */
    fun lines(works: List<SightWork>, fix: WorkFix?, truth: LatLon? = null): List<FixLine> = buildList {
        val withLop = works.filter { it.lop != null }
        for ((n, w) in withLop.withIndex()) {
            val l = w.lop!!
            val hs = w.shot?.hsDeg
            val ho = w.line(Field.HO)?.let { it.value ?: it.expected }
            val hc = w.line(Field.HC)?.let { it.value ?: it.expected }
            add(FixLine("Line ${n + 1} · ${l.bodyName} at ${hms(l.timeMs)} UT",
                "a = Ho − Hc, laid off from the assumed position along Zn",
                buildString {
                    if (hs != null) append("Hs «${Workbook.alt(hs)}» → ")
                    if (ho != null && hc != null) append("Ho ${Workbook.alt(ho)} − Hc ${Workbook.alt(hc)} = ")
                    append("%+.1f nm %s, Zn %05.1f°, AP %s %s".format(l.interceptNm, if (l.interceptNm >= 0) "toward" else "away",
                        l.znDeg, formatLat(l.assumed.lat), formatLon(l.assumed.lon)))
                }))
        }
        if (fix == null) return@buildList
        for ((n, adv) in fix.lops.withIndex()) {
            val orig = withLop.getOrNull(n)?.lop ?: continue
            val moved = distanceNm(orig.assumed, adv.assumed)
            if (moved >= 0.05) add(FixLine("Advance line ${n + 1} (${adv.bodyName})",
                "moved with the boat from the sight time to the fix time",
                "%.1f nm on %03.0f°T (%s track), %s → %s UT".format(moved, bearing(orig.assumed, adv.assumed),
                    if (adv.drIsGps) "GPS" else "DR", hms(orig.timeMs), hms(fix.timeMs))))
        }
        add(FixLine("Fix", "where the ${fix.lops.size} lines cross best (least squares, each line weighted 1 ÷ σ²)",
            "→ ${formatLat(fix.position.lat)} ${formatLon(fix.position.lon)} at ${hms(fix.timeMs)} UT · lines miss by %.1f nm".format(fix.residualNm)))
        fix.uncertainty?.let { u ->
            add(FixLine("95% circle", "2 × drms from each line's σ and how widely the lines cross", "= %.1f nm".format(u.radius95Nm)))
        }
        add(FixLine(if (fix.drIsGps) "Error against GPS" else "DR against the fix",
            "distance and bearing from the ${if (fix.drIsGps) "GPS" else "DR"} position to the fix",
            "%.1f nm toward %03.0f°T".format(fix.offsetNm, fix.offsetBearing)))
        if (truth != null && !fix.drIsGps) add(FixLine("Error against GPS", "distance and bearing from the GPS position to the fix",
            "%.1f nm toward %03.0f°T".format(distanceNm(truth, fix.position), bearing(truth, fix.position))))
    }
}

/** A latitude worked straight from one sight: a noon Sun sight or Polaris. */
data class LatitudeResult(val title: String, val latDeg: Double, val lines: List<FixLine>, val note: String? = null)

/**
 * The two simplest sights, taught first in Training. Both give latitude with simple arithmetic, no assumed position:
 *  - Noon sight: the Sun on the meridian (within 20 minutes of local noon; an ex-meridian correction brings a reading
 *    taken off noon up to the noon altitude). Lat = Dec + z with the Sun to the south, Dec − z to the north, z = 90° − Ho.
 *  - Polaris: Lat = Ho − p cos LHA + ½ (p sin LHA)² tan Ho, p = 90° − Dec (Polaris's distance from the pole).
 * Uses the sight's own working (the navigator's numbers at Check me / Navigator).
 */
object LatitudeSight {
    private fun dmText(deg: Double): String = Workbook.alt(deg)

    fun of(w: SightWork): LatitudeResult? {
        val shot = w.shot ?: return null
        fun v(f: Field) = w.line(f)?.let { it.value ?: it.expected }
        val ho = v(Field.HO) ?: return null
        val dec = v(Field.DEC) ?: return null
        val gha = v(Field.GHA) ?: return null
        val lha = norm360(gha + shot.dr.lon)
        val body = w.sight.body
        if (body == SkyBody.Sun) {
            val hourAngle = if (lha > 180.0) lha - 360.0 else lha          // + after noon (west of the meridian)
            val tMin = hourAngle * 4.0                                        // minutes of time from local noon
            if (abs(tMin) > 20.0) return null
            val south = dec < shot.dr.lat
            val z0 = abs(shot.dr.lat - dec).coerceAtLeast(1.0)                // noon zenith distance from the DR
            val aSec = 1.9635 * kotlin.math.cos(Math.toRadians(shot.dr.lat)) * kotlin.math.cos(Math.toRadians(dec)) /
                kotlin.math.sin(Math.toRadians(z0))
            val corrMin = aSec * tMin * tMin / 60.0
            val hoNoon = ho + corrMin / 60.0
            val z = 90.0 - hoNoon
            val lat = if (south) dec + z else dec - z
            val lines = buildList {
                add(FixLine("Noon sight", "the Sun on your meridian: it is highest, due ${if (south) "south" else "north"}",
                    "%.1f min %s local noon (LHA %05.1f°)".format(abs(tMin), if (tMin < 0) "before" else "after", lha)))
                if (abs(tMin) >= 0.5) add(FixLine("Ex-meridian correction",
                    "Δh = 1.9635″ × cos Lat × cos Dec ÷ sin z × t² (t = minutes from noon), added to Ho",
                    "= %.2f″ × %.1f² = %+.1f′ → Ho at noon %s".format(aSec, abs(tMin), corrMin, dmText(hoNoon))))
                add(FixLine("Zenith distance", "z = 90° − Ho", "= 90° − ${dmText(hoNoon)} = ${dmText(z)}"))
                add(FixLine("Latitude", if (south) "Lat = Dec + z (Sun to the south)" else "Lat = Dec − z (Sun to the north)",
                    "= «${Workbook.decText(dec)}» ${if (south) "+" else "−"} ${dmText(z)} = ${Workbook.latText(lat)}"))
            }
            return LatitudeResult("Latitude from the noon Sun", lat, lines,
                if (abs(tMin) > 4.0) "Taken %.0f minutes from noon: corrected, but shots within 4 minutes of noon are best.".format(abs(tMin)) else null)
        }
        if (body.name == "Polaris") {
            val p = 90.0 - dec
            val pr = Math.toRadians(p)
            val first = p * kotlin.math.cos(Math.toRadians(lha))
            val second = Math.toDegrees(0.5 * (pr * kotlin.math.sin(Math.toRadians(lha))).let { it * it } * kotlin.math.tan(Math.toRadians(ho)))
            val lat = ho - first + second
            val lines = listOf(
                FixLine("Polar distance", "p = 90° − Dec (how far Polaris is from the pole)", "= 90° − «${Workbook.decText(dec)}» = %.1f′".format(p * 60.0)),
                FixLine("LHA Polaris", "LHA = GHA + longitude (east +, west −), from the DR", "= ${Workbook.ang(gha)} + ${Workbook.lonText(shot.dr.lon)} = ${Workbook.ang(lha)}"),
                FixLine("Latitude", "Lat = Ho − p cos LHA + ½ (p sin LHA)² tan Ho",
                    "= ${dmText(ho)} − %.1f′ + %.1f′ = %s".format(first * 60.0, second * 60.0, Workbook.latText(lat))),
            )
            return LatitudeResult("Latitude from Polaris", lat, lines)
        }
        return null
    }
}
