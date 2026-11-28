package com.thirdcoastsailing.app.watch

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.thirdcoastsailing.app.AnchorService
import com.thirdcoastsailing.app.AnchorWatch
import com.thirdcoastsailing.app.BoatFix
import com.thirdcoastsailing.app.BuildConfig
import com.thirdcoastsailing.app.GeoPt
import com.thirdcoastsailing.app.GreatLakes
import com.thirdcoastsailing.app.MobWatch
import com.thirdcoastsailing.app.Polar
import com.thirdcoastsailing.app.RoutePlan
import com.thirdcoastsailing.app.appPrefs
import com.thirdcoastsailing.app.celestial.LatLon
import com.thirdcoastsailing.app.celestial.SightPlanner
import com.thirdcoastsailing.app.ensureChannel
import com.thirdcoastsailing.app.openAppIntent
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/*
 * Garmin watch link: the hub between TCS and the watch app (TCS_PLAN steps 2-5, PROTOCOL.md).
 *
 *  - Runs while something needs it: the app on screen, the trip track or the anchor watch ([acquire] / [release]).
 *    It does real work only while a watch app is connected.
 *  - How messages travel (PROTOCOL.md 9): through Gadgetbridge, which the watch is already connected to. The watch
 *    app's web requests reach a small server inside TCS on 127.0.0.1 (WatchServer, WatchGb); TCS answers in the reply
 *    and pushes small updates through Gadgetbridge's Intent API, which needs the watch's Bluetooth address (picked on
 *    the setup screen; until then nothing is pushed and the watch gets everything when it asks). It needs
 *    Gadgetbridge installed, with its Internet Helper and three switches (the setup checklist). With Garmin Connect
 *    instead, TCS can't push: every reply says so ("p": false) and the watch polls every 5 s (PROTOCOL.md 9.6;
 *    untested whether Garmin Connect carries the requests at all). The direct Bluetooth link (PROTOCOL.md 8, WatchPeripheral) can't
 *    work while the watch is connected to Gadgetbridge or Garmin Connect: it stays in the build, off ([BLE_LINK]).
 *  - Phone → watch: once a second it compares what each allowed watch was last sent with the app's current state
 *    and sends only what changed (STATE, WX, POLAR, ROUTE, ANCHOR, MOB). Depth goes every 30 s while the watch shows
 *    the Gauge; anchor fixes only while it shows the Anchor page. No keep-alive (protocol v0.3): Bluetooth reports a
 *    dropped connection, and the watch checks with a HELLO after 5 quiet minutes.
 *  - Watch → phone: MOB, MOB reset, Set anchor / Drop here, radius, Reset anchor, Silence, Next mark and sight shots
 *    call the same code as the phone's own buttons. Each is ACKed; a resent one acts only once, even after a reconnect
 *    or an app restart. Anchor commands over 60 s old are refused (ACK 4). A MOB from the watch may arrive late (tapped
 *    while unlinked): it keeps the watch's mark time and WatchMob places its pin; marked and reset in one go, it isn't
 *    raised at all.
 *  - Pairing, one watch only: on the watch screen (the menu's watch box), "Pair a watch" starts a 3-minute search
 *    ([startPairing]); a watch that says hello shows a code and the phone asks "Allow Garmin watch, code 4821?"
 *    ([pairRequest]: on the watch screen, on the chart, or a notification while TCS is in the background). The paired watch is the default until "hold to reset" in the box.
 *    Other watches are refused without asking, and a watch refused once isn't asked about again until TCS restarts.
 */
object WatchLink {
    private const val TAG = "TcsWatch"
    private const val TICK_MS = 1000L
    private const val DEPTH_MS = 30_000L
    private const val PAIR_NOTE_ID = 41
    private const val PAIR_CHANNEL = "watch_pairing"
    /** "Tap to pair" looks for a new watch this long. */
    private const val SEARCH_MS = 3 * 60_000L
    /** Status text when Bluetooth is switched off (the menu box offers Bluetooth settings). */
    const val BT_OFF = "Bluetooth is off"
    /** Anchor fixes are 2 minutes apart (AnchorWatch.FIX_MS). */
    private const val TRACE_INTERVAL_S = 120
    /** Celestial mode on the watch: 0 off, 1 training. The phone's switch comes with the celestial re-tool. */
    const val PREF_CELESTIAL = "celestialMode"

