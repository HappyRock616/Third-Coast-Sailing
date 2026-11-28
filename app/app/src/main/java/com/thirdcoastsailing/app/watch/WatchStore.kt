package com.thirdcoastsailing.app.watch

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/*
 * Garmin watch link: what the phone keeps. All of it in the app's private storage, like everything else in TCS;
 * never backed up or synced (allowBackup stays false):
 *  - the boat id (random, made once per install) and the boat name shown on the watch's boat list (the active
 *    boat's name from Boat settings);
 *  - the paired watch (only one): id, token (128 bits, PROTOCOL.md 8.4), model, first allowed and last seen;
 *  - which of the phone's paired Bluetooth devices is the watch (address and name, the setup screen's "Your watch"):
 *    Gadgetbridge needs the address with every message TCS sends the watch. It never leaves the phone;
 *  - the reliable commands already handled from it (their seq and ACK result), so a resend after a reconnect or an
 *    app restart doesn't act twice;
 *  - celestial shots taken on the watch, waiting for the Celestial screen ("Unassigned shots", a later step).
 */

/** One watch the user allowed. `token` is 4 int32 words. */
data class AllowedWatch(val watchId: Int, val token: List<Int>, val deviceId: String, val firstMs: Long, val lastSeenMs: Long,
                        val btName: String = "") {
    /** How the watch is shown: see [watchLabel]. */
    val label get() = watchLabel(btName, deviceId, watchId)
}

/**
 * A watch's name for the menu: its Bluetooth name when Android knows it (it may be one the owner gave it), else the
 * model from [WatchModels], else the part number the watch sends (a model newer than the table), else
 * "Garmin watch 1A2B" (the last 4 hex digits of its id).
 */
fun watchLabel(btName: String?, deviceId: String?, watchId: Int): String =
    btName?.trim()?.takeIf { it.isNotEmpty() } ?: WatchModels.name(deviceId) ?: deviceId?.trim()?.takeIf { it.isNotEmpty() }
        ?: ("Garmin watch " + "%04X".format(watchId and 0xFFFF))

/** One sight shot from the watch: when (to the ms), which body (1-3), Hs if typed, and the phone's fix then. */
data class WatchShot(val shotId: Int, val body: Int, val timeMs: Long, val hsArcMin10: Int?, val clockOffsetMs: Int,
                     val lat: Double?, val lon: Double?, val receivedMs: Long)

object WatchStore {
    /** Only one watch can be paired with TCS; it is the default watch until it is reset. */
    const val MAX_WATCHES = 1
    private const val PREFS = "tcs_watch"
    private var prefs: SharedPreferences? = null
    private val random = SecureRandom()
    /** Handled reliable commands per watch: seq -> ACK result, oldest first (WatchSession.SEEN_MAX each). */
    private val seen = HashMap<Int, LinkedHashMap<Int, Int>>()

    /** Allowed watches (Compose state, for Settings → Watches). */
    var watches by mutableStateOf<List<AllowedWatch>>(emptyList())
        private set
    /** Shots received from watches, oldest first (Compose state). */
    var shots by mutableStateOf<List<WatchShot>>(emptyList())
        private set
    /** Boat name on the watch's boat list ("" = "TCS" + the last 4 hex digits of the boat id). */
    var boatName by mutableStateOf("")
        private set
    var boatId = 0
        private set
    /** When a request from the watch last reached TCS through Gadgetbridge, 0 = never (the setup screen's watch test). */
    var reachedMs by mutableStateOf(0L)
        private set
    /** The watch's Bluetooth address, for Gadgetbridge's "device" extra on every push ("" = not picked yet). */
    var gbDevice by mutableStateOf("")
        private set
    /** Its Bluetooth name, for the setup screen. */
    var gbDeviceName by mutableStateOf("")
        private set

    fun load(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        boatId = if (p.contains("boatId")) p.getInt("boatId", 0) else random.nextInt().also { p.edit().putInt("boatId", it).apply() }
        boatName = p.getString("boatName", "") ?: ""
        reachedMs = p.getLong("reached", 0L)
        gbDevice = p.getString("gbDevice", "") ?: ""
        gbDeviceName = p.getString("gbDeviceName", "") ?: ""
        // a watch paired before protocol v0.3 has a one-number token, which the watch no longer accepts: dropped, so
        // it simply pairs again
        watches = runCatching {
            val a = JSONArray(p.getString("watches", "[]"))
            (0 until a.length()).mapNotNull { i ->
                a.getJSONObject(i).run {
                    val t = optJSONArray("token")?.takeIf { it.length() == 4 } ?: return@run null
                    AllowedWatch(getInt("id"), List(4) { t.getInt(it) }, optString("device"), optLong("first"), optLong("seen"), optString("bt"))
                }
            }
        }.getOrDefault(emptyList())
        runCatching {
            val o = JSONObject(p.getString("seen", "{}"))
            for (k in o.keys()) {
                val id = k.toIntOrNull() ?: continue
                if (watches.none { it.watchId == id }) continue
                val a = o.getJSONArray(k)
                seen[id] = LinkedHashMap<Int, Int>().apply {
                    for (i in 0 until a.length()) a.getJSONArray(i).let { put(it.getInt(0), it.getInt(1)) }
                }
            }
        }
        shots = runCatching {
            val a = JSONArray(p.getString("shots", "[]"))
            List(a.length()) { i ->
                a.getJSONObject(i).run {
                    WatchShot(getInt("id"), getInt("body"), getLong("t"), if (isNull("hs")) null else optInt("hs"),
                        optInt("off"), if (isNull("lat")) null else optDouble("lat"), if (isNull("lon")) null else optDouble("lon"),
                        optLong("rx"))
                }
            }
        }.getOrDefault(emptyList())
    }

