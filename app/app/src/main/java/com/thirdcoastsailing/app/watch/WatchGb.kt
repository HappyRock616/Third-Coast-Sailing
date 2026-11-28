package com.thirdcoastsailing.app.watch

/*
 * Garmin watch link through Gadgetbridge (PROTOCOL.md section 9). Free of Android, so it is unit tested.
 *
 *  - Requests: the watch app's web request (Communications.makeWebRequest), which Gadgetbridge and its Internet
 *    Helper carry to WatchServer on 127.0.0.1. [handle] checks it, gives its messages to the watch's session, and
 *    answers with what is waiting for that watch (PAIR answers first, then ACKs, big items and anything queued), at
 *    most 8 KB of JSON (2 KB for Lite watches), with "more" when something is left.
 *  - Pushes: a small live update goes at once through Gadgetbridge's Intent API ([Host.push]), each with its own
 *    check, when nothing older is waiting for that watch. Anything else waits for the next request, and a PULL push
 *    asks the watch to make one. Gadgetbridge only takes a push that names the watch's Bluetooth address
 *    ([Host.canPush]); until the user has picked the watch, everything waits for the watch's own requests.
 *  - Phones that can't push (Garmin Connect without Gadgetbridge, PROTOCOL.md 9.6): every reply says "p": false, so
 *    the watch polls every 5 s and gets everything in replies, with no PULL. TCS also checks that pushes really arrive:
 *    a PULL that brings no request within 20 s switches that watch to "p": false until its next HELLO ([tick]).
 *  - Every request (except HELLO / PROVE, which pairing checks) and every push carries WatchAuth.auth: only this phone
 *    can reach the server, but any app on it can, and any app can send Intent API broadcasts once that switch is on.
 *    The pairing token itself only ever travels in a reply.
 *
 * The session (WatchSession) is the same as on the direct Bluetooth link; its address here is "gb:" + the watch id.
 * Main thread only.
 */
class WatchGb(private val host: Host, private val now: () -> Long = System::currentTimeMillis) {

    interface Host {
        /** A watch said HELLO and has no session yet: open one at `address`. */
        fun open(address: String)
        /** One message from the watch, for its session. */
        fun deliver(address: String, msg: List<Any?>)
        /** The watch app has gone (BYE, or no request for 5 minutes): close its session. */
        fun close(address: String)
        /** The keys that check this watch's requests and pushes, while it is trusted; else null. */
        fun keys(address: String): Keys?
        /** A Lite watch: smaller replies. */
        fun lite(address: String): Boolean
        /** Have the session send PULL (it numbers it). */
        fun pull(address: String)
        /** Send this JSON to the watch app through Gadgetbridge. */
        fun push(payload: String)
        /**
         * Pushes can reach this watch: Gadgetbridge is installed and the watch's Bluetooth address is known (it needs
         * it with each push; the setup screen's "Your watch" step). False with Garmin Connect alone, which TCS can't
         * push through. Without pushes everything waits for the watch's requests, and replies tell it to poll ("p").
         */
        fun canPush(address: String): Boolean = true
        /** Pushes turned out not to reach this watch: whatever was pushed must go again, in replies. */
        fun pushLost(address: String) {}
        /** The messages of one request, before they are delivered one by one (a MOB marked and reset in it: WatchMob). */
        fun batchStart(address: String, msgs: List<List<Any?>>) {}
        fun batchEnd(address: String) {}
        fun log(m: String) {}
    }

    data class Keys(val token: List<Int>, val nonce: List<Int>, val watchId: Int)
    data class Reply(val status: Int, val body: String = "")

