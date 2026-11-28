package com.thirdcoastsailing.app.celestial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Training checks: which body was shot, quality flags, the fix workbook and the «variable» marks. */
class SightCheckTest {

    private val evening = 1792280760000L      // 2026-10-17 23:46 UTC: evening twilight on Lake Michigan
    private val noon = 1792255200000L         // 2026-10-17 16:40 UTC: daytime there
    private val here = LatLon(43.0, -86.9)
    private val eye = 9.0

    /** The sextant reading that reduces to exactly the body's Hc at `pos` (a perfect sight). */
    private fun perfectHs(b: SkyBody, pos: LatLon, t: Long): Double {
        val hc = SightReduction.altAz(b, pos, t).hcDeg
        val probe = SightInput(b, t, hc, defaultLimb(b), 0.0, eye)
        var hs = hc
        repeat(10) { hs += hc - SightReduction.correct(probe.copy(hsDeg = hs), Almanac.entry(b, t)).hoDeg }
        return hs
    }

    private fun shots(b: SkyBody, t: Long, n: Int = 3) = List(n) { i ->
        val ti = t + i * 60_000L
        Shot(ti, perfectHs(b, here, ti), here)
    }

    @Test fun skyTime_dayAndTwilight() {
        assertEquals(SkyTime.DAY, BodyId.skyTime(here, noon))
        assertEquals(SkyTime.TWILIGHT, BodyId.skyTime(here, evening))
    }

    @Test fun guess_findsTheStarActuallyShot_withAtMost3Alternates() {
        val vega = SkyBody.byName("Vega")!!
        val g = BodyId.guess(shots(vega, evening), eye)
        assertNotNull(g)
        assertEquals("Vega", g!!.best!!.body.name)
        assertTrue(g.best!!.offMin < 3.0)
        assertTrue(g.candidates.size <= 4)
        // only bodies that can be seen in twilight: never the Sun
        assertFalse(g.candidates.any { it.body == SkyBody.Sun })
    }

    @Test fun guess_byDayListsOnlyDaytimeBodies() {
        val g = BodyId.guess(shots(SkyBody.Sun, noon), eye)!!
        assertEquals("Sun", g.best!!.body.name)
        assertTrue(g.candidates.all { it.body == SkyBody.Sun || it.body == SkyBody.Moon || it.body.name == "Venus" })
    }

    @Test fun quality_flagsOneShotAndWrongBody() {
        val vega = SkyBody.byName("Vega")!!
        val set = WorkbookSettings(SkillLevel.BEGINNER, eye, 0.0)
        val one = Workbook.work(WorkbookSight(1, vega, shots = shots(vega, evening, 1)), set)
        assertTrue(SightQuality.sight(one, null).any { it.text.startsWith("One shot only") })
        // shots of Vega entered as Deneb: the reading is far from where Deneb is
        val deneb = SkyBody.byName("Deneb")!!
        val wrong = Workbook.work(WorkbookSight(2, deneb, shots = shots(vega, evening)), set)
        val best = BodyId.guess(wrong.sight.shots, eye)!!.best
        assertTrue(SightQuality.sight(wrong, best).any { it.text.contains("matches Vega") || it.text.contains("from where Deneb") })
    }

    @Test fun quality_fixFlagsTwoLinesAndPoorCrossing() {
        val a = WorkLop("A", evening, here, 90.0, 1.0, here)
        val b = WorkLop("B", evening, here, 110.0, 1.0, here)
        val flags = SightQuality.fix(listOf(a, b))
        assertTrue(flags.any { it.text.startsWith("Two lines") })
        assertTrue(flags.any { it.text.contains("cross at only 20°") })
        assertEquals(20.0, SightQuality.crossAngle(90.0, 110.0), 1e-9)
        assertEquals(30.0, SightQuality.crossAngle(10.0, 340.0), 1e-9)
    }

