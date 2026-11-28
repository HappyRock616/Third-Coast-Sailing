package com.thirdcoastsailing.app.watch

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.thirdcoastsailing.app.MenuIcon
import com.thirdcoastsailing.app.MenuIconView
import com.thirdcoastsailing.app.ui.theme.Alarm
import com.thirdcoastsailing.app.ui.theme.Foam
import com.thirdcoastsailing.app.ui.theme.Mist
import com.thirdcoastsailing.app.ui.theme.Navy
import com.thirdcoastsailing.app.ui.theme.NavyDeep
import com.thirdcoastsailing.app.ui.theme.NavyLight
import com.thirdcoastsailing.app.ui.theme.SignalOrange
import java.text.Normalizer
import kotlinx.coroutines.delay

/*
 * Garmin watch screen, opened from the menu's watch box: the paired watch or the Pair button, and the one-time
 * "Set up with Gadgetbridge" checklist (PROTOCOL.md 9, LINKTEST.md). Steps TCS can check tick themselves:
 * Gadgetbridge and its Internet Helper installed, Gadgetbridge allowed to use the helper, and "Your watch": which of
 * the phone's paired Bluetooth devices is the watch, since Gadgetbridge takes a message for a watch app only with the
 * watch's address. That needs "Nearby devices" (BLUETOOTH_CONNECT) on Android 12+; with exactly one Garmin watch among
 * the paired devices it is picked by itself, otherwise the user picks it. The three Gadgetbridge
 * switches can't be read from another app, so they are shown as where to find them, and tick with the watch test:
 * any request from the watch that reaches TCS proves the whole chain works.
 */

/** What TCS can check about the Gadgetbridge setup. */
object GbSetup {
    const val HELPER = "nodomain.freeyourgadget.internethelper"
    /** Internet Helper's runtime permission, which Gadgetbridge must be granted. */
    const val HELPER_PERMISSION = "nodomain.freeyourgadget.internethelper.INTERNET"
    const val GB_FDROID = "https://f-droid.org/packages/nodomain.freeyourgadget.gadgetbridge/"
    const val HELPER_FDROID = "https://f-droid.org/packages/nodomain.freeyourgadget.internethelper/"

    /** One of the phone's paired Bluetooth devices; `garmin` when its name is a Garmin watch model. */
    data class Bonded(val address: String, val name: String, val garmin: Boolean)

    data class State(val gbPackage: String?, val helper: Boolean, val helperAllowed: Boolean, val btAllowed: Boolean,
                     val bonded: List<Bonded>, val garminConnect: Boolean = false)

    fun check(c: Context): State {
        val pm = c.packageManager
        fun has(p: String) = runCatching { pm.getPackageInfo(p, 0); true }.getOrDefault(false)
        val gb = WatchLink.GB_PACKAGES.firstOrNull { has(it) }
        val allowed = gb != null && runCatching { pm.checkPermission(HELPER_PERMISSION, gb) == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return State(gb, has(HELPER), allowed, btAllowed(c), bonded(c), has(WatchLink.GARMIN_CONNECT))
    }

    /** Can TCS read the phone's paired Bluetooth devices? Android 12+ asks ("Nearby devices", BLUETOOTH_CONNECT). */
    fun btAllowed(c: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** The phone's paired Bluetooth devices, Garmin watches first. Empty without the permission or with Bluetooth off. */
    @SuppressLint("MissingPermission")
    fun bonded(c: Context): List<Bonded> {
        if (!btAllowed(c)) return emptyList()
        val devices = runCatching { c.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.toList() }.getOrNull()
            ?: return emptyList()
        return devices.mapNotNull { d ->
            runCatching { val n = d.name?.trim().orEmpty(); Bonded(d.address, n.ifEmpty { d.address }, looksGarmin(n)) }.getOrNull()
        }.sortedWith(compareBy({ !it.garmin }, { it.name.lowercase() }))
    }

    /** With exactly one paired device that looks like a Garmin watch, pick it. True when a watch is picked. */
    fun autoPick(c: Context): Boolean {
        if (WatchStore.gbDevice.isNotEmpty()) return true
        val g = bonded(c).filter { it.garmin }
        if (g.size != 1) return false
        WatchStore.saveGbDevice(g[0].address, g[0].name)
        return true
    }

    /** First words of Garmin watch model names, which are their Bluetooth names ("vívoactive 5", "Forerunner 265"). */
    private val GARMIN = setOf("garmin", "vivoactive", "forerunner", "fenix", "venu", "instinct", "epix", "enduro", "quatix",
        "marq", "descent", "tactix", "approach", "d2", "lily", "vivomove", "vivosmart", "vivofit", "bounce")

    /** Is this Bluetooth name a Garmin watch? Accents and case don't matter ("fēnix 7", "FENIX 7"). */
    fun looksGarmin(name: String?): Boolean {
        val n = Normalizer.normalize(name ?: return false, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
        return n.split(Regex("[^a-z0-9]+")).firstOrNull { it.isNotEmpty() } in GARMIN
    }
}

/**
 * Full-screen watch page: the watch, the setup steps and the watch test. `onPair` starts "Pair a watch"; the page
 * stays open, showing "Looking…" and then the Allow / Don't allow prompt with the watch's code (the chart's banner is
 * under this page).
 */
@Composable
fun WatchSetupScreen(onPair: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }          // re-check on return from F-Droid or Gadgetbridge
    val s = remember(tick) { GbSetup.check(context) }
    // just installed: start the link
    LaunchedEffect(s.gbPackage, s.garminConnect) { if (s.gbPackage != null || s.garminConnect) WatchLink.retry(context) }
    // exactly one Garmin watch among the phone's paired devices: picked by itself
    LaunchedEffect(s.btAllowed, s.bonded.size) { if (s.btAllowed) GbSetup.autoPick(context) }
    val reached = WatchStore.reachedMs
    val w = WatchStore.paired
    val now = remember(tick) { System.currentTimeMillis() }
    var choosing by remember { mutableStateOf(false) }                     // "Change" tapped under Your watch
    var btDenied by remember { mutableStateOf(false) }                     // Nearby devices refused for good
    val btPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { GbSetup.autoPick(context); tick++ }
        else btDenied = context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT) == false
    }