    companion object {
        const val PREFIX = "gb:"
        const val PORT = 52741
        const val PORT_FALLBACK = 52742
        const val PATH = "/tcs"
        const val MAX_BODY = 4096
        const val MAX_MESSAGES = 20
        const val REPLY_MAX = 8192
        const val REPLY_MAX_LITE = 2048
        /** A push must fit Gadgetbridge's 14 fragments: about 240 bytes in Garmin's encoding. */
        const val PUSH_MAX = 240
        /** No request for this long: the watch app has closed. */
        const val CLOSED_MS = 5 * 60_000L
        /** A PULL that brings no request within this long: pushes aren't reaching the watch. */
        const val PULL_WAIT_MS = 20_000L
        /** The test PULL goes this long after the watch is trusted (after the reply that trusted it). */
        const val PROBE_AFTER_MS = 3_000L
        /** A watch that stops asking can't make its queue grow without end. */
        private const val QUEUE_MAX = 100
        /** Messages where only the newest counts: an older one still waiting is dropped. */
        val LATEST_WINS = setOf(Msg.STATE, Msg.WX, Msg.POLAR, Msg.POLAR_CURVE, Msg.DEPTH, Msg.ANCHOR, Msg.MOB, Msg.TWILIGHT, Msg.PAIR)

        fun address(watchId: Int) = PREFIX + watchId
        fun isGb(address: String) = address.startsWith(PREFIX)
    }

    private class Conn {
        val out = ArrayList<List<Any?>>()
        var lastMs = 0L
        var pulled = false
        /** When a PULL went out that no request has answered yet, 0 = none. */
        var pullSentMs = 0L
        /** A PULL went unanswered: pushes don't reach this watch (until its next HELLO). */
        var pushBroken = false
        /** The test PULL has been sent since the last HELLO. */
        var probed = false
    }

    /** Pushes can reach this watch now (also what each reply's "p" tells it). */
    private fun pushable(address: String, c: Conn) = !c.pushBroken && host.canPush(address)
    private val conns = HashMap<String, Conn>()
    /** The watch whose request is being answered: what its session sends now goes in the reply. */
    private var answering: String? = null

    /** One request body from the watch; returns the HTTP status and reply. */
    fun handle(body: String): Reply {
        if (body.length > MAX_BODY) return Reply(413)
        val req = runCatching { WatchJson.parse(body) }.getOrNull() as? Map<*, *> ?: return Reply(400)
        val w = req["w"] as? Int ?: return Reply(400)
        val raw = req["m"] as? List<*> ?: return Reply(400)
        if (raw.size > MAX_MESSAGES) return Reply(413)
        @Suppress("UNCHECKED_CAST")
        val m = raw.map { it as? List<Any?> ?: return Reply(400) }
        val address = address(w)
        val pairing = m.any { val t = it.getOrNull(1); t == Msg.HELLO || t == Msg.PROVE }
        if (!pairing) {
            val k = host.keys(address)
            val n = (if (m.isEmpty()) req["c"] else m[0].getOrNull(2)) as? Int
            val a = (req["a"] as? List<*>)?.map { it as? Int }
            if (k == null || n == null || a == null || a.size != 2 || a.any { it == null } ||
                !WatchAuth.matches(WatchAuth.auth(k.token, k.nonce, k.watchId, n), a.filterNotNull())) {
                host.log("request from watch $w refused (403): ${if (k == null) "not paired or not proven yet" else "wrong check"}")
                return Reply(403)
            }
        }
        val c = conns[address] ?: Conn().also { conns[address] = it; host.open(address) }
        c.lastMs = now()
        c.pulled = false
        c.pullSentMs = 0L                                                 // any PULL out has been answered
        if (m.any { it.getOrNull(1) == Msg.HELLO }) {                     // the app (re)started: try pushes again
            if (c.pushBroken) host.log("watch $w said HELLO: trying pushes again")
            c.pushBroken = false; c.probed = false
        }
        answering = address
        host.batchStart(address, m)
        try { for (msg in m) host.deliver(address, msg) } finally { answering = null; host.batchEnd(address) }
        return Reply(200, reply(address, c))
    }