    /** The direct Bluetooth link (PROTOCOL.md 8): off until Darren decides (LINKTEST.md, 2026-11-22). */
    private const val BLE_LINK = false
    /** Gadgetbridge builds that can carry the link, the F-Droid release first. */
    val GB_PACKAGES = listOf("nodomain.freeyourgadget.gadgetbridge", "nodomain.freeyourgadget.gadgetbridge.nightly",
        "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble")
    /** Gadgetbridge's Intent API: a message to a watch app (on when "Allow messages to watch apps" is switched on). */
    private const val GB_SEND = "nodomain.freeyourgadget.gadgetbridge.command.SEND_WATCH_APP_MESSAGE"
    /** The TCS watch app's id (its manifest.xml in the watch project). */
    private const val WATCH_APP_ID = "5c1e7a2b-9d4f-4e0a-8b3c-6d1f2e7a9b40"
    /**
     * Garmin Connect. TCS can't push through it (that needs Garmin's closed SDK), so with it alone the watch polls
     * (PROTOCOL.md 9.6). Untested: whether it carries the watch app's requests to 127.0.0.1 at all.
     */
    const val GARMIN_CONNECT = "com.garmin.android.apps.connectmobile"
    /** Status text when neither Gadgetbridge nor Garmin Connect is installed. */
    const val NO_GADGETBRIDGE = "Needs Gadgetbridge or Garmin Connect"
    /** What the menu box says to do on the watch while "Tap to pair" is looking. */
    val pairHint: String get() = if (BLE_LINK) "on the watch, open TCS and pick ${WatchStore.boatLabel()}" else "open TCS on the watch"

    // ---------------------------------------------------------------- debug log (debug builds only: adb logcat -s TcsWatch)

    private fun dbg(m: String) { if (BuildConfig.DEBUG) Log.d(TAG, m) }
    private fun tail(a: String) = "…" + a.takeLast(5)
    private val TYPE_NAMES = mapOf(
        Msg.STATE to "STATE", Msg.WX to "WX", Msg.POLAR to "POLAR", Msg.POLAR_CURVE to "POLAR_CURVE", Msg.DEPTH to "DEPTH",
        Msg.ROUTE to "ROUTE", Msg.ROUTE_NEXT to "ROUTE_NEXT", Msg.ANCHOR to "ANCHOR", Msg.ANCHOR_TRACE to "ANCHOR_TRACE",
        Msg.ANCHOR_FIX to "ANCHOR_FIX", Msg.MOB to "MOB", Msg.TWILIGHT to "TWILIGHT", Msg.ACK to "ACK",
        Msg.SHOTS_DELETED to "SHOTS_DELETED", Msg.PAIR to "PAIR", Msg.HELLO to "HELLO", Msg.PAGE to "PAGE",
        Msg.MOB_MARK to "MOB_MARK", Msg.MOB_RESET to "MOB_RESET", Msg.ANCHOR_SET to "ANCHOR_SET",
        Msg.ANCHOR_RADIUS to "ANCHOR_RADIUS", Msg.ANCHOR_RESET to "ANCHOR_RESET", Msg.ANCHOR_SILENCE to "ANCHOR_SILENCE",
        Msg.NEXT_MARK to "NEXT_MARK", Msg.SHOT to "SHOT", Msg.SHOT_DELETE to "SHOT_DELETE",
        Msg.SESSION_CLEAR to "SESSION_CLEAR", Msg.BYE to "BYE", Msg.PROVE to "PROVE", Msg.PULL to "PULL")
    /** "PAIR #12 [2, null]": type, seq and the fields (long ones cut short). */
    private fun describe(m: Any?): String {
        val a = m as? List<*> ?: return "unreadable message"
        val t = a.getOrNull(1) as? Int
        val f = a.drop(3).toString()
        return "${TYPE_NAMES[t] ?: "type $t"} #${a.getOrNull(2)} ${if (f.length > 80) f.take(80) + "…" else f}"
    }

    // ---------------------------------------------------------------- inputs from the app

    /** Forecast at the boat for the watch's Gauge and Conditions pages. */
    data class Wx(val twdDeg: Double?, val twsKn: Double?, val gustKn: Double?, val waveFt: Double?, val waveDirDeg: Double?,
                  val wavePeriodS: Double?, val validMs: Long)

    /** Latest phone fix (from the app's GPS, the anchor watch or the trip track). */
    var fix: BoatFix? = null
        private set
    var wx: Wx? = null
    var depthFt: Double? = null
    var polar: Polar? = null

    /** Recent phone fixes, to place a watch MOB that arrives late at the boat's position when it was marked (WatchMob). */
    private val history = ArrayDeque<WatchMob.Fix>()
    /** MOB marks that a MOB_RESET later in the request being handled clears: acknowledged, not raised. */
    private var clearedInBatch = emptySet<Int>()

    fun onPhoneFix(f: BoatFix) {
        fix = f
        main.post { WatchMob.remember(history, WatchMob.Fix(f.time, f.lat, f.lon)) }    // fixes come from services too
    }

    // ---------------------------------------------------------------- status for the screens

    /** Link state for Settings → Watches. */
    data class Status(val running: Boolean = false, val connected: Int = 0, val problem: String? = null)
    var status by mutableStateOf(Status())
        private set

