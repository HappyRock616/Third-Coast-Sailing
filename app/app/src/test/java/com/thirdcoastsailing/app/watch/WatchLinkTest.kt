package com.thirdcoastsailing.app.watch

import com.thirdcoastsailing.app.Polar
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Garmin watch link. The byte vectors are shared with the watch project (Documents\Garmin Apps\TCSCompanion,
 * reference/wire.test.js and source/Wire.mc): change them only together.
 */
class WatchLinkTest {

    private val hello = listOf(1, 101, 7, 1, "006-B4426-00", 19, 1795000000, -123456789, false, 4821)
    private val helloHex = "070a030103650307030106 0c3030362d42343432362d3030 0313 05c086fd6a 05eb32a4f8 01 04d512".replace(" ", "")

    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    // ------------------------------------------------------------------ wire format (shared vectors)

    @Test fun encoding_matchesTheSharedVector_andRoundTrips() {
        val b = WatchWire.encode(hello)
        assertEquals(helloHex, WatchWire.hex(b))
        assertEquals(hello, WatchWire.decode(b))
    }

    @Test fun integerSizes_andEdges() {
        for (n in listOf(0, 1, -1, 127, -128, 128, -129, 32767, -32768, 32768, -32769, Int.MAX_VALUE, Int.MIN_VALUE))
            assertEquals(n, WatchWire.decode(WatchWire.encode(n)))
        assertEquals(2, WatchWire.encode(127).size)
        assertEquals(3, WatchWire.encode(128).size)
        assertEquals(5, WatchWire.encode(32768).size)
        assertEquals(13, WatchWire.decode(WatchWire.encode(12.6)))          // floats are rounded
        assertEquals(-12, WatchWire.decode(WatchWire.encode(-12.5)))        // like JavaScript's Math.round
    }

    @Test fun nestedArrays_strings_booleans() {
        val route = listOf(1, 6, 300, 2, listOf(listOf(43063100, -86228400), listOf(43038900, -87906500)))
        assertEquals(route, WatchWire.decode(WatchWire.encode(route)))
        val mixed = listOf(true, false, null, "Þriðji")
        assertEquals(mixed, WatchWire.decode(WatchWire.encode(mixed)))
        assertTrue(runCatching { WatchWire.decode(byteArrayOf(7, 2, 3, 1)) }.isFailure)
        assertTrue(runCatching { WatchWire.decode(byteArrayOf(3, 1, 0)) }.isFailure)      // trailing byte
    }

    @Test fun framing_splitsInto20ByteChunks_andReassembles() {
        val msg = WatchWire.encode(hello)                                    // 41 bytes -> 3 chunks
        val ch = WatchWire.frame(msg, 5)
        assertEquals(3, ch.size)
        assertTrue(ch.all { it.size <= WatchWire.CHUNK })
        assertEquals(0x85.toByte(), ch[0][0]); assertEquals(0x05.toByte(), ch[1][0]); assertEquals(0x45.toByte(), ch[2][0])
        val r = WatchWire.Reassembler()
        assertNull(r.push(ch[0])); assertNull(r.push(ch[1]))
        assertEquals(hello, r.push(ch[2]))
        val one = WatchWire.frame(WatchWire.encode(listOf(1, 13, 9, 5, 0)), 63)
        assertEquals(1, one.size); assertEquals(0xFF.toByte(), one[0][0])
        assertEquals(listOf(1, 13, 9, 5, 0), r.push(one[0]))
        // a lost middle chunk drops the message, and the next one still arrives
        assertNull(r.push(ch[0])); assertNull(r.push(ch[2]))
        val ch2 = WatchWire.frame(msg, 6)
        r.push(ch2[0]); r.push(ch2[1])
        assertEquals(hello, r.push(ch2[2]))
    }