    /** A message from a session to its watch: into the reply being built, pushed, or queued for the next request. */
    fun send(address: String, msg: List<Any?>) {
        val c = conns[address] ?: return
        val type = msg.getOrNull(1) as? Int
        val k = host.keys(address)?.takeIf { pushable(address, c) }      // null: nothing can be pushed now
        if (type == Msg.PULL) {
            if (k != null) { host.push(payload(k, msg)); if (c.pullSentMs == 0L) c.pullSentMs = now() }
            return
        }
        if (type in LATEST_WINS) c.out.removeAll { it.getOrNull(1) == type }
        when {
            type == Msg.PAIR -> c.out.add(0, msg)                         // pairing answers first; only in replies
            answering == address -> c.out += msg
            k != null && c.out.isEmpty() && fits(k, msg) -> { host.push(payload(k, msg)); return }
            else -> {
                c.out += msg
                if (k != null && !c.pulled) { c.pulled = true; host.pull(address) }
            }
        }
        while (c.out.size > QUEUE_MAX) c.out.removeAt(c.out.indexOfFirst { it.getOrNull(1) != Msg.PAIR }.coerceAtLeast(0))
    }

    /**
     * Call every second or so. Closes sessions whose watch hasn't asked for 5 minutes. Checks that pushes reach each
     * trusted watch: a test PULL shortly after it is trusted, and any PULL, should bring a request within 20 s. If one
     * doesn't (Gadgetbridge installed but the watch is with Garmin Connect, or Gadgetbridge's Intent API switch is off),
     * pushes stop for that watch, what was pushed goes again in replies, and the next reply tells it to poll.
     */
    fun tick() {
        val t = now()
        for ((a, c) in conns.entries.toList()) {
            val w = a.removePrefix(PREFIX)
            if (t - c.lastMs > CLOSED_MS) {
                host.log("watch $w: no request for ${CLOSED_MS / 60_000} min, closed")
                conns.remove(a); host.close(a)
                continue
            }
            if (c.pullSentMs > 0L && t - c.pullSentMs > PULL_WAIT_MS && !c.pushBroken) {
                c.pushBroken = true; c.pulled = false; c.pullSentMs = 0L
                host.log("watch $w: no request ${PULL_WAIT_MS / 1000} s after a PULL: pushes don't reach it, so its replies say \"p\": false")
                host.pushLost(a)
            } else if (!c.probed && t - c.lastMs >= PROBE_AFTER_MS && pushable(a, c) && host.keys(a) != null) {
                c.probed = true
                host.log("watch $w: test PULL, to check that pushes reach it")
                host.pull(a)
            }
        }
    }

    /** The watch said BYE: forget it now. */
    fun close(address: String) { if (conns.remove(address) != null) host.close(address) }

    /** Messages waiting for this watch (tests and the debug log). */
    fun queued(address: String): Int = conns[address]?.out?.size ?: 0

    private fun payload(k: Keys, msg: List<Any?>): String = WatchJson.write(pushValue(k, msg))

    private fun pushValue(k: Keys, msg: List<Any?>): Map<String, Any?> =
        mapOf("m" to listOf(msg), "a" to WatchAuth.auth(k.token, k.nonce, k.watchId, msg.getOrNull(2) as? Int ?: 0))

    private fun fits(k: Keys, msg: List<Any?>) = WatchJson.garminSize(pushValue(k, msg)) <= PUSH_MAX

    /**
     * {"m": [...], "more": bool, "p": bool}, oldest first, within the watch's reply size. "p" false: TCS can't push to
     * this watch, so it polls every 5 s while open (PROTOCOL.md 9.6).
     */
    private fun reply(address: String, c: Conn): String {
        val limit = if (host.lite(address)) REPLY_MAX_LITE else REPLY_MAX
        val b = StringBuilder("{\"m\":[")
        var n = 0
        while (c.out.isNotEmpty()) {
            val j = WatchJson.write(c.out[0])
            if (n > 0 && b.length + j.length + 32 > limit) break               // room for the "more" and "p" tail
            if (n > 0) b.append(',')
            b.append(j)
            c.out.removeAt(0)
            n++
        }
        return b.append("],\"more\":").append(c.out.isNotEmpty()).append(",\"p\":").append(pushable(address, c)).append('}').toString()
    }
}
