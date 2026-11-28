package com.thirdcoastsailing.app.watch

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/*
 * Garmin watch link: message types and one watch connection's rules (PROTOCOL.md v0.3, sections 1-3 and 8.4), free
 * of Android so they can be unit tested. How messages travel is WatchGb + WatchServer (through Gadgetbridge, section 9)
 * or WatchPeripheral (direct Bluetooth, section 8, off for now); what to send and what the commands do is WatchLink.
 */

/** Message type numbers and field codes (PROTOCOL.md). */
object Msg {
    const val VER = 1
    // phone -> watch
    const val STATE = 1; const val WX = 2; const val POLAR = 3; const val POLAR_CURVE = 4; const val DEPTH = 5
    const val ROUTE = 6; const val ROUTE_NEXT = 7; const val ANCHOR = 8; const val ANCHOR_TRACE = 9
    const val ANCHOR_FIX = 10; const val MOB = 11; const val TWILIGHT = 12; const val ACK = 13
    const val SHOTS_DELETED = 14; const val PAIR = 15
    /** Gadgetbridge link only (PROTOCOL.md 9.1): "something is waiting, make a request now". No fields. */
    const val PULL = 16
    // watch -> phone
    const val HELLO = 101; const val PAGE = 102; const val MOB_MARK = 103; const val MOB_RESET = 104
    const val ANCHOR_SET = 105; const val ANCHOR_RADIUS = 106; const val ANCHOR_RESET = 107
    const val ANCHOR_SILENCE = 108; const val NEXT_MARK = 109; const val SHOT = 110; const val SHOT_DELETE = 111
    const val SESSION_CLEAR = 112; const val BYE = 113; const val PROVE = 114
    /** Watch messages that are resent until ACKed. */
    val RELIABLE = setOf(MOB_MARK, MOB_RESET, ANCHOR_SET, ANCHOR_RADIUS, ANCHOR_RESET, ANCHOR_SILENCE, NEXT_MARK,
        SHOT, SHOT_DELETE, SESSION_CLEAR)
    /**
     * Commands that carry tCmd (seconds UTC, when the user pressed), with its field index after [ver, type, seq]. The
     * phone refuses them when tCmd is over 60 s old, so a command queued out of range can't act late.
     */
    val TIMED = mapOf(ANCHOR_SET to 3, ANCHOR_RESET to 0, ANCHOR_SILENCE to 0)

    // PAIR results
    const val PAIR_OK = 0; const val PAIR_DENIED = 1; const val PAIR_WAIT = 2; const val PAIR_UNKNOWN = 3
    const val PAIR_PROVE = 4
    // ACK results
    const val ACK_OK = 0; const val ACK_NO_FIX = 1; const val ACK_NOT_NOW = 2; const val ACK_UNKNOWN = 3
    const val ACK_TOO_OLD = 4
    // watch pages (PAGE)
    const val PAGE_GAUGE = 0; const val PAGE_MARK = 1; const val PAGE_ANCHOR = 2; const val PAGE_CONDITIONS = 3
    const val PAGE_SIGHT = 4; const val PAGE_MOB = 5; const val PAGE_SET_ANCHOR = 6
    // HELLO capability bits
    const val CAP_COMPASS = 1; const val CAP_TOUCH = 2; const val CAP_MONO = 4; const val CAP_LITE = 8; const val CAP_VIBRATE = 16
}

/**
 * Pairing secrets (PROTOCOL.md 8.4). The token (4 int32 words, 128 bits) goes to the watch once, when it is allowed.
 * After that the watch proves it has it: the phone sends a fresh nonce (2 words) and the watch answers with the first
 * 8 bytes of HMAC-SHA256(key = token, message = nonce + watchId), every word little-endian, as two int32.
 * On the Gadgetbridge link every request and push also carries [auth] (PROTOCOL.md 9.3).
 * Shared test vectors: reference/wire.test.js in the watch project.
 */
object WatchAuth {
    private val random = SecureRandom()

    /** `n` random int32 words: 4 for a token, 2 for a nonce. */
    fun words(n: Int): List<Int> = List(n) { random.nextInt() }

    /** The proof the watch must send for this nonce. */
    fun proof(token: List<Int>, nonce: List<Int>, watchId: Int): List<Int> = hmac8(token, nonce + watchId)

    /**
     * A Gadgetbridge request's or push's check: HMAC over nonce + watchId + `n`, where `n` is the seq of the request's
     * first message (or its poll counter "c"), or the pushed message's seq.
     */
    fun auth(token: List<Int>, nonce: List<Int>, watchId: Int, n: Int): List<Int> = hmac8(token, nonce + watchId + n)

    private fun hmac8(token: List<Int>, msg: List<Int>): List<Int> {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(le(token), "HmacSHA256"))
        val h = mac.doFinal(le(msg))
        return listOf(word(h, 0), word(h, 4))
    }

    /** Compare two proofs without leaking how much of them matched. */
    fun matches(a: List<Int>, b: List<Int>): Boolean = a.size == b.size && MessageDigest.isEqual(le(a), le(b))

    private fun le(w: List<Int>) = ByteArray(w.size * 4) { i -> (w[i / 4] ushr (8 * (i % 4))).toByte() }
    private fun word(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
        ((b[o + 2].toInt() and 0xFF) shl 16) or (b[o + 3].toInt() shl 24)
}