    /** A watch waiting for Allow / Don't allow. */
    data class PairRequest(val address: String, val watchId: Int, val code: Int, val deviceId: String, val btName: String? = null) {
        val label get() = watchLabel(btName, deviceId, watchId)
    }
    var pairRequest by mutableStateOf<PairRequest?>(null)
        private set
    /** "Tap to pair" is looking for a watch (Compose state, for the menu box). */
    var searching by mutableStateOf(false)
        private set
    /** Watches refused this session (Don't allow, or a second watch): not asked about again until TCS restarts. */
    private val refused = mutableSetOf<Int>()
    /** Connected watches with no token, waiting for "Tap to pair" (address -> watch id, code). */
    private val waiting = LinkedHashMap<String, Pair<Int, Int>>()

    // ---------------------------------------------------------------- lifecycle

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val owners = mutableSetOf<String>()
    private var peripheral: WatchPeripheral? = null
    private var server: WatchServer? = null
    private var gb: WatchGb? = null
    /** The installed Gadgetbridge that pushes go to. */
    private var gbPackage: String? = null
    private val sessions = HashMap<String, WatchSession>()
    private val sync = HashMap<String, SyncState>()
    private var mobFromWatch = false
    private var btReceiver: BroadcastReceiver? = null

    /** What one watch was last sent. */
    private class SyncState {
        val last = HashMap<Int, List<Any?>>()
        var depthMs = 0L
        var anchorFixMs = 0L
        var lastSendMs = 0L
        var tracePage = false
    }

    /**
     * True when TCS has what the link needs from Android. The Gadgetbridge link needs no runtime permission; the direct
     * Bluetooth link (off) needs "Nearby devices" on Android 12+.
     */
    fun hasPermission(context: Context): Boolean =
        if (!BLE_LINK) true
        else if (Build.VERSION.SDK_INT >= 31) NEARBY_PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        else true                                           // Android 10-11: BLUETOOTH / BLUETOOTH_ADMIN, granted at install

