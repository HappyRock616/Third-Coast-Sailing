package com.thirdcoastsailing.app

/**
 * What the gauge shows for speed and course: only values the GPS can back up (Darren, 2026-11-22). At rest or very
 * slow, GPS speed wanders by 0.2-0.4 kt and the course swings: its error is about atan(noise / speed), roughly 22° at
 * 0.5 kt, 11° at 1 kt and 6° at 2 kt.
 *
 *  - Speed: blank ("—") when the 5-second average drops below 0.5 kt; back after 3 s above 0.6 kt.
 *  - Course: blank when the 5-second average speed drops below 0.8 kt; back after 3 s above 1.2 kt. While blank, the
 *    gauge ring stays at the last good course, dimmed, with "—" in its box.
 *  - Where the phone reports how accurate its GPS is, that decides instead of the fixed speeds: speed counts when it
 *    is at least twice its accuracy (blank again when the average falls under 1.6 times), course when its accuracy is
 *    15° or better (blank again over 20°). The 3-second wait is the same.
 *
 * Only the gauge uses this. The chart keeps BoatLocation's last good course, so it doesn't spin or snap north at
 * anchor; the watch applies the same rule to its own GPS. The cut-offs are to be checked against a 10-minute log of
 * the phone lying still (debug builds log every fix: adb logcat -s TcsGauge). Pure Kotlin: GaugeFilterTest.
 */
class GaugeFilter {
    /** `headingDeg`: where to turn the ring. `headingLive` false: that is the last good course (or none yet), dimmed. */
    data class Out(val sogKn: Double?, val headingDeg: Double?, val headingLive: Boolean)

    companion object {
        const val SPEED_OFF_KN = 0.5
        const val SPEED_ON_KN = 0.6
        const val COURSE_OFF_KN = 0.8
        const val COURSE_ON_KN = 1.2
        /** Speed counts at this many times its reported accuracy, and is blanked again under [SPEED_ACC_OFF] times. */
        const val SPEED_ACC_ON = 2.0
        const val SPEED_ACC_OFF = 1.6
        /** Course counts at this reported accuracy or better, and is blanked again when worse than [COURSE_ACC_OFF_DEG]. */
        const val COURSE_ACC_ON_DEG = 15.0
        const val COURSE_ACC_OFF_DEG = 20.0
        const val AVG_MS = 5_000L
        const val ON_MS = 3_000L
    }

    private val recent = ArrayDeque<Pair<Long, Double>>()           // (fix time, speed) over the last 5 s
    private var speedOk = false
    private var speedSince = -1L
    private var courseOk = false
    private var courseSince = -1L
    private var lastCourse: Double? = null

    /**
     * One GPS fix: its time (ms), speed (kn), speed accuracy (kn), this fix's own bearing (°, not a held one) and the
     * bearing's accuracy (°), each null when the phone doesn't give it.
     */
    fun update(timeMs: Long, sogKn: Double?, speedAccKn: Double?, bearingDeg: Double?, bearingAccDeg: Double?): Out {
        if (recent.isNotEmpty() && timeMs < recent.last().first) recent.clear()      // the clock jumped back
        if (sogKn != null) recent.addLast(timeMs to sogKn)
        while (recent.isNotEmpty() && timeMs - recent.first().first >= AVG_MS) recent.removeFirst()
        val avg = if (recent.isEmpty()) null else recent.sumOf { it.second } / recent.size

        val sAcc = speedAccKn?.takeIf { it > 0 }
        val speedIn = sogKn != null && if (sAcc != null) sogKn >= SPEED_ACC_ON * sAcc else sogKn > SPEED_ON_KN
        val speedOut = sogKn == null || avg == null || if (sAcc != null) avg < SPEED_ACC_OFF * sAcc else avg < SPEED_OFF_KN
        if (speedOk) { if (speedOut) { speedOk = false; speedSince = -1L } }
        else if (!speedIn) speedSince = -1L
        else { if (speedSince < 0) speedSince = timeMs; if (timeMs - speedSince >= ON_MS) speedOk = true }

        val cAcc = bearingAccDeg?.takeIf { it > 0 }
        val courseIn = bearingDeg != null && sogKn != null && if (cAcc != null) cAcc <= COURSE_ACC_ON_DEG else sogKn > COURSE_ON_KN
        val courseOut = bearingDeg == null || if (cAcc != null) cAcc > COURSE_ACC_OFF_DEG else avg == null || avg < COURSE_OFF_KN
        if (courseOk) { if (courseOut) { courseOk = false; courseSince = -1L } }
        else if (!courseIn) courseSince = -1L
        else { if (courseSince < 0) courseSince = timeMs; if (timeMs - courseSince >= ON_MS) courseOk = true }
        if (courseOk) lastCourse = bearingDeg

        return Out(if (speedOk) sogKn else null, lastCourse, courseOk)
    }
}
