package com.thirdcoastsailing.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GaugeFilter: speed and course blanked when GPS can't back them up (Darren's rule, 2026-11-22). */
class GaugeFilterTest {
    private var t = 0L
    private val g = GaugeFilter()

    /** One fix a second, like the phone's GPS. */
    private fun fix(sog: Double?, brg: Double? = 90.0, sAcc: Double? = null, bAcc: Double? = null): GaugeFilter.Out {
        t += 1000
        return g.update(t, sog, sAcc, brg, bAcc)
    }

    @Test fun lyingStill_withNoise_showsNothing() {
        // 0.2-0.4 kt of GPS noise at anchor, the course swinging about
        repeat(60) { val o = fix(listOf(0.2, 0.4, 0.3, 0.35)[it % 4], brg = (it * 47 % 360).toDouble())
            assertNull(o.sogKn); assertFalse(o.headingLive); assertNull(o.headingDeg) }
    }

    @Test fun speed_comesBackAfter3sAbove06_goesBelow05Average() {
        repeat(3) { assertNull(fix(0.7).sogKn) }                     // 0, 1, 2 s above 0.6: not yet
        assertEquals(0.7, fix(0.7).sogKn!!, 1e-9)                    // 3 s: shown
        assertEquals(0.55, fix(0.55).sogKn!!, 1e-9)                  // between 0.5 and 0.6: still shown (hysteresis)
        assertEquals(0.3, fix(0.3).sogKn!!, 1e-9)                    // one low fix: the 5-s average (0.6) is still fine
        repeat(3) { fix(0.3) }
        assertNull(fix(0.3).sogKn)                                    // the average has dropped under 0.5
        assertNull(fix(0.65).sogKn)                                   // and it waits 3 s again
    }

    @Test fun speed_aDipBreaksTheWait() {
        fix(0.7); fix(0.7); fix(0.4)                                  // the wait starts over
        repeat(3) { assertNull(fix(0.7).sogKn) }
        assertEquals(0.7, fix(0.7).sogKn!!, 1e-9)
    }

    @Test fun course_offBelow08_backAfter3sAbove12_ringHeldMeanwhile() {
        repeat(3) { assertFalse(fix(1.5, brg = 200.0).headingLive) }
        val on = fix(1.5, brg = 201.0)
        assertTrue(on.headingLive); assertEquals(201.0, on.headingDeg!!, 1e-9)
        assertTrue(fix(1.0, brg = 205.0).headingLive)                 // between 0.8 and 1.2: still live
        repeat(6) { fix(0.4, brg = 330.0) }                           // slowing: live until the 5-s average is under 0.8
        val off = fix(0.4, brg = 10.0)
        assertFalse(off.headingLive)
        assertEquals(330.0, off.headingDeg!!, 1e-9)                   // the ring stays at the last good course, not 10°
    }

    @Test fun noBearingInTheFix_isNoCourse() {
        repeat(5) { fix(3.0) }
        assertTrue(fix(3.0).headingLive)
        assertFalse(fix(3.0, brg = null).headingLive)
    }

    @Test fun reportedAccuracy_decidesInsteadOfTheFixedSpeeds() {
        // a good receiver: 0.1 kt speed accuracy, 10° bearing accuracy, sailing at 0.4 kt (under the fixed 0.6)
        repeat(3) { fix(0.4, sAcc = 0.1, bAcc = 10.0) }
        val o = fix(0.4, sAcc = 0.1, bAcc = 10.0)
        assertEquals(0.4, o.sogKn!!, 1e-9); assertTrue(o.headingLive)
        // bearing accuracy 18°: inside the 15-20° band, still live; over 20°: blank
        assertTrue(fix(0.4, sAcc = 0.1, bAcc = 18.0).headingLive)
        assertFalse(fix(0.4, sAcc = 0.1, bAcc = 25.0).headingLive)
        // a poor speed accuracy: 1.2 kt at ±0.8 kt is under twice its accuracy, so blank, though over the fixed 0.6
        repeat(5) { fix(1.2, sAcc = 0.8, bAcc = 25.0) }
        assertNull(fix(1.2, sAcc = 0.8, bAcc = 25.0).sogKn)
    }

    @Test fun noSpeedInTheFix_blanksSpeed() {
        repeat(4) { fix(2.0) }
        assertEquals(2.0, fix(2.0).sogKn!!, 1e-9)
        assertNull(fix(null).sogKn)
    }
}