    /** Is this package installed (and visible to TCS: the manifest's <queries>)? */
    private fun installed(c: Context, pkg: String): Boolean =
        runCatching { c.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** The runtime permissions to ask for (Android 12+), or none. */
    val NEARBY_PERMISSIONS: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        else emptyArray()

    /** Start the link for `owner` ("app", "track", "anchor"); it runs while any owner holds it. Main thread. */
    fun acquire(context: Context, owner: String) {
        app = context.applicationContext
        WatchStore.load(context)
        owners += owner
        startIfPossible()
    }

    /** `owner` no longer needs the link; it stops when nobody does. Main thread. */
    fun release(owner: String) {
        owners -= owner
        if (owners.isEmpty()) stopLink(null)
    }

    /** Permission granted or Bluetooth switched on: try again. */
    fun retry(context: Context) { app = context.applicationContext; startIfPossible() }

    private fun linkRunning() = gb != null || peripheral != null

    private fun startIfPossible() {
        val c = app ?: return
        if (owners.isEmpty() || linkRunning()) return
        val problem = startGadgetbridge(c) ?: if (BLE_LINK) startBluetooth(c) else null
        if (!linkRunning()) { status = Status(problem = problem ?: "Watch link could not start"); return }
        status = Status(running = true)
        main.removeCallbacks(tick); main.postDelayed(tick, TICK_MS)
    }

    /**
     * The link through the watch's phone app (PROTOCOL.md 9): the server for the watch's requests, when Gadgetbridge
     * or Garmin Connect is installed. Pushes go through Gadgetbridge only; with Garmin Connect alone the replies tell
     * the watch to poll (9.6). Null, or what's wrong.
     */
    private fun startGadgetbridge(c: Context): String? {
        val pkg = GB_PACKAGES.firstOrNull { installed(c, it) }
        val garminConnect = installed(c, GARMIN_CONNECT)
        if (pkg == null && !garminConnect) return NO_GADGETBRIDGE.also { dbg("not started: neither Gadgetbridge nor Garmin Connect is installed") }
        val s = WatchServer(::onRequest)
        if (!s.start()) return "Watch link could not start".also { dbg("not started: ports ${WatchGb.PORT} and ${WatchGb.PORT_FALLBACK} are both taken") }
        gbPackage = pkg
        gb = WatchGb(gbHost)
        server = s
        if (pkg != null && WatchStore.gbDevice.isEmpty()) GbSetup.autoPick(c)   // Nearby devices allowed earlier: find the watch
        Log.i(TAG, "watch link started for $owners: listening on 127.0.0.1:${s.port}, " + when {
            pkg == null -> "Garmin Connect only: no pushes, the watch polls"
            WatchStore.gbDevice.isEmpty() -> "pushing through $pkg once a watch is picked (none yet: the watch polls)"
            else -> "pushing through $pkg to ${tail(WatchStore.gbDevice)}"
        } + if (pkg != null && garminConnect) " (Garmin Connect is installed too: a test PULL checks that pushes arrive)" else "")
        return null
    }

    /** The direct Bluetooth link (PROTOCOL.md 8, off for now). Null, or what's wrong. */
    private fun startBluetooth(c: Context): String? {
        watchBluetooth(c)
        if (!c.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) { dbg("Bluetooth not started: no Bluetooth LE"); return "This phone has no Bluetooth LE" }
        if (!hasPermission(c)) { dbg("Bluetooth not started: no Nearby devices permission"); return "Allow \"Nearby devices\" for TCS to use the watch" }
        val p = WatchPeripheral(c, ::onReady, ::onMessage, ::onGone)
        if (!p.start(WatchStore.boatId, WatchStore.boatName.trim())) {
            val problem = if (BluetoothAdapter.getDefaultAdapter()?.isEnabled == true) "Bluetooth link could not start" else BT_OFF
            dbg("Bluetooth not started: $problem")
            return problem
        }
        peripheral = p
        Log.i(TAG, "Bluetooth watch link started for $owners")
        return null
    }

    private fun stopLink(problem: String?) {
        dbg("watch link stopped${problem?.let { ": $it" } ?: ""}")
        main.removeCallbacks(tick)
        waiting.clear()
        peripheral?.stop()
        peripheral = null
        server?.stop()
        server = null
        gb = null
        sessions.clear(); sync.clear()
        pairRequest = null
        app?.let { runCatching { it.getSystemService(NotificationManager::class.java).cancel(PAIR_NOTE_ID) } }
        status = Status(problem = problem)
        if (owners.isEmpty()) { btReceiver?.let { r -> runCatching { app?.unregisterReceiver(r) } }; btReceiver = null }
    }

    /** Follow Bluetooth being switched off and on while the link is wanted. */
    private fun watchBluetooth(c: Context) {
        if (btReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> startIfPossible()
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> if (peripheral != null) stopLink(BT_OFF)
                }
            }
        }
        btReceiver = r
        runCatching { ContextCompat.registerReceiver(c, r, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) }
    }

    /** Boat settings' default name: not a real name, so the beacon shows the unique "TCS 7F3A" instead. */
    private const val DEFAULT_BOAT_NAME = "My boat"

    /** The active boat changed: its name goes in the beacon the watch lists (the default name is left out). */
    fun setBoatName(name: String) {
        val n = name.trim().takeUnless { it.equals(DEFAULT_BOAT_NAME, ignoreCase = true) } ?: ""
        if (n == WatchStore.boatName) return
        WatchStore.saveBoatName(n)
        peripheral?.updateBeacon(WatchStore.boatId, WatchStore.boatName.trim())
    }

    // ---------------------------------------------------------------- link events (main thread)

    /** A watch connected (Bluetooth) or said its first HELLO (Gadgetbridge): a session for it. */
    private fun onReady(address: String) {
        val viaGb = WatchGb.isGb(address)
        sessions[address] = WatchSession(address, host, { msg ->
            dbg("→ ${tail(address)} ${describe(msg)}")
            if (viaGb) gb?.send(address, msg) else peripheral?.send(address, WatchWire.encode(msg))
        }, startSeq = if (viaGb) kotlin.random.Random.nextInt(65536) else 0, fullSetOnEveryProof = viaGb)
        sync[address] = SyncState()
        updateCount()
        dbg("session opened for ${tail(address)}")
    }

    /** The watch's Bluetooth name, when Android knows it (direct link only; Gadgetbridge keeps its own). */
    private fun deviceName(address: String): String? = if (WatchGb.isGb(address)) null else peripheral?.deviceName(address)

    // ---------------------------------------------------------------- the Gadgetbridge link

    /** A request from the watch, on a server thread: handled on the main thread, like everything else here. */
    private fun onRequest(body: String): WatchGb.Reply {
        val task = FutureTask {
            val r = gb?.handle(body) ?: WatchGb.Reply(503)
            if (r.status != 400) WatchStore.reached(System.currentTimeMillis())   // the setup screen's watch test
            r
        }
        main.post(task)
        return runCatching { task.get(3, TimeUnit.SECONDS) }.getOrElse { WatchGb.Reply(503) }
    }

    private val gbHost = object : WatchGb.Host {
        override fun open(address: String) = onReady(address)
        override fun deliver(address: String, msg: List<Any?>) = onMessage(address, msg)
        override fun close(address: String) = onGone(address)
        override fun keys(address: String): WatchGb.Keys? {
            val s = sessions[address]?.takeIf { it.trusted } ?: return null
            val n = s.nonce ?: return null
            val id = s.hello?.watchId ?: return null
            return WatchStore.tokenFor(id)?.let { WatchGb.Keys(it, n, id) }
        }
        override fun lite(address: String) = sessions[address]?.hello?.lite == true
        override fun pull(address: String) { sessions[address]?.send(Msg.PULL) }
        override fun push(payload: String) = pushToWatch(payload)
        override fun canPush(address: String) = gbPackage != null && WatchStore.gbDevice.isNotEmpty()
        override fun pushLost(address: String) {
            dbg("   everything goes again to ${tail(address)}, in replies")
            if (address in sync) sync[address] = SyncState()
        }
        override fun batchStart(address: String, msgs: List<List<Any?>>) { clearedInBatch = WatchMob.clearedInBatch(msgs) }
        override fun batchEnd(address: String) { clearedInBatch = emptySet() }
        override fun log(m: String) = dbg(m)
    }

    /**
     * One message to the watch app through Gadgetbridge's Intent API. Only Gadgetbridge receives it (setPackage).
     * Gadgetbridge 2026.11 refuses it without `device`, the watch's Bluetooth address (LINKTEST.md, 2026-11-22).
     */
    private fun pushToWatch(payload: String) {
        val c = app ?: return
        val pkg = gbPackage ?: return
        val device = WatchStore.gbDevice.takeIf { it.isNotEmpty() } ?: return
        val i = Intent(GB_SEND).setPackage(pkg).putExtra("appId", WATCH_APP_ID).putExtra("device", device).putExtra("payload", payload)
        runCatching { c.sendBroadcast(i) }.onFailure { dbg("push failed: $it") }
    }

    private fun onMessage(address: String, msg: Any?) {
        val s = sessions[address] ?: run { dbg("← ${tail(address)} ${describe(msg)}: no session, ignored"); return }
        dbg("← ${tail(address)} ${describe(msg)}")
        val wasTrusted = s.trusted
        s.onMessage(msg)
        val type = (msg as? List<*>)?.getOrNull(1)
        if (BuildConfig.DEBUG && type == Msg.HELLO) s.hello?.let { h ->
            dbg("   HELLO from ${watchLabel(deviceName(address), h.deviceId, h.watchId)}: watch id ${h.watchId}, app v${h.appVersion}, " +
                "device ${h.deviceId}, ${if (h.hasToken) "has a token${if (WatchStore.tokenFor(h.watchId) == null) " we don't know" else ", challenged"}" else "no token, code ${h.pairCode}"}")
        }
        if (BuildConfig.DEBUG && type == Msg.PROVE) dbg("   proof ${if (s.trusted) "matches: allowed${if (!wasTrusted) " again" else ""}" else "is wrong: told to forget its token"}")
        s.hello?.let { if (s.trusted) WatchStore.seen(it.watchId, System.currentTimeMillis()) }
    }

    private fun onGone(address: String) {
        if (address in sessions) dbg("session closed for ${tail(address)}")
        sessions.remove(address); sync.remove(address); waiting.remove(address)
        if (pairRequest?.address == address) clearPairRequest()
        updateCount()
    }

    private fun updateCount() { if (linkRunning()) status = status.copy(running = true, connected = sessions.size, problem = null) }

    // ---------------------------------------------------------------- pairing

    /** Menu box, "Tap to pair": look for a new watch for 3 minutes. A watch already waiting is asked about at once. */
    fun startPairing(context: Context) {
        if (WatchStore.paired != null) return
        acquire(context, "pairing")
        searching = true
        dbg("pairing: looking for a watch for ${SEARCH_MS / 60_000} min (${waiting.size} already waiting)")
        main.removeCallbacks(searchTimeout); main.postDelayed(searchTimeout, SEARCH_MS)
        waiting.entries.firstOrNull { it.value.first !in refused }?.let { (addr, w) ->
            sessions[addr]?.let { prompt(it, w.first, w.second) }
        }
    }

    /** Stop looking (tapped again, timed out, or paired). */
    fun stopPairing() {
        main.removeCallbacks(searchTimeout)
        if (!searching) return
        searching = false
        dbg("pairing: stopped looking")
        if (pairRequest != null) denyPending(remember = false)
        release("pairing")
    }

    private val searchTimeout = Runnable { stopPairing() }

    private fun prompt(s: WatchSession, watchId: Int, code: Int) {
        waiting.remove(s.address)
        pairRequest = PairRequest(s.address, watchId, code, s.hello?.deviceId ?: "", deviceName(s.address))
        app?.let { notifyPairing(it, code) }
        dbg("pairing: asking \"Allow ${pairRequest?.label}?\" code %04d".format(code))
    }

    /**
     * Refuse a watch: PAIR "denied". On the direct link, hang up a moment later so it doesn't hold the connection; on
     * the Gadgetbridge link the answer waits for its next request, and its HELLOs are ignored for a minute.
     */
    private fun refuse(s: WatchSession) {
        dbg("pairing: refusing ${tail(s.address)} (watch id ${s.hello?.watchId})")
        s.deny()
        val a = s.address
        if (!WatchGb.isGb(a)) main.postDelayed({ peripheral?.drop(a) }, 1500)
    }

    /** The user tapped Allow on the prompt. */
    fun allowPending() {
        val r = pairRequest ?: return
        val token = WatchStore.allow(r.watchId, r.deviceId, System.currentTimeMillis(), r.btName ?: "")
        val s = sessions[r.address]
        dbg("pairing: Allow tapped for watch id ${r.watchId}: ${if (token != null) "paired" else "refused, a watch is already paired"}${if (s == null) " (it has disconnected)" else ""}")
        clearPairRequest()
        if (token == null) { s?.let { refuse(it) }; com.thirdcoastsailing.app.Status.show("A watch is already paired: hold its reset arrow in the menu first") }
        else { s?.allow(token); stopPairing() }
        // only one watch: refuse any other that is connected and waiting
        sessions.values.filter { !it.trusted && it.address != r.address }.forEach { refuse(it) }
        waiting.clear()
    }

    /** The user tapped Don't allow: this watch isn't asked about again until TCS restarts. */
    fun denyPending(remember: Boolean = true) {
        val r = pairRequest ?: return
        if (remember) refused += r.watchId
        dbg("pairing: ${if (remember) "Don't allow tapped" else "search ended"} for watch id ${r.watchId}")
        clearPairRequest()
        sessions[r.address]?.let { refuse(it) }
    }

    private fun clearPairRequest() {
        pairRequest = null
        app?.let { runCatching { it.getSystemService(NotificationManager::class.java).cancel(PAIR_NOTE_ID) } }
    }

    /** Hold to reset (menu box) or Remove (Watches page): forget the paired watch. If connected it's told, and shows a new code. */
    fun removeWatch(watchId: Int) {
        dbg("watch id $watchId forgotten (hold to reset)")
        WatchStore.remove(watchId)
        sessions.values.filter { it.hello?.watchId == watchId }.forEach { it.revoke() }
    }

    /** Is a watch with this id connected now? */
    fun isConnected(watchId: Int): Boolean = sessions.values.any { it.trusted && it.hello?.watchId == watchId }

    /** The pairing prompt while TCS is in the background: a notification that opens the app (the dialog is there). */
    private fun notifyPairing(c: Context, code: Int) {
        ensureChannel(c, PAIR_CHANNEL, "Watch pairing", NotificationManager.IMPORTANCE_HIGH)
        val n = Notification.Builder(c, PAIR_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Allow Garmin watch, code $code?")
            .setContentText("Open Third Coast Sailing to allow or refuse it")
            .setContentIntent(openAppIntent(c)).setAutoCancel(true)
            .build()
        runCatching { c.getSystemService(NotificationManager::class.java).notify(PAIR_NOTE_ID, n) }
    }

    // ---------------------------------------------------------------- session host

    private val host = object : WatchHost {
        override fun tokenFor(watchId: Int) = WatchStore.tokenFor(watchId)

        override fun askUser(session: WatchSession, watchId: Int, code: Int) {
            when {
                watchId in refused -> { dbg("pairing: watch id $watchId was refused this session"); refuse(session) }   // no more asking
                WatchStore.paired != null -> { dbg("pairing: another watch is already paired"); refuse(session) }       // one watch only
                pairRequest != null && pairRequest?.address != session.address -> { dbg("pairing: another watch is being asked about"); refuse(session) }
                searching -> prompt(session, watchId, code)
                else -> { waiting[session.address] = watchId to code; dbg("pairing: watch id $watchId waits for Tap to pair") }
            }
        }

        override fun onTrusted(session: WatchSession) {
            session.hello?.let { h -> WatchStore.updateName(h.watchId, deviceName(session.address)) }
            sync[session.address] = SyncState()                 // everything goes again
            sendTwilight(session)
            syncOne(session, System.currentTimeMillis())
        }

        override fun onPage(session: WatchSession, page: Int) {
            val st = sync[session.address] ?: return
            st.depthMs = 0L                                       // depth at once on the Gauge
            if (page != Msg.PAGE_ANCHOR) st.tracePage = false
            syncOne(session, System.currentTimeMillis())
        }

        override fun onCommand(session: WatchSession, type: Int, fields: List<Any?>): Int = command(session, type, fields)

        override fun onBye(session: WatchSession) {
            if (WatchGb.isGb(session.address)) gb?.close(session.address) else peripheral?.drop(session.address)
        }

        override fun seenFor(watchId: Int) = WatchStore.seenFor(watchId)

        override fun seenChanged(watchId: Int) = WatchStore.saveSeen()
    }

    // ---------------------------------------------------------------- watch → phone commands

    private fun Any?.int(): Int? = this as? Int

    private fun command(session: WatchSession, type: Int, f: List<Any?>): Int {
        val c = app ?: return Msg.ACK_NOT_NOW
        return when (type) {
            Msg.MOB_MARK -> {
                if (MobWatch.state.active) return Msg.ACK_OK         // already marked (from either end): keep the first
                val now = System.currentTimeMillis()
                val tMark = f.getOrNull(0).int()
                val markMs = tMark?.let { it * 1000L } ?: now         // when the person went in, however late it arrives
                if (tMark != null && tMark in clearedInBatch) {
                    dbg("   MOB marked and reset on the watch while it wasn't linked (${(now - markMs) / 60_000} min ago): not raised")
                    return Msg.ACK_OK
                }
                val lat = f.getOrNull(1).int(); val lon = f.getOrNull(2).int()
                val pin = WatchMob.place(now, markMs, lat?.let { it / 1e6 }, lon?.let { it / 1e6 },
                    fix?.takeIf { it.fresh }?.let { WatchMob.Fix(it.time, it.lat, it.lon) }, history.toList())
                dbg("   MOB from the watch, marked ${(now - markMs) / 1000} s ago: pin from ${pin.source}")
                MobWatch.activateFromWatch(c, markMs, pin.lat?.let { la -> pin.lon?.let { lo -> GeoPt(la, lo) } }, pin.approx)
                mobFromWatch = true
                Msg.ACK_OK
            }
            Msg.MOB_RESET -> {
                val t = f.getOrNull(0).int()
                // only the MOB the watch was showing (its tMark is the MOB's time): a late resend must not clear a newer one
                if (MobWatch.state.active && WatchMob.resetMatches(t, MobWatch.state.timeMs)) MobWatch.reset(c)
                else if (MobWatch.state.active) dbg("   MOB_RESET for tMark $t doesn't match the active MOB (${MobWatch.state.timeMs / 1000}): kept")
                Msg.ACK_OK
            }
            Msg.ANCHOR_SET -> {
                val radius = f.getOrNull(0).int(); val ahead = f.getOrNull(1).int() ?: 0; val brg = f.getOrNull(2).int() ?: 0
                val at = fix?.takeIf { it.fresh } ?: AnchorWatch.state.fix?.takeIf { it.fresh } ?: return Msg.ACK_NO_FIX
                if (radius != null && radius > 0) AnchorWatch.setRadius(c, radius.toDouble())
                if (AnchorWatch.drop(c, at, ahead.coerceAtLeast(0).toDouble(), brg / 10.0)) Msg.ACK_OK else Msg.ACK_NO_FIX
            }
            Msg.ANCHOR_RADIUS -> { f.getOrNull(0).int()?.let { AnchorWatch.setRadius(c, it.toDouble()) }; Msg.ACK_OK }
            Msg.ANCHOR_RESET -> { AnchorWatch.reset(c); Msg.ACK_OK }
            Msg.ANCHOR_SILENCE -> { if (AnchorWatch.state.alarming) AnchorService.silence(c); Msg.ACK_OK }
            Msg.NEXT_MARK -> {
                val from = f.getOrNull(0).int() ?: return Msg.ACK_UNKNOWN
                if (RoutePlan.pins.isEmpty()) Msg.ACK_NOT_NOW
                else { RoutePlan.skipNext(from); Msg.ACK_OK }        // a late duplicate (from ≠ next) does nothing
            }
            Msg.SHOT -> {
                val id = f.getOrNull(0).int() ?: return Msg.ACK_UNKNOWN
                val body = f.getOrNull(1).int() ?: 1
                val t = f.getOrNull(2) as? List<*>
                val tMs = ((t?.getOrNull(0).int() ?: 0).toLong() * 1000) + (t?.getOrNull(1).int() ?: 0)
                // the phone's own fix at that moment, if it has one within 2 minutes (the Celestial screen can also
                // look the position up in the trip track later)
                val p = fix?.takeIf { kotlin.math.abs(it.time - tMs) <= 120_000L }
                WatchStore.addShot(WatchShot(id, body, tMs, f.getOrNull(3).int(), f.getOrNull(4).int() ?: 0,
                    p?.lat, p?.lon, System.currentTimeMillis()))
                Msg.ACK_OK
            }
            Msg.SHOT_DELETE -> { f.getOrNull(0).int()?.let { WatchStore.deleteShots(listOf(it)) }; Msg.ACK_OK }
            Msg.SESSION_CLEAR -> { WatchStore.deleteShots((f.getOrNull(0) as? List<*>)?.mapNotNull { it.int() } ?: emptyList()); Msg.ACK_OK }
            else -> Msg.ACK_UNKNOWN
        }
    }

    /** Shots deleted in the app: tell every connected watch (SHOTS_DELETED). */
    fun shotsDeleted(ids: List<Int>) {
        WatchStore.deleteShots(ids)
        sessions.values.filter { it.trusted }.forEach { s -> ids.chunked(200).forEach { s.send(Msg.SHOTS_DELETED, it) } }
    }

    // ---------------------------------------------------------------- phone → watch data

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            gb?.tick()                                          // closes Gadgetbridge sessions after 5 quiet minutes
            for (s in sessions.values.toList()) if (s.trusted) syncOne(s, now)
            if (!MobWatch.state.active) mobFromWatch = false
            if (linkRunning()) main.postDelayed(this, TICK_MS)
        }
    }

    private fun celestialMode(): Int = app?.let { appPrefs(it).getInt(PREF_CELESTIAL, 1) } ?: 1

    /** Send what changed since this watch was last sent it. */
    private fun syncOne(s: WatchSession, now: Long) {
        val st = sync[s.address] ?: return
        /** Send `fields` if they differ from what this watch was last sent (`key`: what to compare, if not all). */
        fun put(type: Int, fields: List<Any?>, key: List<Any?> = fields) {
            if (st.last[type] == key) return
            if (s.send(type, *fields.toTypedArray())) { st.last[type] = key; st.lastSendMs = now }
        }
        val f = fix
        val a = AnchorWatch.state
        val m = MobWatch.state
        val outside = GreatLakes.outside(f)
        val magVar = f?.let { GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, now).declination.toDouble() }
        val routeOn = RoutePlan.pins.size >= 2

        val stateFields = WatchMessages.state(now, 0, magVar?.let { Math.round(it * 10) / 10.0 }, celestialMode(),
            a.armed, m.active, routeOn, outside)
        put(Msg.STATE, stateFields, key = stateFields.drop(1))             // the phone's clock alone isn't a change
        put(Msg.ANCHOR, WatchMessages.anchor(a.armed, a.anchor?.lat, a.anchor?.lon, a.radiusFt, a.alarming,
            a.snoozedUntilMs, now, a.fixLost))
        put(Msg.MOB, WatchMessages.mob(m.active, m.pin?.lat, m.pin?.lon, m.timeMs, mobFromWatch))
        wx?.let { w -> put(Msg.WX, WatchMessages.wx(w.twdDeg, w.twsKn, w.gustKn, w.waveFt, w.waveDirDeg, w.wavePeriodS, false, w.validMs)) }
        polar?.let { p ->
            if (s.hello?.lite == true) {
                val tws = wx?.twsKn?.let { Math.round(it).toDouble() }          // a new curve when TWS moves by 1 kt
                if (tws != null) put(Msg.POLAR_CURVE, WatchMessages.polarCurve(p, tws))
            } else WatchMessages.polar(p)?.let { put(Msg.POLAR, it) }
        }
        // route: the whole route when the pins change, just the next index when only that moves
        val pins = RoutePlan.pins.map { it.lat to it.lon }
        val route = WatchMessages.route(RoutePlan.pinNext, pins)
        val lastRoute = st.last[Msg.ROUTE]
        if (lastRoute != null && lastRoute[1] == route[1] && lastRoute[0] != route[0]) {
            if (s.send(Msg.ROUTE_NEXT, RoutePlan.pinNext)) { st.last[Msg.ROUTE] = route; st.lastSendMs = now }
        } else put(Msg.ROUTE, route)

        // depth every 30 s while the Gauge shows
        if (s.page == Msg.PAGE_GAUGE && now - st.depthMs >= DEPTH_MS) {
            st.depthMs = now
            s.send(Msg.DEPTH, depthFt?.takeIf { !outside }?.let { Math.round(it).toInt() })
            st.lastSendMs = now
        }
        // anchor page: the swing trace once, then each new fix
        if (s.page == Msg.PAGE_ANCHOR && a.anchor != null) {
            val anchor = a.anchor
            if (!st.tracePage) {
                st.tracePage = true
                val maxPts = if (s.hello?.lite == true) 90 else 180          // 3 h / 6 h at 2 minutes
                WatchMessages.anchorTrace(anchor.lat, anchor.lon, a.trace.map { it.lat to it.lon }, a.fix?.time ?: now,
                    TRACE_INTERVAL_S, maxPts).forEach { s.send(Msg.ANCHOR_TRACE, *it.toTypedArray()) }
                st.anchorFixMs = a.fix?.time ?: 0L
                st.lastSendMs = now
            } else a.fix?.let { af ->
                if (af.time != st.anchorFixMs) {
                    st.anchorFixMs = af.time
                    val (dx, dy) = WatchMessages.offsetFt(anchor.lat, anchor.lon, af.lat, af.lon)
                    s.send(Msg.ANCHOR_FIX, WatchMessages.sec(af.time), dx, dy, (af.ageMs() / 1000).toInt().coerceAtLeast(0), null)
                    st.lastSendMs = now
                }
            }
        }
    }

    /** TWILIGHT: the next star-sight window (between civil and nautical twilight) at the phone's position. */
    private fun sendTwilight(s: WatchSession) {
        if (celestialMode() != 1) return
        val f = fix ?: return
        val now = System.currentTimeMillis()
        val pos = LatLon(f.lat, f.lon)
        val win = runCatching {
            (0..1).asSequence().mapNotNull { d ->
                val day = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    timeInMillis = now + d * 86_400_000L; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                val t = SightPlanner.twilight(pos, day)
                listOfNotNull(
                    t.nauticalDawn?.let { nd -> t.civilDawn?.let { cd -> listOf(nd, cd, cd, t.sunrise ?: cd) } },
                    t.civilDusk?.let { cd -> t.nauticalDusk?.let { nd -> listOf(cd, nd, t.sunset ?: cd, cd) } },
                ).filter { it[1] > now }.minByOrNull { it[0] }
            }.firstOrNull()
        }.getOrNull() ?: return
        s.send(Msg.TWILIGHT, *win.map { WatchMessages.sec(it) }.toTypedArray())
    }
}