    @Test fun advertisingData() {
        val ad = WatchWire.advert(0x7f3a1c02, "Third Wind")
        assertEquals("544301021c3a7f" + WatchWire.hex("Third Wind".toByteArray()), WatchWire.hex(ad))
        assertEquals(0x7f3a1c02 to "Third Wind", WatchWire.parseAdvert(ad))
        assertEquals(0x12347f3a to "TCS 7F3A", WatchWire.parseAdvert(WatchWire.advert(0x12347f3a, "")))
        assertEquals(7 + 14, WatchWire.advert(1, "A very long boat name").size)
        assertEquals(7 + 13, WatchWire.advert(1, "Þriðji Þriðji").size)          // cut at a whole character, not mid-letter
        assertNull(WatchWire.parseAdvert(byteArrayOf(0x54, 0x43, 2, 0, 0, 0, 0)))
        assertArrayEquals(unhex("54430101000000"), WatchWire.advert(1, null))
    }

    // ------------------------------------------------------------------ message fields

    @Test fun messageFields_scaleToTenths_e6_andSeconds() {
        assertEquals(0, WatchMessages.deg10(359.96))                          // rounds up to 360.0 = 0
        assertEquals(3599, WatchMessages.deg10(359.94))
        assertEquals(0, WatchMessages.deg10(360.0))
        assertEquals(2705, WatchMessages.deg10(-89.5))
        assertNull(WatchMessages.t10(Double.NaN))
        assertEquals(43063100, WatchMessages.e6(43.0631))
        val st = WatchMessages.state(1_795_000_000_123L, 0, -6.04, 1, true, false, true, false)
        assertEquals(listOf(1_795_000_000, 0, -60, 1, true, false, true, false), st)
        val wx = WatchMessages.wx(225.0, 14.26, null, 3.0, Double.NaN, 5.5, false, 1_795_000_000_000L)
        assertEquals(listOf(2250, 143, null, 30, null, 55, false, 1_795_000_000), wx)
        val an = WatchMessages.anchor(true, 45.0, -85.0, 99.6, alarming = false, snoozedUntilMs = 2_000_000L, nowMs = 1_000_000L, gpsLost = false)
        assertEquals(listOf(true, 45000000, -85000000, 100, 2, 2000, false), an)
        assertEquals(listOf(false, null, null, 0, 0), WatchMessages.mob(false, null, null, 123_000L, false))
        assertEquals((1_795_000_000 % 10_000_000) * 10 + 2, WatchMessages.shotId(1_795_000_000, 2))
    }

    @Test fun polar_fitsTheWire_andTheLiteCurveHas13Points() {
        val p = Polar(listOf(6.0, 12.0), listOf(0.0, 90.0, 180.0), listOf(listOf(0.0, 0.0), listOf(5.0, 7.0), listOf(4.0, 6.0)))
        assertEquals(listOf(listOf(60, 120), listOf(0, 900, 1800), listOf(listOf(0, 0), listOf(50, 70), listOf(40, 60))), WatchMessages.polar(p))
        val curve = WatchMessages.polarCurve(p, 12.0)
        assertEquals(120, curve[0])
        assertEquals(13, (curve[1] as List<*>).size)
        assertEquals(70, (curve[1] as List<*>)[6])                           // TWA 90 at 12 kn
        // the whole polar message stays under 1 KB for a large table
        val big = Polar(List(10) { 4.0 + it * 2 }, List(25) { it * 7.5 }, List(25) { List(10) { 6.5 } })
        assertTrue(WatchWire.encode(listOf(1, 3, 1) + WatchMessages.polar(big)!!).size < 1024)
    }

    @Test fun anchorTrace_chunksOf60_offsetsInFeet() {
        val trace = List(150) { 45.0 + it * 1e-6 to -85.0 }
        val msgs = WatchMessages.anchorTrace(45.0, -85.0, trace, lastMs = 10_000_000L, intervalS = 120, maxPoints = 90)
        assertEquals(2, msgs.size)                                           // 90 points: 60 + 30
        assertEquals(listOf(0, 2), msgs[0].take(2))
        assertEquals(10_000 - 89 * 120, msgs[0][2])
        assertEquals(120, (msgs[0][4] as List<*>).size)
        assertEquals(60, (msgs[1][4] as List<*>).size)
        val (dx, dy) = WatchMessages.offsetFt(45.0, -85.0, 45.001, -85.0)
        assertEquals(0, dx); assertEquals(365, dy)                           // 0.001° of latitude ≈ 365 ft
        msgs.forEach { assertTrue(WatchWire.encode(listOf(1, 9, 1) + it).size < 1024) }
    }

