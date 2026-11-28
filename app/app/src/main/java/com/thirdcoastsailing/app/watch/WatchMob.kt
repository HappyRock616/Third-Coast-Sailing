package com.thirdcoastsailing.app.watch

/*
 * MOB from the watch (MOB_MARK / MOB_RESET), which can arrive late: the watch keeps commands tapped while it isn't
 * linked and sends them after the next pairing (LINKTEST.md, 2026-11-22: a MOB tapped an hour earlier was raised with
 * the arrival time and the phone's position then, and its MOB_RESET, carrying the real time, didn't match).
 *
 *  - The MOB's time is the watch's tMark: when the person went in, however late it arrives. MOB_RESET matches it.
 *  - The pin: the phone's fresh fix if the mark is recent (as the phone's own MOB button); else the watch's GPS at the
 *    mark; else the phone's position at the mark from its recent fixes; else (late, nothing known at the mark) the
 *    phone's position on arrival, flagged on screen as not the mark.
 *  - A MOB_MARK followed by a MOB_RESET of the same tMark in one request was marked and cleared on the watch while
 *    unlinked: it is acknowledged but not raised.
 *
 * Pure Kotlin, unit tested (WatchLinkTest).
 */
object WatchMob {
    /** A mark older than this when it arrives is "late": the phone's position now isn't the person's. */
    const val LATE_MS = 30_000L
    /** Phone fixes kept for placing a late mark, at least this far apart, for this long. */
    const val HISTORY_STEP_MS = 15_000L
    const val HISTORY_MS = 3 * 3_600_000L
    /** A phone position at the mark: between two fixes at most 10 minutes apart, or one within 2 minutes. */
    private const val BRACKET_MS = 10 * 60_000L
    private const val NEAR_MS = 2 * 60_000L

    /** One phone fix for the history: GPS time (ms) and position. */
    data class Fix(val timeMs: Long, val lat: Double, val lon: Double)

    /**
     * Where to put the pin. `lat`/`lon` null: wait for the phone's next fresh fix (as the phone's own MOB with no
     * fix). `approx`: the pin is the phone's position when the MOB arrived, not where it was marked.
     */
    data class Pin(val lat: Double?, val lon: Double?, val approx: Boolean, val source: String)

    fun place(nowMs: Long, markMs: Long, watchLat: Double?, watchLon: Double?, phoneFresh: Fix?, history: List<Fix>): Pin {
        val late = nowMs - markMs > LATE_MS
        if (!late && phoneFresh != null) return Pin(phoneFresh.lat, phoneFresh.lon, false, "phone GPS")
        if (watchLat != null && watchLon != null) return Pin(watchLat, watchLon, false, "watch GPS at the mark")
        positionAt(history, markMs)?.let { return Pin(it.lat, it.lon, false, "phone's fixes around the mark") }
        if (!late) return Pin(null, null, false, "the phone's next GPS fix")
        return Pin(phoneFresh?.lat, phoneFresh?.lon, true, "the phone's position on arrival, not at the mark")
    }

    /** The phone's position at `tMs` from its recent fixes (oldest first), or null if none is close enough in time. */
    fun positionAt(history: List<Fix>, tMs: Long): Fix? {
        val before = history.lastOrNull { it.timeMs <= tMs }
        val after = history.firstOrNull { it.timeMs >= tMs }
        if (before != null && after != null && after.timeMs - before.timeMs <= BRACKET_MS) {
            if (after.timeMs == before.timeMs) return before
            val k = (tMs - before.timeMs).toDouble() / (after.timeMs - before.timeMs)
            return Fix(tMs, before.lat + (after.lat - before.lat) * k, before.lon + (after.lon - before.lon) * k)
        }
        return listOfNotNull(before, after).filter { kotlin.math.abs(it.timeMs - tMs) <= NEAR_MS }.minByOrNull { kotlin.math.abs(it.timeMs - tMs) }
    }

    /** Add a fix to the history (oldest first): one per [HISTORY_STEP_MS], the last [HISTORY_MS]. */
    fun remember(history: ArrayDeque<Fix>, f: Fix) {
        if (history.isNotEmpty() && f.timeMs < history.last().timeMs) history.clear()          // the clock jumped back
        if (history.isEmpty() || f.timeMs - history.last().timeMs >= HISTORY_STEP_MS) history.addLast(f)
        while (history.isNotEmpty() && history.first().timeMs < f.timeMs - HISTORY_MS) history.removeFirst()
    }

    /** tMarks of MOB_MARKs in this request that a later MOB_RESET in the same request clears. */
    fun clearedInBatch(msgs: List<List<Any?>>): Set<Int> {
        val marked = mutableSetOf<Int>()
        val cleared = mutableSetOf<Int>()
        for (m in msgs) {
            val t = m.getOrNull(3) as? Int ?: continue
            when (m.getOrNull(1)) {
                Msg.MOB_MARK -> marked += t
                Msg.MOB_RESET -> if (t in marked) cleared += t
            }
        }
        return cleared
    }

    /** Does a MOB_RESET carrying `t` (seconds; null = whatever is active) clear the active MOB marked at `markMs`? */
    fun resetMatches(t: Int?, markMs: Long): Boolean = t == null || kotlin.math.abs(t.toLong() - markMs / 1000) <= 1
}