    /** A request from the watch reached TCS (saved at most once a minute). */
    fun reached(nowMs: Long) {
        val save = nowMs - reachedMs >= 60_000L
        reachedMs = nowMs
        if (save) prefs?.edit()?.putLong("reached", nowMs)?.apply()
    }

    /** The user picked (or TCS found) the watch among the phone's paired Bluetooth devices. */
    fun saveGbDevice(address: String, name: String) {
        gbDevice = address
        gbDeviceName = name
        prefs?.edit()?.putString("gbDevice", address)?.putString("gbDeviceName", name)?.apply()
    }

    /** The label the watch shows for this boat. */
    fun boatLabel(): String = WatchWire.label(boatId, boatName.trim())

    fun saveBoatName(name: String) {
        boatName = name.take(40)
        prefs?.edit()?.putString("boatName", boatName)?.apply()
    }

    fun tokenFor(watchId: Int): List<Int>? = watches.firstOrNull { it.watchId == watchId }?.token

    /** The paired watch, or null. */
    val paired: AllowedWatch? get() = watches.firstOrNull()

    /** Pair a watch: a new random 128-bit token, kept. Returns null when another watch is already paired. */
    fun allow(watchId: Int, deviceId: String, nowMs: Long, btName: String = ""): List<Int>? {
        tokenFor(watchId)?.let { return it }
        if (watches.size >= MAX_WATCHES) return null
        val token = List(4) { random.nextInt() }
        watches = watches + AllowedWatch(watchId, token, deviceId, nowMs, nowMs, btName)
        saveWatches()
        return token
    }

    /** The reliable commands handled from this watch (the same map each time, so a session can add to it). */
    fun seenFor(watchId: Int): LinkedHashMap<Int, Int> = seen.getOrPut(watchId) { LinkedHashMap() }

    /** Save the handled commands of the allowed watches (a watch that isn't allowed can't send commands). */
    fun saveSeen() {
        val o = JSONObject()
        for ((id, m) in seen) {
            if (watches.none { it.watchId == id }) continue
            o.put(id.toString(), JSONArray().apply { for ((s, r) in m) put(JSONArray().put(s).put(r)) })
        }
        prefs?.edit()?.putString("seen", o.toString())?.apply()
    }

    /** The watch's Bluetooth name, when Android reports one (kept, so the menu shows it while disconnected). */
    fun updateName(watchId: Int, btName: String?) {
        val n = btName?.trim().orEmpty()
        if (n.isEmpty() || watches.none { it.watchId == watchId && it.btName != n }) return
        watches = watches.map { if (it.watchId == watchId) it.copy(btName = n) else it }
        saveWatches()
    }

    fun remove(watchId: Int) { watches = watches.filter { it.watchId != watchId }; saveWatches(); seen.remove(watchId); saveSeen() }

    /** Note when a watch was last connected (saved at most once a minute per watch). */
    fun seen(watchId: Int, nowMs: Long) {
        val w = watches.firstOrNull { it.watchId == watchId } ?: return
        if (nowMs - w.lastSeenMs < 60_000L) return
        watches = watches.map { if (it.watchId == watchId) it.copy(lastSeenMs = nowMs) else it }
        saveWatches()
    }

    private fun saveWatches() {
        val a = JSONArray()
        for (w in watches) a.put(JSONObject().put("id", w.watchId).put("token", JSONArray(w.token)).put("device", w.deviceId)
            .put("first", w.firstMs).put("seen", w.lastSeenMs).put("bt", w.btName))
        prefs?.edit()?.putString("watches", a.toString())?.apply()
    }

    // ---------------------------------------------------------------- shots

    /** Keep a shot (a resend with the same id replaces it). */
    fun addShot(s: WatchShot) { shots = (shots.filter { it.shotId != s.shotId } + s).sortedBy { it.timeMs }.takeLast(200); saveShots() }

    fun deleteShots(ids: Collection<Int>) { shots = shots.filter { it.shotId !in ids }; saveShots() }

    private fun saveShots() {
        val a = JSONArray()
        for (s in shots) a.put(JSONObject().put("id", s.shotId).put("body", s.body).put("t", s.timeMs)
            .put("hs", s.hsArcMin10 ?: JSONObject.NULL).put("off", s.clockOffsetMs)
            .put("lat", s.lat ?: JSONObject.NULL).put("lon", s.lon ?: JSONObject.NULL).put("rx", s.receivedMs))
        prefs?.edit()?.putString("shots", a.toString())?.apply()
    }
}