    // ------------------------------------------------------------------ pairing proof (shared vector)

    @Test fun pairingProof_matchesTheSharedVector() {
        // reference/wire.test.js PROOF_VECTOR, cross-checked there against .NET HMACSHA256
        val token = listOf(0x01020304, -2, 0x7fffffff, 12345)
        val nonce = listOf(0x11223344, -559038737)
        val p = WatchAuth.proof(token, nonce, 987654321)
        assertEquals(listOf(2097231789, 341873637), p)
        assertTrue(WatchAuth.matches(p, listOf(2097231789, 341873637)))
        assertFalse(WatchAuth.matches(p, listOf(2097231789, 341873638)))
        assertFalse(WatchAuth.proof(token, listOf(nonce[0] + 1, nonce[1]), 987654321) == p)    // a new nonce, a new proof
        assertFalse(WatchAuth.proof(listOf(1, 2, 3, 4), nonce, 987654321) == p)               // another token, another proof
        assertEquals(4, WatchAuth.words(4).size)
    }

    // ------------------------------------------------------------------ pairing and duplicates

    private class FakeHost : WatchHost {
        val allowed = mutableMapOf<Int, List<Int>>()
        val asked = mutableListOf<Int>()
        var trustedCount = 0
        val commands = mutableListOf<Int>()
        var result = Msg.ACK_OK
        var seenSaves = 0
        val seen = mutableMapOf<Int, LinkedHashMap<Int, Int>>()
        override fun tokenFor(watchId: Int) = allowed[watchId]
        override fun askUser(session: WatchSession, watchId: Int, code: Int) { asked += code }
        override fun onTrusted(session: WatchSession) { trustedCount++ }
        override fun onPage(session: WatchSession, page: Int) {}
        override fun onCommand(session: WatchSession, type: Int, fields: List<Any?>): Int { commands += type; return result }
        override fun onBye(session: WatchSession) {}
        override fun seenFor(watchId: Int) = seen.getOrPut(watchId) { LinkedHashMap() }
        override fun seenChanged(watchId: Int) { seenSaves++ }
    }

    /** What the session sent, after a trip through the wire encoding. */
    private class Wire {
        val sent = mutableListOf<List<Any?>>()
        @Suppress("UNCHECKED_CAST")
        fun out(m: List<Any?>) { sent += WatchWire.decode(WatchWire.encode(m)) as List<Any?> }
        fun last() = sent.last()
    }

    /** A clock the test moves (ms). */
    private class Clock(var ms: Long = 1_795_000_000_000L) { fun now() = ms; val sec get() = (ms / 1000).toInt() }

    private val token = listOf(11, -22, 33, -44)

    private fun helloMsg(seq: Int, hasToken: Boolean, code: Int?) = listOf(1, 101, seq, 1, "006-B4426-00", 19, 0, 77, hasToken, code)

    /** The watch's answer to the last PAIR 4. */
    @Suppress("UNCHECKED_CAST")
    private fun proveMsg(seq: Int, w: Wire, tok: List<Int> = token): List<Any?> {
        val nonce = w.sent.last { it[1] == Msg.PAIR && it[3] == Msg.PAIR_PROVE }[4] as List<Int>
        return listOf(1, Msg.PROVE, seq) + WatchAuth.proof(tok, nonce, 77)
    }

    /** A session with the known watch 77 connected and trusted. */
    private fun trustedSession(host: FakeHost, w: Wire, clock: Clock = Clock(), address: String = "AA"): WatchSession {
        host.allowed[77] = token
        val s = WatchSession(address, host, w::out, clock::now)
        s.onMessage(helloMsg(1, true, null))
        s.onMessage(proveMsg(2, w))
        assertTrue(s.trusted)
        return s
    }