    fun start(i: Intent?) { if (i != null) runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    fun open(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    fun appInfo(pkg: String) = start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
    fun launch(pkg: String) = start(context.packageManager.getLaunchIntentForPackage(pkg))

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(NavyDeep).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MenuIconView(MenuIcon.WATCH, Modifier.size(32.dp))
                Text("Garmin watch", color = Foam, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(start = 12.dp))
                TextButton(onClick = onClose) { Text("Done", color = SignalOrange, fontSize = 16.sp) }
            }

            Card("Watch") {
                when {
                    w != null -> {
                        val connected = WatchLink.isConnected(w.watchId)
                        Text(w.label, color = Foam, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(if (connected) "connected" else "paired · the TCS watch app isn't open", color = if (connected) SignalOrange else Mist, fontSize = 13.sp)
                        Hint("To pair a different watch, hold the reset arrow beside this one in the menu.")
                    }
                    WatchLink.pairRequest != null -> WatchPairBanner()          // Allow / Don't allow, with the code
                    WatchLink.searching -> {
                        Text("Looking for a watch…", color = SignalOrange, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Hint("Open TCS on the watch. When it says hello, its code shows here: allow it if it matches the code on the watch.")
                        Pill("Stop looking") { WatchLink.stopPairing() }
                    }
                    else -> {
                        Text("No watch paired", color = Foam, fontSize = 15.sp)
                        if (reached == 0L) Hint("Do the steps below first.")
                        Pill("Pair a watch", strong = reached > 0L) { onPair() }
                    }
                }
            }

            if (s.gbPackage == null && s.garminConnect) Card("Garmin Connect") {
                Hint("Garmin Connect is on this phone and Gadgetbridge isn't. TCS will try to reach its watch app through Garmin " +
                    "Connect: open TCS on the watch and see whether the watch test below ticks. This hasn't been tested yet; the " +
                    "watch gets its data by asking every few seconds. If it doesn't work, use Gadgetbridge instead (below).")
            }

            Card("Set up with Gadgetbridge") {
                Hint("TCS talks to its watch app through Gadgetbridge, which your watch is already connected to. Do these once.")
                Step(1, "Gadgetbridge, with your watch connected", done = s.gbPackage != null) {
                    if (s.gbPackage == null) Link("Get Gadgetbridge on F-Droid") { open(GbSetup.GB_FDROID) }
                }
                val picked = WatchStore.gbDevice.isNotEmpty()
                Step(2, "Your watch", done = picked && !choosing) {
                    when {
                        picked && !choosing -> {
                            Text(WatchStore.gbDeviceName.ifEmpty { WatchStore.gbDevice }, color = Foam, fontSize = 13.sp)
                            Link("Change") { choosing = true }
                        }
                        !s.btAllowed -> {
                            Hint("Gadgetbridge needs to be told which of the phone's Bluetooth devices is your watch. For that, " +
                                "TCS needs Android's \"Nearby devices\" permission.")
                            if (btDenied) {
                                Hint("Android won't ask again: allow Nearby devices in TCS's app info, under Permissions.")
                                Link("Open TCS's app info") { appInfo(context.packageName) }
                            } else Link("Allow Nearby devices") { btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) }
                        }
                        s.bonded.isEmpty() -> Hint("No paired Bluetooth devices found. Check that Bluetooth is on and that your watch " +
                            "is connected in Gadgetbridge.")
                        else -> {
                            Hint("Which one is your watch?")
                            s.bonded.forEach { b ->
                                Choice(b.name, selected = b.address == WatchStore.gbDevice) {
                                    WatchStore.saveGbDevice(b.address, b.name); choosing = false
                                }
                            }
                        }
                    }
                }
                Step(3, "Gadgetbridge Internet Helper", done = s.helper) {
                    if (!s.helper) Link("Get Internet Helper on F-Droid") { open(GbSetup.HELPER_FDROID) }
                }
                Step(4, "Gadgetbridge allowed to use Internet Helper", done = s.helperAllowed) {
                    if (!s.helperAllowed && s.gbPackage != null) {
                        Hint("In Gadgetbridge's app info, Permissions: allow Internet Helper. Then force stop Gadgetbridge and open " +
                            "it again, so its Internet access settings appear.")
                        Link("Open Gadgetbridge's app info") { appInfo(s.gbPackage) }
                    }
                }
                Step(5, "Three switches in Gadgetbridge", done = reached > 0L) {
                    Hint("In Gadgetbridge, tap the gear on your watch, then:")
                    Bullet("Developer settings › Intent API › Allow messages to watch apps")
                    Bullet("Internet access › Allow Internet Access")
                    Bullet("Internet access › Firewall › add 127.0.0.1, set to Allow")
                    if (s.gbPackage != null) Link("Open Gadgetbridge") { launch(s.gbPackage) }
                }
                Step(6, "The TCS watch app, open on your watch", done = reached > 0L) {
                    Hint("Install it with Gadgetbridge (or over USB), then open it.")
                }
            }

            Card("Watch test") {
                val problem = WatchLink.status.problem
                when {
                    reached > 0L -> Text("✓ The watch reached TCS " +
                        DateUtils.getRelativeTimeSpanString(reached, now, DateUtils.MINUTE_IN_MILLIS) + ".",
                        color = SignalOrange, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    problem != null -> Text(problem, color = Alarm, fontSize = 14.sp)
                    else -> Text("Open TCS on the watch. This ticks when the watch reaches TCS.", color = Mist, fontSize = 14.sp)
                }
                if (reached > 0L && problem != null) Text(problem, color = Alarm, fontSize = 13.sp)
            }
        }
    }
}

/** A titled, rounded card, as on the About screen. */
@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Navy, RoundedCornerShape(12.dp)).border(1.dp, NavyLight, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title.uppercase(), color = SignalOrange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

/** One setup step: an orange tick when done, else its number, then the title and what to do. */
@Composable
private fun Step(n: Int, title: String, done: Boolean, content: @Composable () -> Unit) {
    Row(Modifier.padding(top = 6.dp)) {
        Box(
            Modifier.size(24.dp).then(if (done) Modifier.background(SignalOrange, CircleShape) else Modifier.border(1.5.dp, Mist, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { Text(if (done) "✓" else "$n", color = if (done) NavyDeep else Mist, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Foam, fontSize = 14.sp, fontWeight = if (done) FontWeight.Normal else FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = Mist, fontSize = 13.sp)

/** A bullet line; a long one wraps under its text, not under the bullet. */
@Composable
private fun Bullet(text: String) = Row(Modifier.padding(start = 4.dp)) {
    Text("•", color = Foam, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
    Text(text, color = Foam, fontSize = 13.sp, modifier = Modifier.weight(1f))
}

/** One device to pick: a ring, filled orange when it's the one picked, and its name. */
@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(18.dp).border(1.5.dp, if (selected) SignalOrange else Mist, CircleShape), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(10.dp).background(SignalOrange, CircleShape))
    }
    Text(text, color = Foam, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
}

/** The activity behind a (dialog's) context, to ask whether Android will still show a permission prompt. */
private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
private fun Link(text: String, onClick: () -> Unit) =
    Text("$text ›", color = SignalOrange, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp).clickable(onClick = onClick))

/** A rounded button: filled orange when it's the next thing to do. */
@Composable
private fun Pill(text: String, strong: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Text(text, color = if (strong) NavyDeep else SignalOrange, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp).then(if (strong) Modifier.background(SignalOrange, shape) else Modifier.border(1.5.dp, SignalOrange, shape))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp))
}