/** What a session needs from the app: trust decisions, commands, and the data to send once allowed. */
interface WatchHost {
    /** The token this watch was given when it was allowed (4 words), or null when it isn't allowed. */
    fun tokenFor(watchId: Int): List<Int>?
    /** A new watch asks to be allowed, showing `code`. Answer later with [WatchSession.allow] or [WatchSession.deny]. */
    fun askUser(session: WatchSession, watchId: Int, code: Int)
    /** The watch is allowed on this connection for the first time: send it the full set now. */
    fun onTrusted(session: WatchSession)
    /** The watch moved to another page. */
    fun onPage(session: WatchSession, page: Int)
    /** A reliable command from the watch (fields after [ver, type, seq]); returns the ACK result. */
    fun onCommand(session: WatchSession, type: Int, fields: List<Any?>): Int
    /** The watch said goodbye (its app is closing). */
    fun onBye(session: WatchSession)
    /**
     * The reliable commands already handled from this watch: seq -> the ACK result given. Kept across connections and
     * app restarts: the watch resends an unACKed command with its old seq, and a lost ACK must not make it act twice.
     */
    fun seenFor(watchId: Int): LinkedHashMap<Int, Int> = LinkedHashMap()
    /** [seenFor]'s list for this watch changed: save it. */
    fun seenChanged(watchId: Int) {}
}

/** Details the watch gave in its HELLO. The token itself never travels after pairing, only whether it has one. */
data class WatchHello(val appVersion: Int, val deviceId: String, val caps: Int, val watchTime: Int, val watchId: Int,
                      val hasToken: Boolean, val pairCode: Int?) {
    val lite get() = caps and Msg.CAP_LITE != 0
}

/**
 * One watch connection: sequence numbers, duplicates, trust and the watch's current page. Call from one thread only.
 * `out` puts one message (the full array) on the link; `now` is the clock (ms since 1970).
 *
 * Trust is renewed on every HELLO: a known watch gets PAIR 4 with a fresh nonce and is trusted again only when its
 * PROVE matches; a new watch waits for the user's Allow. Until then only HELLO and PROVE are accepted, and only PAIR
 * is sent.
 *
 * `startSeq`: the first seq is the one after it. `fullSetOnEveryProof`: [WatchHost.onTrusted] after every matching
 * PROVE, not just the first. The Gadgetbridge link has no connection to say the watch app restarted, so it uses both:
 * a random start, so a phone seq is not mistaken for one the watch has already seen, and the full set on each HELLO.
 */