    @Test fun workedEquations_markSextantAndTableValues_andTheFixWorkbookAddsUp() {
        val set = WorkbookSettings(SkillLevel.BEGINNER, eye, 0.0)
        val names = listOf("Vega", "Arcturus", "Altair")
        val sights = names.mapIndexed { i, n -> WorkbookSight(i.toLong(), SkyBody.byName(n)!!, shots = shots(SkyBody.byName(n)!!, evening + i * 240_000L)) }
        val (works, fix) = Workbook.solve(sights, set)
        val ha = works[0].line(Field.HA)!!.worked
        assertTrue("Hs marked", ha.contains("«"))
        assertEquals(ha.count { it == '«' }, ha.count { it == '»' })
        assertFalse(Workbook.plain(ha).contains("«"))
        assertNotNull(fix)
        val lines = FixWorking.lines(works, fix)
        assertEquals(3, lines.count { it.label.startsWith("Line ") })
        assertTrue(lines.any { it.label == "Fix" })
        assertTrue(lines.last().label.startsWith("Error against GPS"))
        assertTrue(fix!!.offsetNm < 1.0)                       // perfect sights land on the GPS position
    }

    @Test fun facing_putsTheStarInThatDirectionFirst() {
        val vega = SkyBody.byName("Vega")!!
        val zn = SightReduction.altAz(vega, here, evening).znDeg
        val faced = shots(vega, evening).map { it.copy(bearingDeg = zn + 20.0) }
        val g = BodyId.guess(faced, eye)!!
        assertEquals("Vega", g.best!!.body.name)
        assertEquals(true, g.best!!.bearingOk)
        // facing the opposite way: Vega is marked as the wrong direction and moves behind any body that fits
        val back = BodyId.guess(shots(vega, evening).map { it.copy(bearingDeg = zn + 180.0) }, eye)!!
        assertEquals(false, back.candidates.first { it.body.name == "Vega" }.bearingOk)
        assertEquals(90.0, BodyId.meanBearing(listOf(80.0, 100.0))!!, 1e-6)
        assertEquals(0.0, BodyId.meanBearing(listOf(350.0, 10.0))!!, 1e-6)
    }

    @Test fun noonSun_givesLatitude() {
        val day = 1792209600000L                                   // 2026-10-17 00:00 UTC
        val lan = SightPlanner.twilight(here, day).localApparentNoon!!
        val set = WorkbookSettings(SkillLevel.BEGINNER, eye, 0.0)
        // shots 3 minutes either side of noon: the ex-meridian correction brings them to the noon altitude
        val sh = listOf(-3, 0, 3).map { m -> val t = lan + m * 60_000L; Shot(t, perfectHs(SkyBody.Sun, here, t), here) }
        val w = Workbook.work(WorkbookSight(1, SkyBody.Sun, shots = sh), set)
        val r = LatitudeSight.of(w)
        assertNotNull(r)
        assertEquals(43.0, r!!.latDeg, 1.5 / 60.0)
        assertTrue(r.lines.last().worked.contains("«"))            // Dec from the tables, in orange
        // two hours from noon it is not a noon sight
        val far = Workbook.work(WorkbookSight(2, SkyBody.Sun, shots = shots(SkyBody.Sun, lan + 2 * 3_600_000L)), set)
        assertEquals(null, LatitudeSight.of(far))
    }

    @Test fun polaris_givesLatitude() {
        val polaris = SkyBody.byName("Polaris")!!
        val set = WorkbookSettings(SkillLevel.BEGINNER, eye, 0.0)
        val w = Workbook.work(WorkbookSight(1, polaris, shots = shots(polaris, evening)), set)
        val r = LatitudeSight.of(w)
        assertNotNull(r)
        assertEquals(43.0, r!!.latDeg, 1.5 / 60.0)
    }

    @Test fun checkMe_typesAndChecksEveryLine() {
        val vega = SkyBody.byName("Vega")!!
        val set = WorkbookSettings(SkillLevel.INTERMEDIATE, eye, 0.0)
        val w = Workbook.work(WorkbookSight(1, vega, shots = shots(vega, evening)), set)
        assertTrue(w.lines.all { it.check == Check.EMPTY })
        assertEquals(null, w.lop)                                  // plotted once every line is filled
        val typed = w.lines.associate { it.field to it.expected }
        val done = Workbook.work(WorkbookSight(1, vega, shots = shots(vega, evening), entries = typed), set)
        assertTrue(done.lines.all { it.check == Check.OK })
        assertNotNull(done.lop)
    }
}
