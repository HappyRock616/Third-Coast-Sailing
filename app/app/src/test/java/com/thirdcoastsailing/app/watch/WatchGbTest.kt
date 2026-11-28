package com.thirdcoastsailing.app.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.Socket

/**
 * Garmin watch link through Gadgetbridge (PROTOCOL.md section 9): request checks, replies, pushes and PULL, pairing
 * over requests, the 5-minute timeout, and the little HTTP server. The auth vector is shared with the watch project
 * (reference/wire.test.js): change it only together.
 */
@Suppress("UNCHECKED_CAST")
class WatchGbTest {

    // ------------------------------------------------------------------ shared vector, JSON, sizes

    @Test fun requestAuth_matchesTheSharedVector() {
        val a = WatchAuth.auth(listOf(0x01020304, -2, 0x7fffffff, 12345), listOf(0x11223344, -559038737), 987654321, 4242)
        assertEquals(listOf(-1417096384, -436526076), a)
    }

    @Test fun json_parsesAndWritesWhatTheWatchSends() {
        val body = """{"w":77,"a":[-1417096384,436526076],"m":[[1,101,7,1,"006-B4426-00",19,1795000000,-123456789,false,4821]],"c":null}"""
        val v = WatchJson.parse(body) as Map<*, *>
        assertEquals(77, v["w"])
        assertEquals(listOf(-1417096384, 436526076), v["a"])
        assertEquals(listOf(1, 101, 7, 1, "006-B4426-00", 19, 1795000000, -123456789, false, 4821), (v["m"] as List<*>)[0])
        assertTrue(v.containsKey("c")); assertNull(v["c"])
        assertEquals(body, WatchJson.write(v))
        assertEquals(4_000_000_000L, WatchJson.parse("4000000000"))                   // too big for an Int
        assertEquals(1.5, WatchJson.parse(" 1.5 "))
        assertEquals("a\"b\\c\nÞ", WatchJson.parse(""""a\"b\\c\nÞ""""))
        assertEquals(""""a\"b\\c\n"""", WatchJson.write("a\"b\\c\n"))
        assertEquals("[2,null]", WatchJson.write(listOf(1.6, Double.NaN)))            // no floats on the wire
        assertEquals(emptyMap<String, Any?>(), WatchJson.parse("{ }"))
        for (bad in listOf("", "{", "[1,]", "{\"w\" 1}", "tru", "[1] x", "\"open"))
            assertTrue(bad, runCatching { WatchJson.parse(bad) }.isFailure)
    }

    @Test fun garminSize_countsFiveBytesANumber() {
        assertEquals(16 + 5 + 10, WatchJson.garminSize(listOf(1, 2)))
        assertEquals(16 + 5 + 5 + 1 + 4, WatchJson.garminSize(mapOf("m" to null)))     // the key: 5 + its table entry (3 + 1)
        // a STATE push fits in 240 bytes; a full polar table doesn't
        val state = listOf(1, Msg.STATE, 9, 1_795_000_000, 0, -60, 1, true, false, true, false)
        assertTrue(WatchJson.garminSize(mapOf("m" to listOf(state), "a" to listOf(1, 2))) <= WatchGb.PUSH_MAX)
        val polar = listOf(1, Msg.POLAR, 9, List(8) { 60 + it * 20 }, List(10) { it * 200 }, List(10) { List(8) { 65 } })
        assertTrue(WatchJson.garminSize(mapOf("m" to listOf(polar), "a" to listOf(1, 2))) > WatchGb.PUSH_MAX)
    }

    // ------------------------------------------------------------------ the transport with a real session

    private class Clock(var ms: Long = 1_795_000_000_000L) { fun now() = ms }

    /** WatchLink in miniature: sessions, the token store and the Intent pushes. */
    private class Harness {
        val token = listOf(5, -6, 7, -8)                                         // the same as the test's own
        val clock = Clock()
        val pushes = mutableListOf<Map<*, *>>()
        val tokens = mutableMapOf<Int, List<Int>>()
        val asked = mutableListOf<Int>()
        val commands = mutableListOf<Int>()
        var trustedCount = 0
        /** The watch's Bluetooth address is known (the setup screen's "Your watch"), so Gadgetbridge takes pushes. */
        var pushOk = true
        val sessions = HashMap<String, WatchSession>()
        lateinit var gb: WatchGb

        val watchHost = object : WatchHost {
            override fun tokenFor(watchId: Int) = tokens[watchId]
            override fun askUser(session: WatchSession, watchId: Int, code: Int) { asked += code }
            override fun onTrusted(session: WatchSession) { trustedCount++; session.send(Msg.STATE, 1_795_000_000, 0, -60, 1, true, false, true, false) }
            override fun onPage(session: WatchSession, page: Int) {}
            override fun onCommand(session: WatchSession, type: Int, fields: List<Any?>): Int { commands += type; return Msg.ACK_OK }
            override fun onBye(session: WatchSession) { gb.close(session.address) }
        }

        val gbHost = object : WatchGb.Host {
            override fun open(address: String) {
                sessions[address] = WatchSession(address, watchHost, { gb.send(address, it) }, clock::now, startSeq = 1000, fullSetOnEveryProof = true)
            }
            override fun deliver(address: String, msg: List<Any?>) { sessions[address]?.onMessage(msg) }
            override fun close(address: String) { sessions.remove(address) }
            override fun keys(address: String): WatchGb.Keys? {
                val s = sessions[address]?.takeIf { it.trusted } ?: return null
                val n = s.nonce ?: return null
                val id = s.hello?.watchId ?: return null
                return tokens[id]?.let { WatchGb.Keys(it, n, id) }
            }
            override fun lite(address: String) = false
            override fun pull(address: String) { sessions[address]?.send(Msg.PULL) }
            override fun push(payload: String) { pushes += WatchJson.parse(payload) as Map<*, *> }
            override fun canPush(address: String) = pushOk
            override fun pushLost(address: String) { lost++ }
        }
        /** Times TCS found that pushes don't reach the watch. */
        var lost = 0

        init { gb = WatchGb(gbHost, clock::now) }

        val session get() = sessions.getValue(WatchGb.address(77))
        fun request(m: List<List<Any?>>, a: List<Int>? = null, c: Int? = null): WatchGb.Reply =
            gb.handle(WatchJson.write(mapOf("w" to 77, "a" to a, "m" to m, "c" to c)))
        /** A request checked the way the watch does it (PROTOCOL.md 9.3). */
        fun signed(m: List<List<Any?>>, c: Int = 0): WatchGb.Reply {
            val n = if (m.isEmpty()) c else m[0][2] as Int
            return request(m, WatchAuth.auth(token, session.nonce!!, 77, n), if (m.isEmpty()) c else null)
        }
    }

    private val token = listOf(5, -6, 7, -8)
    private fun hello(seq: Int, hasToken: Boolean, code: Int?) = listOf(1, Msg.HELLO, seq, 1, "006-B4426-00", 19, 0, 77, hasToken, code)
    private fun msgs(r: WatchGb.Reply): List<List<Any?>> = (WatchJson.parse(r.body) as Map<*, *>)["m"] as List<List<Any?>>
    private fun more(r: WatchGb.Reply): Boolean = (WatchJson.parse(r.body) as Map<*, *>)["more"] as Boolean
    /** The reply's "p": can TCS push to this watch (PROTOCOL.md 9.6). */
    private fun push(r: WatchGb.Reply): Boolean? = (WatchJson.parse(r.body) as Map<*, *>)["p"] as? Boolean

    /** Pair watch 77 over requests and prove it, as the watch app does; returns the harness, trusted. */
    private fun paired(): Harness {
        val h = Harness()
        h.request(listOf(hello(1, false, 4821)))
        h.tokens[77] = token
        h.session.allow(token)
        h.request(listOf(hello(2, true, null)))
        val nonce = h.session.nonce!!
        h.request(listOf(listOf(1, Msg.PROVE, 3) + WatchAuth.proof(token, nonce, 77)))
        assertTrue(h.session.trusted)
        h.pushes.clear()
        return h
    }

    @Test fun firstPairing_overRequests_tokenOnlyInAReply() {
        val h = Harness()
        val r1 = h.request(listOf(hello(1, false, 4821)))
        assertEquals(200, r1.status)
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_WAIT), msgs(r1)[0].let { listOf(it[1], it[3]) })
        assertEquals(listOf(4821), h.asked)
        assertEquals(403, h.request(emptyList(), listOf(1, 2), 1).status)        // a poll before pairing: refused
        // the user taps Allow: the answer waits for the watch's next request (never a push)
        h.tokens[77] = token
        h.session.allow(token)
        assertTrue(h.pushes.isEmpty())
        // the watch hasn't seen it yet and says HELLO again: it gets the token, and nobody is asked twice
        val r2 = h.request(listOf(hello(2, false, 4821)))
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_OK, token), msgs(r2)[0].let { listOf(it[1], it[3], it[4]) })
        assertEquals(1, h.asked.size)
        // with the token it says HELLO again, is challenged, proves it, and gets PAIR 0 and the full set
        val r3 = h.request(listOf(hello(3, true, null)))
        assertEquals(Msg.PAIR_PROVE, msgs(r3)[0][3])
        val nonce = msgs(r3)[0][4] as List<Int>
        val r4 = h.request(listOf(listOf(1, Msg.PROVE, 4) + WatchAuth.proof(token, nonce, 77)))
        assertEquals(listOf(Msg.PAIR, Msg.PAIR_OK, null), msgs(r4)[0].let { listOf(it[1], it[3], it[4]) })
        assertTrue(msgs(r4).any { it[1] == Msg.STATE })
        assertTrue(h.pushes.isEmpty())
    }

    @Test fun everyOtherRequest_needsTheCheck() {
        val h = paired()
        assertEquals(200, h.signed(emptyList(), c = 1).status)                     // a poll with its counter
        assertEquals(403, h.request(emptyList(), listOf(1, 2), 2).status)          // wrong check
        assertEquals(403, h.request(emptyList(), null, 3).status)                  // none
        val nonce = h.session.nonce!!
        assertEquals(403, h.request(emptyList(), WatchAuth.auth(token, nonce, 77, 4), 5).status)   // counter doesn't match
        // a command: acted on once, ACKed in the reply
        val r = h.signed(listOf(listOf(1, Msg.MOB_MARK, 50, 0, null, null, null)))
        assertEquals(listOf(Msg.MOB_MARK), h.commands)
        assertTrue(msgs(r).any { it[1] == Msg.ACK && it[3] == 50 && it[4] == Msg.ACK_OK })
        // another app replaying the same request: ACKed again, not acted on
        h.signed(listOf(listOf(1, Msg.MOB_MARK, 50, 0, null, null, null)))
        assertEquals(1, h.commands.size)
        // a new HELLO starts over: the old nonce no longer works
        h.request(listOf(hello(60, true, null)))
        assertEquals(403, h.request(emptyList(), WatchAuth.auth(token, nonce, 77, 9), 9).status)
    }

    @Test fun noWatchAddress_nothingIsPushed_theWatchGetsItWhenItAsks() {
        val h = paired()
        h.pushOk = false                                              // "Your watch" not picked yet
        val s = h.session
        s.send(Msg.STATE, 1_795_000_100, 0, -60, 1, true, true, true, false)
        val table = listOf(List(8) { 60 + it * 20 }, List(10) { it * 200 }, List(10) { List(8) { 65 } })
        s.send(Msg.POLAR, *table.toTypedArray())
        assertTrue(h.pushes.isEmpty())                                // no push and no PULL
        assertEquals(2, h.gb.queued(WatchGb.address(77)))
        val r = h.signed(emptyList(), c = 1)
        assertEquals(listOf(Msg.STATE, Msg.POLAR), msgs(r).map { it[1] })
        assertEquals(false, push(r))                                  // the reply tells the watch to poll
        h.clock.ms += 60_000; h.gb.tick()
        assertTrue(h.pushes.isEmpty())                                // and no test PULL either
        // picked: small updates are pushed again
        h.pushOk = true
        s.send(Msg.DEPTH, 12)
        assertEquals(1, h.pushes.size)
        assertEquals(true, push(h.signed(emptyList(), c = 2)))
    }

    @Test fun garminConnectOnly_everythingInReplies() {
        val h = Harness()
        h.pushOk = false                                              // Garmin Connect, no Gadgetbridge
        assertEquals(false, push(h.request(listOf(hello(1, false, 4821)))))   // "p" from the very first reply
        h.tokens[77] = token
        h.session.allow(token)
        h.request(listOf(hello(2, true, null)))
        val r = h.request(listOf(listOf(1, Msg.PROVE, 3) + WatchAuth.proof(token, h.session.nonce!!, 77)))
        assertTrue(msgs(r).any { it[1] == Msg.STATE })                // the full set comes in the reply
        h.session.send(Msg.WX, 2250, 143, null, 30, null, 55, false, 0)
        assertTrue(h.pushes.isEmpty())
        assertEquals(listOf(Msg.WX), msgs(h.signed(emptyList(), c = 5)).map { it[1] })   // the next 5-s poll gets it
    }

    @Test fun pushesThatDontArrive_areNoticed_andEverythingGoesInReplies() {
        val h = paired()                                              // Gadgetbridge installed, watch picked...
        h.clock.ms += WatchGb.PROBE_AFTER_MS; h.gb.tick()             // ...so a test PULL goes 3 s after pairing
        assertEquals(Msg.PULL, ((h.pushes.single()["m"] as List<*>)[0] as List<*>)[1])
        h.clock.ms += WatchGb.PULL_WAIT_MS - 1000; h.gb.tick()
        assertEquals(0, h.lost)
        h.clock.ms += 2000; h.gb.tick()                               // ...but no request came: pushes don't reach it
        assertEquals(1, h.lost)                                       // (WatchLink then sends everything again)
        h.session.send(Msg.DEPTH, 12)
        assertEquals(1, h.pushes.size)                                // nothing more is pushed
        val r = h.signed(emptyList(), c = 1)                          // the watch's 2-minute keep-alive
        assertEquals(false, push(r))                                  // is told to poll, and gets the depth
        assertEquals(listOf(Msg.DEPTH), msgs(r).map { it[1] })
        // the watch app restarts (HELLO): pushes are tried again, with a new test PULL once it is trusted
        h.request(listOf(hello(80, true, null)))
        h.request(listOf(listOf(1, Msg.PROVE, 81) + WatchAuth.proof(token, h.session.nonce!!, 77)))
        h.clock.ms += WatchGb.PROBE_AFTER_MS; h.gb.tick()
        assertEquals(2, h.pushes.size)
        assertEquals(true, push(h.signed(emptyList(), c = 2)))        // the PULL brought a request: all well
        h.clock.ms += WatchGb.PULL_WAIT_MS * 2; h.gb.tick()
        assertEquals(1, h.lost)
    }

    @Test fun garminWatchNames() {
        for (n in listOf("vívoactive 5", "Forerunner 265", "fēnix 7 Pro", "FENIX 8", "Venu 3", "Instinct 2X Solar", "epix Pro",
            "D2 Mach 1", "MARQ Captain", "Approach S70", "Lily 2", "vívomove Trend", "Garmin Swim 2"))
            assertTrue(n, GbSetup.looksGarmin(n))
        for (n in listOf("Pixel Buds Pro", "JBL Flip 6", "Toyota RAV4", "Galaxy Watch6", "", null, "Darren's watch"))
            assertFalse(n.toString(), GbSetup.looksGarmin(n))
    }

    @Test fun smallUpdatesArePushedWithACheck_bigOnesWaitForAPull() {
        val h = paired()
        val s = h.session
        val nonce = s.nonce!!
        s.send(Msg.STATE, 1_795_000_100, 0, -60, 1, true, true, true, false)
        assertEquals(1, h.pushes.size)
        val p = h.pushes[0]
        val msg = (p["m"] as List<*>)[0] as List<Any?>
        assertEquals(Msg.STATE, msg[1])
        assertEquals(WatchAuth.auth(token, nonce, 77, msg[2] as Int), p["a"])
        // a polar table is too big to push: queued, and a PULL asks the watch to come and get it
        val table = listOf(List(8) { 60 + it * 20 }, List(10) { it * 200 }, List(10) { List(8) { 65 } })
        s.send(Msg.POLAR, *table.toTypedArray())
        assertEquals(Msg.PULL, ((h.pushes.last()["m"] as List<*>)[0] as List<*>)[1])
        assertEquals(1, h.gb.queued(WatchGb.address(77)))
        // something small after it waits behind it (order kept), with no second PULL
        val n = h.pushes.size
        s.send(Msg.DEPTH, 12)
        assertEquals(n, h.pushes.size)
        assertEquals(2, h.gb.queued(WatchGb.address(77)))
        // the watch polls: it gets both, oldest first
        val r = h.signed(emptyList(), c = 1)
        assertEquals(listOf(Msg.POLAR, Msg.DEPTH), msgs(r).map { it[1] })
        assertFalse(more(r))
        assertEquals(0, h.gb.queued(WatchGb.address(77)))
    }

    @Test fun bigReplies_areSplit_withMore() {
        val h = paired()
        // nothing can be pushed while a PULL is out, so the anchor trace chunks queue up
        val chunk = listOf(0, 4, 1_795_000_000, 120, List(120) { 30000 + it })
        repeat(12) { h.session.send(Msg.ANCHOR_TRACE, *chunk.toTypedArray()) }
        val r1 = h.signed(emptyList(), c = 1)
        assertTrue(r1.body.length <= WatchGb.REPLY_MAX)
        assertTrue(more(r1))
        val r2 = h.signed(emptyList(), c = 2)
        assertEquals(12, msgs(r1).size + msgs(r2).size)
        assertFalse(more(r2))
    }

    @Test fun latestWins_replacesAnOlderQueuedCopy() {
        val h = paired()
        val table = listOf(List(8) { 60 }, List(10) { 0 }, List(10) { List(8) { 65 } })
        h.session.send(Msg.POLAR, *table.toTypedArray())                         // queues, PULL out
        h.session.send(Msg.WX, 2250, 143, null, 30, null, 55, false, 0)
        h.session.send(Msg.WX, 2260, 150, null, 30, null, 55, false, 0)
        val r = h.signed(emptyList(), c = 1)
        assertEquals(listOf(Msg.POLAR, Msg.WX), msgs(r).map { it[1] })
        assertEquals(2260, msgs(r)[1][3])
    }

    @Test fun watchAppClosed_afterFiveQuietMinutes_orBye() {
        val h = paired()
        h.clock.ms += WatchGb.CLOSED_MS - 1000
        h.gb.tick()
        assertTrue(h.sessions.isNotEmpty())
        h.clock.ms += 2000
        h.gb.tick()
        assertTrue(h.sessions.isEmpty())
        assertEquals(403, h.request(emptyList(), listOf(1, 2), 1).status)          // it must say HELLO again
        val h2 = paired()
        h2.signed(listOf(listOf(1, Msg.BYE, 70)))
        assertTrue(h2.sessions.isEmpty())
    }

    @Test fun badRequests() {
        val h = Harness()
        assertEquals(400, h.gb.handle("not json").status)
        assertEquals(400, h.gb.handle("""{"m":[]}""").status)                       // no watch id
        assertEquals(400, h.gb.handle("""{"w":77,"m":[5]}""").status)               // a message that isn't an array
        assertEquals(413, h.request(List(21) { hello(it, false, 1) }).status)
        assertEquals(413, h.gb.handle(" ".repeat(WatchGb.MAX_BODY + 1)).status)
    }

    // ------------------------------------------------------------------ HTTP

    @Test fun http_readsContentLengthAndChunkedBodies() {
        val body = """{"w":77,"m":[]}"""
        val r = WatchServer.read(ByteArrayInputStream(("POST /tcs HTTP/1.1\r\nHost: 127.0.0.1:52741\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${body.length}\r\n\r\n$body").toByteArray()))!!
        assertEquals(listOf("POST", "/tcs", body), listOf(r.method, r.path, r.body))
        val c = WatchServer.read(ByteArrayInputStream(("POST /tcs HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "5\r\n{\"w\":\r\nA;x=1\r\n77,\"m\":[]}\r\n0\r\n\r\n").toByteArray()))!!
        assertEquals(body, c.body)
        assertTrue(runCatching { WatchServer.read(ByteArrayInputStream("POST /tcs HTTP/1.1\r\nContent-Length: 5000\r\n\r\n".toByteArray())) }
            .exceptionOrNull() is WatchServer.TooBig)
        assertNull(WatchServer.read(ByteArrayInputStream("POST /tcs HTTP/1.1\r\nContent-Length: 10\r\n\r\nshort".toByteArray())))
        val out = String(WatchServer.response(WatchGb.Reply(200, """{"m":[],"more":false}""")))
        assertTrue(out.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(out.contains("Content-Type: application/json\r\n") && out.contains("Content-Length: 21\r\n"))
        assertTrue(out.endsWith("\r\n\r\n{\"m\":[],\"more\":false}"))
    }

    @Test fun server_answersOnLocalhostOnly() {
        val server = WatchServer { body -> WatchGb.Reply(200, """{"echo":${body.length}}""") }
        assertTrue(server.start())
        try {
            assertTrue(server.port == WatchGb.PORT || server.port == WatchGb.PORT_FALLBACK)
            fun call(req: String): String = Socket("127.0.0.1", server.port).use { s ->
                s.getOutputStream().write(req.toByteArray()); s.getOutputStream().flush()
                s.getInputStream().readBytes().toString(Charsets.UTF_8)
            }
            val ok = call("POST /tcs HTTP/1.1\r\nContent-Length: 2\r\n\r\n{}")
            assertTrue(ok, ok.startsWith("HTTP/1.1 200") && ok.endsWith("{\"echo\":2}"))
            assertTrue(call("GET /tcs HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 405"))
            assertTrue(call("POST /other HTTP/1.1\r\nContent-Length: 0\r\n\r\n").startsWith("HTTP/1.1 404"))
            assertTrue(call("POST /tcs HTTP/1.1\r\nContent-Length: 9999\r\n\r\n").startsWith("HTTP/1.1 413"))
        } finally { server.stop() }
        assertFalse(server.running)
    }
}