class WatchSession(val address: String, private val host: WatchHost, private val out: (List<Any?>) -> Unit,
                   private val now: () -> Long = System::currentTimeMillis, startSeq: Int = 0,
                   private val fullSetOnEveryProof: Boolean = false) {
    companion object {
        /** Reliable commands remembered per watch. */
        const val SEEN_MAX = 64
        /** A timed command (see [Msg.TIMED]) older than this is refused with ACK 4. */
        const val CMD_MAX_AGE_S = 60
        /** After "Don't allow", HELLOs asking to pair are ignored this long, so nobody can flood the phone with prompts. */
        const val DENY_QUIET_MS = 60_000L
    }

    var hello: WatchHello? = null
        private set
    /** The phone trusts this watch on this connection (PAIR 0 sent since the latest HELLO). */
    var trusted = false
        private set
    /** The watch's page (Msg.PAGE_*), -1 until it says. */
    var page = -1
        private set
    /** When anything last arrived from the watch (ms). */
    var lastRxMs = 0L
        private set
    /** Waiting for the user to tap Allow / Don't allow for this code. */
    var pendingCode: Int? = null
        private set
    /** The nonce of the latest PAIR 4 (2 words), or null. It lasts until the next HELLO. */
    var nonce: List<Int>? = null
        private set

    private var seq = Math.floorMod(startSeq, 65536)
    private var everTrusted = false
    private var deniedUntilMs = 0L
    /** The token given at Allow on this session, until the watch shows it has it (a HELLO with hasToken). */
    private var givenToken: Pair<Int, List<Int>>? = null
    private var seen = LinkedHashMap<Int, Int>()

    /** Send one message with the next seq. Nothing but PAIR goes out before the watch is trusted. */
    fun send(type: Int, vararg fields: Any?): Boolean {
        if (!trusted && type != Msg.PAIR) return false
        seq = (seq + 1) % 65536
        out(listOf(Msg.VER, type, seq) + fields.toList())
        return true
    }

    /** One decoded message from the watch. */
    fun onMessage(m: Any?) {
        val a = m as? List<*> ?: return
        if (a.size < 3) return
        val type = a[1] as? Int ?: return
        val s = a[2] as? Int ?: return
        val nowMs = now()
        lastRxMs = nowMs
        val f = a.drop(3)
        when (type) {
            Msg.HELLO -> { onHello(f, nowMs); return }
            Msg.PROVE -> { onProve(f); return }
        }
        if (!trusted) return                                   // only HELLO and PROVE count until the watch is trusted
        when (type) {
            Msg.PAGE -> (f.getOrNull(0) as? Int)?.let { page = it; host.onPage(this, it) }
            Msg.BYE -> host.onBye(this)
            in Msg.RELIABLE -> {
                seen[s]?.let { send(Msg.ACK, s, it); return }  // a resend: answer again, act only once
                val tIndex = Msg.TIMED[type]
                val r = if (tIndex != null && tooOld(f.getOrNull(tIndex), nowMs)) Msg.ACK_TOO_OLD
                        else runCatching { host.onCommand(this, type, f) }.getOrDefault(Msg.ACK_NOT_NOW)
                remember(s, r)
                send(Msg.ACK, s, r)
            }
            // any other type: ignored (a newer watch app)
        }
    }

    /** tCmd over [CMD_MAX_AGE_S] old, or missing (it can't be shown to be fresh, so it can't act). */
    private fun tooOld(tCmd: Any?, nowMs: Long): Boolean {
        val t = tCmd as? Int ?: return true
        return nowMs / 1000 - t > CMD_MAX_AGE_S
    }

    private fun remember(s: Int, result: Int) {
        seen[s] = result
        while (seen.size > SEEN_MAX) seen.remove(seen.keys.first())
        hello?.let { host.seenChanged(it.watchId) }
    }

    /** HELLO: a watch with a token is challenged (PAIR 4); one without asks the user (PAIR 2). */
    private fun onHello(f: List<Any?>, nowMs: Long) {
        val h = WatchHello(
            appVersion = f.getOrNull(0) as? Int ?: 0, deviceId = f.getOrNull(1) as? String ?: "",
            caps = f.getOrNull(2) as? Int ?: 0, watchTime = f.getOrNull(3) as? Int ?: 0,
            watchId = f.getOrNull(4) as? Int ?: return, hasToken = f.getOrNull(5) == true, pairCode = f.getOrNull(6) as? Int)
        hello = h
        seen = host.seenFor(h.watchId)
        trusted = false
        nonce = null
        val given = givenToken
        if (!h.hasToken && given != null && given.first == h.watchId) {
            // allowed on this session, but the PAIR 0 with the token hasn't reached the watch yet (on the Gadgetbridge
            // link it waits for the watch's next request, which may be another HELLO): give it again
            trusted = true
            send(Msg.PAIR, Msg.PAIR_OK, given.second)
            return
        }
        if (h.hasToken) givenToken = null
        if (h.hasToken) {
            if (host.tokenFor(h.watchId) == null) { send(Msg.PAIR, Msg.PAIR_UNKNOWN, null); return }   // forget it, show a new code
            val n = WatchAuth.words(2)
            nonce = n
            send(Msg.PAIR, Msg.PAIR_PROVE, n)
            return
        }
        if (nowMs < deniedUntilMs) return                      // refused a moment ago: not asked again yet
        val code = h.pairCode ?: 0
        send(Msg.PAIR, Msg.PAIR_WAIT, null)
        if (pendingCode != code) { pendingCode = code; host.askUser(this, h.watchId, code) }
    }

    /** PROVE: the answer to PAIR 4. A match trusts the watch (PAIR 0); anything else is PAIR 3 (forget the token). */
    private fun onProve(f: List<Any?>) {
        val h = hello ?: return
        val n = nonce ?: return                                // no challenge outstanding
        val token = host.tokenFor(h.watchId)
        val p0 = f.getOrNull(0) as? Int
        val p1 = f.getOrNull(1) as? Int
        if (token == null || p0 == null || p1 == null || !WatchAuth.matches(WatchAuth.proof(token, n, h.watchId), listOf(p0, p1))) {
            trusted = false; nonce = null
            send(Msg.PAIR, Msg.PAIR_UNKNOWN, null)
            return
        }
        trusted = true; pendingCode = null
        send(Msg.PAIR, Msg.PAIR_OK, null)
        if (!everTrusted || fullSetOnEveryProof) { everTrusted = true; host.onTrusted(this) }
    }

    /** The user tapped Allow: give the watch its token (4 words). It goes over the air only this once. */
    fun allow(token: List<Int>) {
        val h = hello ?: return
        pendingCode = null
        givenToken = h.watchId to token
        trusted = true
        send(Msg.PAIR, Msg.PAIR_OK, token)
        if (!everTrusted) { everTrusted = true; host.onTrusted(this) }
    }

    /** The user tapped Don't allow. Further HELLOs from this connection are ignored for a minute. */
    fun deny() {
        pendingCode = null
        givenToken = null
        trusted = false
        deniedUntilMs = now() + DENY_QUIET_MS
        send(Msg.PAIR, Msg.PAIR_DENIED, null)
    }

    /** The watch was removed (hold to reset) while connected: stop trusting it; it forgets its token. */
    fun revoke() {
        givenToken = null
        if (!trusted) return
        trusted = false; nonce = null; everTrusted = false
        send(Msg.PAIR, Msg.PAIR_UNKNOWN, null)
    }
}