    @Test fun pairing_newWatch_waits_thenGetsA128BitToken() {
        val host = FakeHost(); val w = Wire()
        val s = WatchSession("AA", host, w::out)
        s.onMessage(listOf(1, 105, 1, 100, 0, 0, 0))                         // a command before HELLO: ignored
        assertTrue(w.sent.isEmpty())
        s.onMessage(helloMsg(2, false, 4821))
        assertEquals(listOf(4821), host.asked)
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_WAIT), w.last().let { listOf(it[1], it[3]) })
        assertFalse(s.trusted)
        s.onMessage(helloMsg(3, false, 4821))                                // the watch repeats HELLO: no second prompt
        assertEquals(1, host.asked.size)
        assertFalse(s.send(Msg.STATE, 0))                                    // nothing but PAIR before Allow
        s.allow(token)
        assertTrue(s.trusted)
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_OK, token), w.last().let { listOf(it[1], it[3], it[4]) })
        assertEquals(1, host.trustedCount)
    }

    @Test fun knownWatch_isChallenged_andTrustedOnlyWithTheRightProof() {
        val host = FakeHost().apply { allowed[77] = token }; val w = Wire()
        val s = WatchSession("AA", host, w::out)
        s.onMessage(helloMsg(1, true, null))
        val pair = w.last()
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_PROVE), listOf(pair[1], pair[3]))
        assertEquals(2, (pair[4] as List<*>).size)                            // a 2-word nonce
        assertFalse(s.trusted)
        s.onMessage(listOf(1, Msg.MOB_MARK, 2, 0, null, null, null))         // commands wait for the proof
        assertTrue(host.commands.isEmpty())
        s.onMessage(proveMsg(3, w))
        assertTrue(s.trusted)
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_OK, null), w.last().let { listOf(it[1], it[3], it[4]) })   // no token this time
        assertEquals(1, host.trustedCount)
        // the 5-minute check HELLO on the same connection: challenged again, but no second full set
        s.onMessage(helloMsg(4, true, null))
        assertFalse(s.trusted)
        assertEquals(Msg.PAIR_PROVE, w.last()[3])
        assertTrue(pair[4] != w.last()[4])                                   // a fresh nonce
        s.onMessage(proveMsg(5, w))
        assertTrue(s.trusted)
        assertEquals(1, host.trustedCount)
    }

    @Test fun wrongProof_unknownWatch_orNoChallenge_meanForgetTheToken() {
        val host = FakeHost().apply { allowed[77] = token }; val w = Wire()
        val s = WatchSession("AA", host, w::out)
        s.onMessage(listOf(1, Msg.PROVE, 1, 5, 6))                           // PROVE without a challenge: ignored
        assertTrue(w.sent.isEmpty())
        s.onMessage(helloMsg(2, true, null))
        s.onMessage(proveMsg(3, w, tok = listOf(1, 2, 3, 4)))                // wrong token
        assertFalse(s.trusted); assertEquals(Msg.PAIR_UNKNOWN, w.last()[3])
        s.onMessage(listOf(1, Msg.PROVE, 4, 0, 0))                           // the nonce is used up: ignored
        assertEquals(Msg.PAIR_UNKNOWN, w.last()[3]); assertFalse(s.trusted)
        host.allowed.clear()                                                 // a watch with a token we don't know
        val s2 = WatchSession("BB", host, w::out)
        s2.onMessage(helloMsg(1, true, null))
        assertFalse(s2.trusted); assertEquals(Msg.PAIR_UNKNOWN, w.last()[3])
        assertEquals(0, host.trustedCount)
    }

    @Test fun duplicateCommand_isAckedAgain_butActsOnce_evenAfterReconnecting() {
        val host = FakeHost(); val w = Wire()
        val s = trustedSession(host, w)
        s.onMessage(listOf(1, Msg.MOB_MARK, 500, 1795000000, null, null, null))
        s.onMessage(listOf(1, Msg.MOB_MARK, 500, 1795000000, null, null, null))
        assertEquals(listOf(Msg.MOB_MARK), host.commands)
        val acks = w.sent.filter { it[1] == Msg.ACK }
        assertEquals(2, acks.size); assertTrue(acks.all { it[3] == 500 && it[4] == Msg.ACK_OK })
        assertEquals(1, host.seenSaves)                                      // saved, so an app restart can't act twice either
        // reconnect: a new session, the same watch resends the command with its old seq
        val again = trustedSession(host, w)
        again.onMessage(listOf(1, Msg.MOB_MARK, 500, 1795000000, null, null, null))
        assertEquals(1, host.commands.size)
        assertEquals(listOf(Msg.ACK, 500, Msg.ACK_OK), w.last().let { listOf(it[1], it[3], it[4]) })
    }

    @Test fun seenList_keepsTheLast64Commands() {
        val host = FakeHost(); val w = Wire()
        val s = trustedSession(host, w)
        for (q in 1000 until 1070) s.onMessage(listOf(1, Msg.SHOT, q, q, 1, listOf(0, 0), null, null))
        assertEquals(WatchSession.SEEN_MAX, host.seen.getValue(77).size)
        assertEquals(1006, host.seen.getValue(77).keys.first())
    }

    @Test fun anchorCommands_over60sOld_areRefusedWithAck4() {
        val host = FakeHost(); val w = Wire(); val clock = Clock()
        val s = trustedSession(host, w, clock)
        s.onMessage(listOf(1, Msg.ANCHOR_SET, 10, 100, 0, 0, clock.sec - 61))  // queued out of range: too late
        assertEquals(listOf(Msg.ACK, 10, Msg.ACK_TOO_OLD), w.last().let { listOf(it[1], it[3], it[4]) })
        assertTrue(host.commands.isEmpty())
        s.onMessage(listOf(1, Msg.ANCHOR_SET, 10, 100, 0, 0, clock.sec))       // a resend of it: refused again, not acted on
        assertEquals(Msg.ACK_TOO_OLD, w.last()[4]); assertTrue(host.commands.isEmpty())
        s.onMessage(listOf(1, Msg.ANCHOR_SILENCE, 11, clock.sec - 60))          // 60 s is still in time
        s.onMessage(listOf(1, Msg.ANCHOR_RESET, 12, clock.sec))
        assertEquals(listOf(Msg.ANCHOR_SILENCE, Msg.ANCHOR_RESET), host.commands)
        s.onMessage(listOf(1, Msg.ANCHOR_SILENCE, 13))                          // no tCmd: can't be shown fresh
        assertEquals(Msg.ACK_TOO_OLD, w.last()[4])
        s.onMessage(listOf(1, Msg.MOB_MARK, 14, clock.sec - 3600, null, null, null))   // MOB is never refused for age
        assertEquals(Msg.ACK_OK, w.last()[4])
    }

    @Test fun deny_quietsTheWatchForAMinute_andRevoke() {
        val host = FakeHost(); val w = Wire(); val clock = Clock()
        val s = WatchSession("AA", host, w::out, clock::now)
        s.onMessage(helloMsg(1, false, 1234))
        s.deny()
        assertEquals(Msg.PAIR_DENIED, w.last()[3]); assertFalse(s.trusted)
        val n = w.sent.size
        clock.ms += 30_000
        s.onMessage(helloMsg(2, false, 5678))                                // within a minute: ignored
        assertEquals(n, w.sent.size); assertEquals(1, host.asked.size)
        clock.ms += 31_000
        s.onMessage(helloMsg(3, false, 5678))                                // after it: asked again
        assertEquals(listOf(1234, 5678), host.asked)
        s.allow(token); s.revoke()
        assertEquals(Msg.PAIR_UNKNOWN, w.last()[3]); assertFalse(s.trusted)
    }

    @Test fun watchLabel_bluetoothName_thenTable_thenPartNumber() {
        assertEquals("Darren's watch", watchLabel("Darren's watch", "006-B4426-00", 0x1A2B))
        assertEquals("vívoactive 5", watchLabel(null, "006-B4426-00", 0x1A2B))
        assertEquals("006-B9999-00", watchLabel("  ", "006-B9999-00", 0x1A2B))      // a model newer than the table
        assertEquals("Garmin watch 1A2B", watchLabel(null, "", 0x1A2B))
    }

    // ------------------------------------------------------------------ late MOB from the watch (WatchMob)

    @Test fun mob_markedAndResetWhileUnlinked_isNotRaised() {
        // the 13:27 case: both tapped an hour earlier, delivered together after pairing
        val batch = listOf(listOf(1, Msg.MOB_MARK, 1, 1_795_368_349, null, null, null), listOf(1, Msg.MOB_RESET, 2, 1_795_368_349))
        assertEquals(setOf(1_795_368_349), WatchMob.clearedInBatch(batch))
        assertTrue(WatchMob.clearedInBatch(batch.take(1)).isEmpty())                 // a MARK alone is raised
        assertTrue(WatchMob.clearedInBatch(batch.reversed()).isEmpty())              // a RESET before its MARK clears nothing
    }

    @Test fun mob_resetMatchesTheWatchsMarkTime() {
        val markMs = 1_795_368_349_000L                                              // kept from the watch's tMark
        assertTrue(WatchMob.resetMatches(1_795_368_349, markMs))
        assertFalse(WatchMob.resetMatches(1_795_368_349 - 3700, markMs))             // an older MOB's late reset: kept
        assertTrue(WatchMob.resetMatches(null, markMs))
    }

    @Test fun mob_pin_recentUsesThePhone_lateUsesTheMark() {
        val now = 1_795_372_049_000L
        val phone = WatchMob.Fix(now - 1000, 42.84, -85.60)
        // tapped just now: the phone's fresh fix, as the phone's own MOB button
        assertEquals(WatchMob.Pin(42.84, -85.60, false, "phone GPS"), WatchMob.place(now, now - 5_000, 42.9, -85.7, phone, emptyList()))
        // an hour late with the watch's position: the watch's
        val w = WatchMob.place(now, now - 3_700_000, 42.9, -85.7, phone, emptyList())
        assertEquals(42.9, w.lat!!, 1e-9); assertFalse(w.approx)
        // an hour late, no watch position, but the phone's fixes around the mark: in between them
        val hist = listOf(WatchMob.Fix(now - 3_760_000, 42.0, -85.0), WatchMob.Fix(now - 3_640_000, 42.2, -85.2))
        val h = WatchMob.place(now, now - 3_700_000, null, null, phone, hist)
        assertEquals(42.1, h.lat!!, 1e-9); assertEquals(-85.1, h.lon!!, 1e-9); assertFalse(h.approx)
        // an hour late with nothing from the time of the mark: the phone's position now, flagged as not the mark
        val a = WatchMob.place(now, now - 3_700_000, null, null, phone, emptyList())
        assertEquals(42.84, a.lat!!, 1e-9); assertTrue(a.approx)
        // ...and with no fresh phone fix either: wait for one, still flagged
        val p = WatchMob.place(now, now - 3_700_000, null, null, null, emptyList())
        assertNull(p.lat); assertTrue(p.approx)
        // tapped just now with no phone fix and no watch position: the phone's next fix, as the phone's own MOB
        assertFalse(WatchMob.place(now, now - 5_000, null, null, null, emptyList()).approx)
    }

    @Test fun mob_phoneHistory_positionAtATime() {
        val q = ArrayDeque<WatchMob.Fix>()
        for (s in 0..600) WatchMob.remember(q, WatchMob.Fix(s * 1000L, 42.0 + s * 1e-4, -85.0))   // 1 Hz for 10 minutes
        assertEquals(41, q.size)                                                         // one per 15 s
        assertEquals(42.0 + 100 * 1e-4, WatchMob.positionAt(q.toList(), 100_000)!!.lat, 1e-9)
        assertNull(WatchMob.positionAt(q.toList(), 600_000 + 3 * 60_000))                // 3 min after the last fix: unknown
        WatchMob.remember(q, WatchMob.Fix(601_000 + WatchMob.HISTORY_MS, 43.0, -85.0))  // 3 hours on: the old ones go
        assertEquals(1, q.size)
    }
}
