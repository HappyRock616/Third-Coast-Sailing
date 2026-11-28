package com.thirdcoastsailing.app

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.thirdcoastsailing.app.celestial.AlmanacTables
import com.thirdcoastsailing.app.celestial.Check
import com.thirdcoastsailing.app.celestial.Coach
import com.thirdcoastsailing.app.celestial.DEFAULT_HEIGHT_OF_EYE_FT
import com.thirdcoastsailing.app.celestial.DailyPage
import com.thirdcoastsailing.app.celestial.EyePosition
import com.thirdcoastsailing.app.celestial.FieldKind
import com.thirdcoastsailing.app.celestial.Guidance
import com.thirdcoastsailing.app.celestial.LatLon
import com.thirdcoastsailing.app.celestial.Limb
import com.thirdcoastsailing.app.celestial.Shot
import com.thirdcoastsailing.app.celestial.SightCondition
import com.thirdcoastsailing.app.celestial.SightPlanner
import com.thirdcoastsailing.app.celestial.SightWork
import com.thirdcoastsailing.app.celestial.SkillLevel
import com.thirdcoastsailing.app.celestial.SkyBody
import com.thirdcoastsailing.app.celestial.Suggestion
import com.thirdcoastsailing.app.celestial.Twilight
import com.thirdcoastsailing.app.celestial.WorkLine
import com.thirdcoastsailing.app.celestial.Workbook
import com.thirdcoastsailing.app.celestial.WorkbookSight
import com.thirdcoastsailing.app.celestial.distanceNm
import com.thirdcoastsailing.app.celestial.formatLat
import com.thirdcoastsailing.app.celestial.formatLon
import com.thirdcoastsailing.app.celestial.kind
import com.thirdcoastsailing.app.celestial.Field as WbField
import com.thirdcoastsailing.app.celestial.BodyGuess
import com.thirdcoastsailing.app.celestial.BodyId
import com.thirdcoastsailing.app.celestial.FixWorking
import com.thirdcoastsailing.app.celestial.Severity
import com.thirdcoastsailing.app.celestial.SightQuality
import com.thirdcoastsailing.app.celestial.LatitudeSight
import com.thirdcoastsailing.app.celestial.SightReduction
import com.thirdcoastsailing.app.celestial.DEFAULT_HEIGHT_OF_EYE_FT
import com.thirdcoastsailing.app.celestial.norm180
import com.thirdcoastsailing.app.celestial.distanceNm
import com.thirdcoastsailing.app.celestial.bearing
import androidx.compose.ui.text.withStyle
import com.thirdcoastsailing.app.ui.theme.Alarm
import com.thirdcoastsailing.app.ui.theme.Caution
import com.thirdcoastsailing.app.ui.theme.Foam
import com.thirdcoastsailing.app.ui.theme.Mist
import com.thirdcoastsailing.app.ui.theme.Navy
import com.thirdcoastsailing.app.ui.theme.NavyDeep
import com.thirdcoastsailing.app.ui.theme.NavyLight
import com.thirdcoastsailing.app.ui.theme.SignalOrange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import kotlin.math.abs
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/*
 * Celestial navigation: Plan · Workbook · Almanac, plus the 3D star finder. Modes (remembered; Training · Show me first):
 *  Training  suggestions, the noon-Sun and Polaris lessons, the step-by-step sextant guide, "which body?" from the
 *            almanac (with the way you faced) and weak sights flagged at once. Works from GPS, openly.
 *            Show me (BEGINNER): the app fills in every value. Check me (INTERMEDIATE): you look each value up
 *            (or tap "Table ›" and pick it on the page); each is checked at once and can be shown.
 *  Navigator (ADVANCED) you identify the body and look up every value, working from your DR (which moves with the boat
 *            by GPS course and speed, like a log and compass); GPS stays hidden. "Check my working" shows the checks,
 *            "Compare with GPS" the error, both only when you ask.
 *  All modes: the same sight entry (MARK with the compass bearing, angle nudges, time-only shots), every equation with
 *  the sextant and table values in bold orange, a fix workbook bringing the bodies together, and the GPS comparison.
 *
 *  Plan      today's twilight times and (BEGINNER / INTERMEDIATE) what to shoot and when; BEGINNER also gets the
 *            sextant steps with pictures and tips. ADVANCED: times only.
 *  Workbook  one card per sight: MARK records the time and position, then type the sextant reading; the working is
 *            laid out line by line with each equation. BEGINNER: filled in, tap "From the almanac" to see where the
 *            numbers came from. INTERMEDIATE: filled in, with the almanac rows shown. ADVANCED: type every line
 *            yourself from the Almanac tab; wrong lines are outlined red, never corrected.
 *            Lines of position and the fix go on the chart; the reset arrow (↺) clears them.
 *  Almanac   printed-almanac style tables for any day: hourly GHA / Dec, stars, increments, dip, refraction.
 *
 * The star finder opens from "Sky" (top bar), from a sight card, or from a suggestion; ✕ or Back returns here.
 */

/**
 * Stand-in position (middle of Lake Michigan) used only so the screens can draw something when there is no GPS and
 * no DR typed in. Always shown with a notice that a DR is needed; never used silently.
 */
private val FALLBACK_POSITION = LatLon(44.0, -87.0)
private const val MB_PER_INHG = 33.8639        // millibars per inch of mercury
/** Largest index error accepted (arc-minutes); a sextant reading further off than this needs adjusting, not correcting. */
private const val MAX_INDEX_ERROR_MIN = 60.0

/** Check me / Navigator: a workbook line whose value is being picked from the almanac page `target`. */
private data class TablePick(val sightId: Long, val field: com.thirdcoastsailing.app.celestial.Field, val label: String, val target: AlmanacTarget)

/**
 * The value of a tapped almanac cell for a workbook line. Dip and refraction are printed as positive numbers but
 * are subtracted; a v or d correction takes the sign of its v or d.
 */
private fun pickedValue(p: TablePick, text: String, sight: com.thirdcoastsailing.app.celestial.WorkbookSight?): Double? {
    val v = Workbook.parse(text.replace("−", "-"), p.field.kind()) ?: return null
    return when (p.field) {
        WbField.DIP, WbField.REFRACTION -> -abs(v)
        WbField.D_CORR -> sight?.entries?.get(WbField.D)?.let { d -> if (d < 0) -abs(v) else abs(v) } ?: v
        WbField.V_CORR -> sight?.entries?.get(WbField.V)?.let { d -> if (d < 0) -abs(v) else abs(v) } ?: v
        else -> v
    }
}

/** Mode chips: the selected one filled orange, so the mode is plain to see. */
@Composable
private fun modeChip() = androidx.compose.material3.FilterChipDefaults.filterChipColors(
    selectedContainerColor = SignalOrange, selectedLabelColor = Navy, labelColor = Foam)

/** Worked numbers with the «sextant and table values» in bold orange, the rest as given. */
fun markedText(worked: String, base: Color = Mist): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        var i = 0
        while (i < worked.length) {
            val a = worked.indexOf('«', i)
            if (a < 0) { withStyle(androidx.compose.ui.text.SpanStyle(color = base)) { append(worked.substring(i)) }; break }
            withStyle(androidx.compose.ui.text.SpanStyle(color = base)) { append(worked.substring(i, a)) }
            val b = worked.indexOf('»', a).let { if (it < 0) worked.length else it }
            withStyle(androidx.compose.ui.text.SpanStyle(color = SignalOrange, fontWeight = FontWeight.Bold)) { append(worked.substring(a + 1, b)) }
            i = b + 1
        }
    }

/** Star finder request: which body to point at (BEGINNER arrow) and what a pick does. */
private data class FinderRequest(val target: SkyBody?, val forSightId: Long?, val pickToAdd: Boolean)

/**
 * The celestial trainer: Plan (suggested sights), Workbook (sights and the fix) and Almanac tabs.
 * @param gps the live fix, used as the assumed position and to compare with the celestial fix
 */
@Composable
fun CelestialScreen(store: CelestialStore, gps: BoatFix?, onClose: () -> Unit) {
    val st = store.state
    val set = st.settings
    val plot = rememberCelestialPlot(st)                                       // worked out off the main thread
    var tab by remember { mutableStateOf(1) }
    var finder by remember { mutableStateOf<FinderRequest?>(null) }
    var guide by remember { mutableStateOf<Pair<SkyBody, String?>?>(null) }      // body, preset / bearing note
    var bookTarget by remember { mutableStateOf<AlmanacTarget?>(null) }
    var pick by remember { mutableStateOf<TablePick?>(null) }                    // Check me / Navigator: a value being picked from the tables
    val gpsPos = gps?.let { LatLon(it.lat, it.lon) }
    // no GPS and no DR: the stand-in position, with a notice everywhere it is used
    val positionKnown = gpsPos != null || st.manualDr != null
    val position = gpsPos ?: st.manualDr ?: FALLBACK_POSITION

    // ---- save any change not yet written when the screen closes or the app goes to the background
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) store.flush() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); store.flush() }
    }

    Dialog(onDismissRequest = { if (finder != null) finder = null else if (guide != null) guide = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(NavyDeep)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                // ---- title bar: name, Sky (star finder), Done
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("Celestial", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Foam, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { finder = FinderRequest(null, null, pickToAdd = true) }) {
                        Text("★ Sky", color = SignalOrange)
                    }
                    TextButton(onClick = onClose) { Text("Done", color = SignalOrange, fontSize = 16.sp) }
                }
                val training = set.level != SkillLevel.ADVANCED
                Text(if (training) "Training · not for navigation" else "Navigator practice · not for navigation", color = NavyDeep,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(Caution, RoundedCornerShape(8.dp)).padding(vertical = 4.dp))
                // ---- mode (applies to every tab; the last choice is kept)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    FilterChip(selected = training, onClick = { if (!training) store.update { it.copy(settings = it.settings.copy(level = SkillLevel.BEGINNER)) } },
                        label = { Text("Training") }, colors = modeChip())
                    FilterChip(selected = !training, onClick = { store.update { it.copy(settings = it.settings.copy(level = SkillLevel.ADVANCED)) } },
                        label = { Text("Navigator") }, colors = modeChip())
                    if (!training) Text("from your DR · GPS hidden", color = Mist, fontSize = 12.sp)
                }
                if (training) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp)) {
                    FilterChip(selected = set.level == SkillLevel.BEGINNER, onClick = { store.update { it.copy(settings = it.settings.copy(level = SkillLevel.BEGINNER)) } },
                        label = { Text("Show me") }, colors = modeChip())
                    FilterChip(selected = set.level == SkillLevel.INTERMEDIATE, onClick = { store.update { it.copy(settings = it.settings.copy(level = SkillLevel.INTERMEDIATE)) } },
                        label = { Text("Check me") }, colors = modeChip())
                    Text(if (set.level == SkillLevel.BEGINNER) "values filled in and explained" else "you look them up, checked at once",
                        color = Mist, fontSize = 12.sp)
                }
                TabRow(selectedTabIndex = tab, containerColor = Navy, contentColor = SignalOrange) {
                    for ((i, t) in listOf("Plan", "Workbook", "Almanac").withIndex())
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, color = if (tab == i) SignalOrange else Mist) })
                }
                // on a tablet the pages stay readable: at most 900 dp wide, centred
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                    when (tab) {
                        0 -> PlanTab(set.level, position, gpsPos != null && set.level != SkillLevel.ADVANCED, positionKnown, set.heightOfEyeFt,
                            onFind = { b -> finder = FinderRequest(b, null, pickToAdd = false) },
                            onAdd = { b -> store.addSight(b); tab = 1 },
                            onGuide = { b, note -> guide = b to note })
                        1 -> WorkbookTab(store, plot, gps, position, gpsPos != null, positionKnown,
                            onFind = { b, id -> finder = FinderRequest(b, id, pickToAdd = false) },
                            onPickNew = { finder = FinderRequest(null, null, pickToAdd = true) },
                            onGuide = { b -> guide = b to presetNote(b, position) },
                            onAlmanac = { t -> bookTarget = t; pick = null; tab = 2 },
                            onPick = { p -> bookTarget = p.target; pick = p; tab = 2 })
                        else -> AlmanacBook(bookTarget, st.sights, pickLabel = pick?.label,
                            onPickCell = pick?.let { p -> { text: String ->
                                val v = pickedValue(p, text, st.sights.firstOrNull { it.id == p.sightId })
                                if (v != null) store.updateSight(p.sightId) { x -> x.copy(entries = x.entries + (p.field to v)) }
                                pick = null; tab = 1
                            } },
                            onCancelPick = { pick = null; tab = 1 })
                    }
                }
                }
            }

            // ---- sextant guide over the tabs; ✕ / Back come back here
            guide?.let { (b, note) ->
                SightGuide(b, includeIndexError = st.sights.none { it.shots.isNotEmpty() }, note = note, onClose = { guide = null })
            }

            // ---- star finder over everything; ✕ / Back come back here
            finder?.let { req ->
                // the arrow's body: the one the finder was opened for (any level); BEGINNER with none gets the next suggestion
                // (the planner takes a moment: worked out off the main thread, the arrow appears when it's ready)
                val beginnerTarget by produceState<SkyBody?>(req.target, req, set.level) {
                    value = req.target ?: if (set.level == SkillLevel.BEGINNER)
                        withContext(Dispatchers.Default) { nextSuggested(set.level, position) } else null
                }
                StarFinderScreen(
                    position = position, positionIsGps = gpsPos != null,
                    boatHeadingDeg = gps?.cogDeg?.toDouble(),
                    suggested = beginnerTarget,
                    pickLabel = if (req.forSightId != null) "Use" else "Add sight:",
                    onPick = { b ->
                        val id = req.forSightId
                        if (id != null) store.updateSight(id) { s -> if (s.shots.isEmpty()) s.copy(body = b, limb = com.thirdcoastsailing.app.celestial.defaultLimb(b)) else s }
                        else store.addSight(b)
                        finder = null; tab = 1
                    },
                    onClose = { finder = null },
                )
            }
        }
    }
}

/** The next suggested body from today's plan (the first one still ahead, else the last). */
private fun nextSuggested(level: SkillLevel, pos: LatLon): SkyBody? = runCatching {
    val g = Coach.guidance(level, pos, localDayStart(System.currentTimeMillis()))
    val now = System.currentTimeMillis()
    (g.suggestions.firstOrNull { it.target.timeMs >= now - 30 * 60_000L } ?: g.suggestions.lastOrNull())?.target?.body
}.getOrNull()

// ==================================================================== Plan

@Composable
private fun PlanTab(level: SkillLevel, pos: LatLon, isGps: Boolean, positionKnown: Boolean, heightOfEyeFt: Double,
                    onFind: (SkyBody) -> Unit, onAdd: (SkyBody) -> Unit, onGuide: (SkyBody, String?) -> Unit) {
    val day = localDayStart(System.currentTimeMillis())
    val key = "%.1f %.1f".format(pos.lat, pos.lon)
    val guidance by produceState<Guidance?>(null, level, key, day, heightOfEyeFt) {
        value = withContext(Dispatchers.Default) { runCatching { Coach.guidance(level, pos, day, heightOfEyeFt) }.getOrNull() }
    }
    val twilight by produceState<Twilight?>(null, key, day) {
        value = withContext(Dispatchers.Default) { runCatching { SightPlanner.twilight(pos, day) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (level == SkillLevel.ADVANCED) Text("Today · times for your area (GPS position hidden in Navigator)", color = Mist, fontSize = 13.sp)
        else Text("Today at ${formatLat(pos.lat)} ${formatLon(pos.lon)}${if (isGps) " (GPS)" else ""}", color = Mist, fontSize = 13.sp)
        if (!positionKnown) NoPositionNotice()
        Card {
            Text("Sun and twilight (local time)", color = Foam, fontWeight = FontWeight.Bold)
            val t = twilight
            if (t == null) Text("Working…", color = Mist)
            else for ((name, ms) in listOf("Nautical dawn" to t.nauticalDawn, "Civil dawn" to t.civilDawn, "Sunrise" to t.sunrise,
                "Noon (Sun highest)" to t.localApparentNoon, "Sunset" to t.sunset, "Civil dusk" to t.civilDusk, "Nautical dusk" to t.nauticalDusk))
                KeyValue(name, ms?.let { hhmm(it) } ?: "—")
            Text("Star sights: between civil and nautical twilight, when stars and a sharp horizon are both visible.",
                color = Mist, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (level == SkillLevel.ADVANCED) {
            Text("Navigator: no suggestions. Plan from the Almanac tab and your own judgement.", color = Mist, fontSize = 13.sp)
            return@Column
        }
        // ---- the two easiest sights first: latitude from the noon Sun and from Polaris
        LessonsCard(pos, twilight, level, onFind, onAdd, onGuide)
        val g = guidance
        if (g == null) { Text("Planning today's sights…", color = Mist); return@Column }
        if (g.suggestions.isEmpty()) Text("No good sights found for today here.", color = Mist)
        for (s in g.suggestions) SuggestionCard(s, level, onFind, onAdd, onGuide)
        if (g.tips.isNotEmpty()) Card {
            Text("Tips", color = Foam, fontWeight = FontWeight.Bold)
            for (t in g.tips) Text("• $t", color = Mist, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** One suggested sight: time, body, preset altitude and bearing, with Find in sky, Add to workbook and the how-to guide. */
@Composable
private fun SuggestionCard(s: Suggestion, level: SkillLevel, onFind: (SkyBody) -> Unit, onAdd: (SkyBody) -> Unit,
                           onGuide: (SkyBody, String?) -> Unit) {
    Card {
        Text(hhmm(s.target.timeMs), color = SignalOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(s.headline, color = Foam, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { onFind(s.target.body) }) { Text("Find in sky", color = SignalOrange) }
            OutlinedButton(onClick = { onAdd(s.target.body) }) { Text("Add to workbook", color = SignalOrange) }
        }
        // Training: the step-by-step guide, one step per screen
        if (level != SkillLevel.ADVANCED) TextButton(onClick = {
            onGuide(s.target.body, "preset %.0f°, face %03.0f° %s".format(s.target.altitudeDeg, s.target.azimuthDeg, Coach.compassPoint(s.target.azimuthDeg)))
        }) { Text("How to take this sight ›", color = SignalOrange) }
    }
}

/**
 * Training, top of the Plan: the noon Sun and Polaris. Both give latitude with simple arithmetic and no assumed
 * position, so they are the usual first sights. Times and altitudes from the almanac for today here.
 */
@Composable
private fun LessonsCard(pos: LatLon, t: Twilight?, level: SkillLevel, onFind: (SkyBody) -> Unit, onAdd: (SkyBody) -> Unit,
                        onGuide: (SkyBody, String?) -> Unit) {
    val polaris = remember { SkyBody.byName("Polaris") }
    val key = "%.1f %.1f".format(pos.lat, pos.lon)
    val noonAlt by produceState<Double?>(null, key, t?.localApparentNoon) {
        value = t?.localApparentNoon?.let { lan -> withContext(Dispatchers.Default) { runCatching { SightReduction.altAz(SkyBody.Sun, pos, lan).hcDeg }.getOrNull() } }
    }
    val polarisAlt by produceState<Double?>(null, key, t?.civilDusk) {
        val at = t?.civilDusk ?: System.currentTimeMillis()
        value = polaris?.let { b -> withContext(Dispatchers.Default) { runCatching { SightReduction.altAz(b, pos, at).hcDeg }.getOrNull() } }
    }
    Card {
        Text("Start here: two latitude sights", color = Foam, fontWeight = FontWeight.Bold)
        Text("Each gives your latitude with simple arithmetic. Learn these before full star fixes.", color = Mist, fontSize = 12.sp)
        Text("Lesson 1 · Noon Sun", color = SignalOrange, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        val lan = t?.localApparentNoon
        Text(if (lan == null) "Working…" else "At ${hhmm(lan)} the Sun is at its highest, due south" +
            (noonAlt?.let { ", about %.0f° up".format(it) } ?: "") + ". Take shots for a few minutes either side; the workbook " +
            "works latitude = Dec + (90° − Ho).", color = Foam, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onAdd(SkyBody.Sun) }) { Text("Add the Sun", color = SignalOrange) }
            if (level == SkillLevel.BEGINNER || level == SkillLevel.INTERMEDIATE) TextButton(onClick = {
                onGuide(SkyBody.Sun, "noon: face due south" + (noonAlt?.let { ", preset %.0f°".format(it) } ?: ""))
            }) { Text("How to ›", color = SignalOrange) }
        }
        if (polaris != null) {
            Text("Lesson 2 · Polaris", color = SignalOrange, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text("The North Star sits within a degree of the pole, so its altitude is about your latitude" +
                (polarisAlt?.let { " (about %.0f°, due north)".format(it) } ?: "") + ". Shoot it in evening twilight" +
                (if (t?.civilDusk != null && t.nauticalDusk != null) ", ${hhmm(t.civilDusk)}–${hhmm(t.nauticalDusk)}" else "") + ".",
                color = Foam, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAdd(polaris) }) { Text("Add Polaris", color = SignalOrange) }
                OutlinedButton(onClick = { onFind(polaris) }) { Text("Find in sky", color = SignalOrange) }
                TextButton(onClick = { onGuide(polaris, "face due north" + (polarisAlt?.let { ", preset %.0f°".format(it) } ?: "")) }) {
                    Text("How to ›", color = SignalOrange)
                }
            }
        }
    }
}

/** "preset 32°, face 140° SE" for a body right now (for the guide's heading). */
private fun presetNote(b: SkyBody, pos: LatLon): String? = runCatching {
    val h = com.thirdcoastsailing.app.celestial.SightReduction.altAz(b, pos, System.currentTimeMillis())
    if (h.hcDeg < 0) "below the horizon now" else "now about %.0f°, face %03.0f° %s".format(h.hcDeg, h.znDeg, Coach.compassPoint(h.znDeg))
}.getOrNull()

// ==================================================================== Workbook

@Composable
private fun WorkbookTab(store: CelestialStore, plot: CelestialPlot?, gps: BoatFix?, position: LatLon, isGps: Boolean, positionKnown: Boolean,
                        onFind: (SkyBody, Long) -> Unit, onPickNew: () -> Unit,
                        onGuide: (SkyBody) -> Unit, onAlmanac: (AlmanacTarget) -> Unit, onPick: (TablePick) -> Unit) {
    val st = store.state
    val set = st.settings
    var confirmClear by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Int?>(null) }              // index of a saved fix's workbook; null = current
    var pickMenu by remember { mutableStateOf(false) }
    val typed = remember { mutableStateMapOf<String, String>() }        // what's in each text box (sight:field)
    // DR typed in: kept here until both latitude and longitude read correctly, then saved together
    var drLat by remember { mutableStateOf(st.manualDr?.lat) }
    var drLon by remember { mutableStateOf(st.manualDr?.lon) }
    val navigator = set.level == SkillLevel.ADVANCED
    val gpsHere = gps?.let { LatLon(it.lat, it.lon) }
    // the DR is kept with the GPS position at the moment it was set, and moves with the boat from there
    fun saveDr() { val la = drLat; val lo = drLon; if (la != null && lo != null) store.update { it.copy(manualDr = LatLon(la, lo), drAnchor = gpsHere) } }
    /** The DR now: the typed DR moved by the boat's GPS track since it was set (or as typed, without GPS). */
    fun drNow(): LatLon? {
        val dr = st.manualDr ?: return null
        val a = st.drAnchor; val g = gpsHere
        return if (a != null && g != null) LatLon((dr.lat + g.lat - a.lat).coerceIn(-89.9, 89.9), norm180(dr.lon + g.lon - a.lon)) else dr
    }
    // Navigator: the GPS comparison stays hidden until asked for (per fix)
    var revealed by remember(plot?.fix?.timeMs) { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ---- which workbook: the current one, or a saved fix's (by fix time); ↺ clears everything
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { pickMenu = true }) {
                    Text("Workbook: " + (viewing?.let { st.saved.getOrNull(it) }?.let { "Fix ${fixLabel(it.timeMs)}" } ?: "Current") + "  ▾", color = Foam)
                }
                DropdownMenu(expanded = pickMenu, onDismissRequest = { pickMenu = false }) {
                    DropdownMenuItem(text = { Text("Current", fontWeight = if (viewing == null) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { pickMenu = false; viewing = null })
                    for (i in st.saved.indices.reversed()) DropdownMenuItem(
                        text = { Text("Fix ${fixLabel(st.saved[i].timeMs)}", fontWeight = if (viewing == i) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { pickMenu = false; viewing = i })
                }
            }
            // ↺ appears once anything is entered: clears the sights, saved fixes and the fix log on the chart
            if (st.sights.isNotEmpty() || st.saved.isNotEmpty()) TextButton(onClick = { confirmClear = true }) {
                Text("↺", color = SignalOrange, fontSize = 24.sp)
            }
        }

        // ---- a saved fix's workbook: read-only
        val v = viewing?.takeIf { it < st.saved.size }                    // gone if everything was cleared
        if (v != null) {
            val f = st.saved[v]
            // worked again off the main thread
            val sp by produceState<CelestialPlot?>(null, f) { value = withContext(Dispatchers.Default) { runCatching { savedPlot(f) }.getOrNull() } }
            Text("Saved ${fixLabel(f.timeMs)} · ${f.settings.level.title} · eye ${"%.0f".format(f.settings.heightOfEyeFt)} ft · read-only", color = Mist, fontSize = 12.sp)
            val spv = sp
            if (spv == null) { Text("Working…", color = Mist); return@Column }
            for (w in spv.works) SightCard(w, f.settings.level, gps, position, store, typed, onFind, onGuide, onAlmanac, onPick,
                f.settings.heightOfEyeFt, readOnly = true, drNow = { null }, hideGps = false)
            FixWorkbookCard(spv, truthAt(spv))
            FixCard(spv, gps = null, onSave = null, training = f.settings.level != SkillLevel.ADVANCED, revealed = true)
            Spacer(Modifier.height(40.dp))
            return@Column
        }

        // ---- settings for every sight
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sight settings", color = Foam, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            if (set.level == SkillLevel.BEGINNER) EyeDropdown(set.heightOfEyeFt) { h ->
                store.update { it.copy(settings = it.settings.copy(heightOfEyeFt = h)) }
            } else NumberBox("Height of eye (ft)", "%.0f".format(set.heightOfEyeFt), "hoe") { t ->
                t.toDoubleOrNull()?.takeIf { it in 0.0..200.0 }?.let { h -> store.update { it.copy(settings = it.settings.copy(heightOfEyeFt = h)) } }
            }
            NumberBox("Index error (′, + on the arc, − off)", if (set.indexErrorMin == 0.0) "0" else "%+.1f".format(set.indexErrorMin), "ie") { t ->
                t.replace("−", "-").toDoubleOrNull()?.takeIf { it.isFinite() && abs(it) <= MAX_INDEX_ERROR_MIN }?.let { v -> store.update { it.copy(settings = it.settings.copy(indexErrorMin = v)) } }
            }
            // air temperature and pressure change refraction a little (mostly for low sights); not at Beginner level
            if (set.level != SkillLevel.BEGINNER) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    NumberBox("Air temp (°F)", "%.0f".format(set.temperatureC * 9.0 / 5.0 + 32.0), "temp") { t ->
                        t.toDoubleOrNull()?.takeIf { it in -40.0..120.0 }?.let { f ->
                            store.update { it.copy(settings = it.settings.copy(temperatureC = (f - 32.0) * 5.0 / 9.0)) }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    NumberBox("Pressure (inHg)", "%.2f".format(set.pressureMb / MB_PER_INHG), "press") { t ->
                        t.toDoubleOrNull()?.takeIf { it in 27.0..32.0 }?.let { p ->
                            store.update { it.copy(settings = it.settings.copy(pressureMb = p * MB_PER_INHG)) }
                        }
                    }
                }
            }
            // the phone clock against GPS time: 4 s of clock error moves a fix up to 1 nm
            gps?.let { clockOffsetMs(it) }?.takeIf { abs(it) >= 1000 }?.let { off ->
                Text("Phone clock is %.1f s %s than GPS time: every 4 s moves the fix up to 1 nm. Set the clock to network/GPS time."
                    .format(abs(off) / 1000.0, if (off < 0) "faster" else "slower"), color = Caution, fontSize = 12.sp)
            }
            if (!navigator && set.indexErrorMin == 0.0 && set.heightOfEyeFt == DEFAULT_HEIGHT_OF_EYE_FT)
                Text("Before shooting: measure your index error (Guide, step 1) and set your height of eye.", color = Mist, fontSize = 12.sp)
            if (navigator) {
                Text("Navigator works from your DR (dead reckoning), as without GPS. Type it from your plot, or start from GPS rounded to " +
                    "10′ (a few miles off, like a real DR). It then moves with the boat by GPS course and speed, like a log and compass. " +
                    "The GPS position stays hidden until you compare.", color = Mist, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        NumberBox("DR lat (43 04.0N)", st.manualDr?.let { Workbook.format(it.lat, FieldKind.LAT) } ?: "", "drlat", numeric = false) { t ->
                            drLat = Workbook.parse(t, FieldKind.LAT); saveDr()
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        NumberBox("DR lon (87 03.5W)", st.manualDr?.let { Workbook.format(it.lon, FieldKind.LON) } ?: "", "drlon", numeric = false) { t ->
                            drLon = Workbook.parse(t, FieldKind.LON); saveDr()
                        }
                    }
                }
                if (gpsHere != null) TextButton(onClick = {
                    val r = LatLon(Math.round(gpsHere.lat * 6.0) / 6.0, Math.round(gpsHere.lon * 6.0) / 6.0)
                    drLat = r.lat; drLon = r.lon
                    store.update { it.copy(manualDr = r, drAnchor = gpsHere) }
                }) { Text("DR from GPS, rounded to 10′", color = SignalOrange) }
                drNow()?.let { Text("DR now: ${formatLat(it.lat)} ${formatLon(it.lon)}", color = Foam, fontSize = 12.sp) }
                    ?: Text("Set a DR to start taking sights.", color = Caution, fontSize = 12.sp)
            } else if (!isGps) {
                if (!positionKnown) NoPositionNotice()
                else Text("No GPS: using your typed DR position", color = Mist, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        NumberBox("DR lat (43 04.0N)", st.manualDr?.let { Workbook.format(it.lat, FieldKind.LAT) } ?: "", "drlat", numeric = false) { t ->
                            drLat = Workbook.parse(t, FieldKind.LAT); saveDr()
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        NumberBox("DR lon (87 03.5W)", st.manualDr?.let { Workbook.format(it.lon, FieldKind.LON) } ?: "", "drlon", numeric = false) { t ->
                            drLon = Workbook.parse(t, FieldKind.LON); saveDr()
                        }
                    }
                }
            } else Text("Position from GPS: ${formatLat(position.lat)} ${formatLon(position.lon)}", color = Mist, fontSize = 12.sp)
        }

        // ---- the sights
        if (st.sights.isEmpty()) Text(
            when (set.level) {
                SkillLevel.BEGINNER -> "Add a sight to start: pick one from the Plan tab, tap ★ Sky and touch a star, or use + Add sight."
                else -> "No sights yet. + Add sight, or ★ Sky to pick a body."
            }, color = Mist, fontSize = 13.sp)
        if (plot == null && st.sights.isNotEmpty()) Text("Working…", color = Mist)
        for (w in plot?.works.orEmpty()) SightCard(w, set.level, gps, position, store, typed, onFind, onGuide, onAlmanac, onPick,
            set.heightOfEyeFt, positionKnown = positionKnown, drNow = ::drNow, hideGps = navigator && !revealed)

        // ---- add a sight
        Box {
            Button(onClick = { addMenu = true }, colors = ButtonDefaults.buttonColors(containerColor = SignalOrange, contentColor = Navy)) {
                Text("+ Add sight", fontWeight = FontWeight.Bold)
            }
            DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                DropdownMenuItem(text = { Text("Pick in the sky…") }, onClick = { addMenu = false; onPickNew() })
                for (b in listOf(SkyBody.Sun, SkyBody.Moon) + SkyBody.planets + SkyBody.stars.sortedBy { it.name })
                    DropdownMenuItem(text = { Text(b.name) }, onClick = { addMenu = false; store.addSight(b) })
            }
        }

        // ---- result; Save fix keeps it in the log and starts a fresh workbook
        if (plot != null) FixWorkbookCard(plot, if (navigator && !revealed) null else truthAt(plot))
        if (plot != null) FixCard(plot, if (navigator && !revealed) null else gps, onSave = { store.saveFix(); typed.clear() },
            training = !navigator, revealed = !navigator || revealed, onReveal = { revealed = true })
        Spacer(Modifier.height(40.dp))
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear everything?") },
        text = { Text("This removes the current sights, every saved fix and its workbook, and the fix log from the chart.") },
        confirmButton = { TextButton(onClick = { store.clearAll(); typed.clear(); viewing = null; confirmClear = false }) { Text("Clear", color = SignalOrange) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

/** BEGINNER: where you stand, instead of a number. */
@Composable
private fun EyeDropdown(current: Double, onPick: (Double) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val match = EyePosition.entries.firstOrNull { it.heightFt == current }
    Box(Modifier.padding(top = 4.dp)) {
        OutlinedButton(onClick = { open = true }) {
            Text("Eye height: " + (match?.let { "${it.title} (${it.heightFt.toInt()} ft)" } ?: "%.0f ft".format(current)) + "  ▾", color = Foam)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (p in EyePosition.entries) DropdownMenuItem(
                text = { Text("${p.title} · ${p.heightFt.toInt()} ft") },
                onClick = { open = false; onPick(p.heightFt) })
        }
    }
}

/**
 * One workbook sight: its shots, the worked reduction (shown according to the skill level) and its line of position.
 * @param typed text being typed in the number boxes, kept across recompositions
 * @param readOnly true for a saved fix in the trip log
 */
@Composable
private fun SightCard(w: SightWork, level: SkillLevel, gps: BoatFix?, position: LatLon, store: CelestialStore,
                      typed: MutableMap<String, String>, onFind: (SkyBody, Long) -> Unit,
                      onGuide: (SkyBody) -> Unit, onAlmanac: (AlmanacTarget) -> Unit, onPick: (TablePick) -> Unit,
                      heightOfEyeFt: Double, readOnly: Boolean = false, positionKnown: Boolean = true,
                      drNow: () -> LatLon? = { null }, hideGps: Boolean = false) {
    val s = w.sight
    val training = level != SkillLevel.ADVANCED
    var showExtract by remember(s.id) { mutableStateOf(false) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.body.name, color = Foam, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!readOnly) {
                if (level != SkillLevel.ADVANCED) TextButton(onClick = { onGuide(s.body) }) { Text("Guide", color = SignalOrange) }
                TextButton(onClick = { onFind(s.body, s.id) }) { Text("★ Find", color = SignalOrange) }
                TextButton(onClick = { store.removeSight(s.id) }) { Text("Remove", color = Mist, fontSize = 12.sp) }
            }
        }
        if (readOnly && s.limb != Limb.CENTER) Text(if (s.limb == Limb.LOWER) "Lower limb" else "Upper limb", color = Mist, fontSize = 12.sp)
        if (level != SkillLevel.BEGINNER) {
            if (readOnly) Text("Conditions: ${s.condition.title}", color = Mist, fontSize = 12.sp)
            else ConditionDropdown(s.condition) { c -> store.updateSight(s.id) { it.copy(condition = c) } }
        }
        if (!readOnly && (s.body == SkyBody.Sun || s.body == SkyBody.Moon)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in listOf(Limb.LOWER, Limb.UPPER)) FilterChip(selected = s.limb == l,
                onClick = { store.updateSight(s.id) { it.copy(limb = l) } },
                label = { Text(if (l == Limb.LOWER) "Lower limb" else "Upper limb") })
        }

        // ---- shots taken: time, sextant reading, kept (✓) or dropped (struck through, with why)
        val valid = s.shots.filter { it.hsDeg.isFinite() }
        val kept = w.kept                                           // checked against the body's own rate in Workbook.work
        val res = w.residuals
        for ((i, sh) in s.shots.withIndex()) {
            val vi = valid.indexOf(sh)
            val used = vi >= 0 && sh in kept
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = Mist, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                val strike = if (used) TextDecoration.None else TextDecoration.LineThrough
                Text(hhmmss(sh.timeMs), color = if (used) Foam else Mist, fontFamily = FontFamily.Monospace, fontSize = 14.sp,
                    textDecoration = strike, modifier = Modifier.width(92.dp))
                if (sh.hsDeg.isNaN() && !readOnly) Box(Modifier.weight(1f)) {
                    // a time-only shot (as on the watch): type its angle when you have it
                    val k = "${s.id}:late:${sh.timeMs}"
                    TypedBox("angle", typed[k] ?: "", Check.AUTO) { t ->
                        typed[k] = t
                        Workbook.parse(t, FieldKind.ALTITUDE)?.takeIf { it in 0.0..90.0 }?.let { hs ->
                            store.updateSight(s.id) { x -> x.copy(shots = x.shots.map { if (it.timeMs == sh.timeMs && it.hsDeg.isNaN()) it.copy(hsDeg = hs) else it }) }
                            typed.remove(k)
                        }
                    }
                }
                else Text(if (sh.hsDeg.isNaN()) "—" else Workbook.format(sh.hsDeg, FieldKind.ALTITUDE), color = if (used) Foam else Mist,
                    fontFamily = FontFamily.Monospace, fontSize = 14.sp, textDecoration = strike, modifier = Modifier.weight(1f))
                if (used) Text("✓", color = Color(0xFF6FCF97), fontWeight = FontWeight.Bold)
                if (!readOnly) TextButton(onClick = { store.updateSight(s.id) { x -> x.copy(shots = x.shots.filterIndexed { j, _ -> j != i }) } }) {
                    Text("✕", color = Mist)
                }
            }
            val r = if (vi >= 0) res.getOrNull(vi) else null
            if (!used && r != null) Text(Workbook.dropNote(r), color = Alarm, fontSize = 12.sp, modifier = Modifier.padding(start = 22.dp))
        }

        // ---- altitude against time with the trend line (as on the watch): off-trend shots in red
        if (valid.size >= 2) ShotTrend(valid, kept, Modifier.fillMaxWidth().height(70.dp).padding(top = 4.dp))

        // ---- the next shot, always ready: MARK TIME writes the time into its box; either box can be typed
        if (!readOnly) NextShot(s, typed, gps, position, store, beginner = level == SkillLevel.BEGINNER, positionKnown = positionKnown,
            navigator = level == SkillLevel.ADVANCED, drNow = drNow)

        // ---- Training: which body was it? (from the almanac, bodies visible at that time of day), and quality flags
        val guess by produceState<BodyGuess?>(null, valid, heightOfEyeFt, training) {
            value = if (!training || valid.isEmpty()) null
            else withContext(Dispatchers.Default) { runCatching { BodyId.guess(valid, heightOfEyeFt) }.getOrNull() }
        }
        if (training) guess?.let { g -> BodyGuessBox(g, s.body, onUse = if (readOnly) null else { b ->
            store.updateSight(s.id) { it.copy(body = b, limb = com.thirdcoastsailing.app.celestial.defaultLimb(b)) }
        }) }
        if (training) for (q in SightQuality.sight(w, guess?.best)) Text("⚠ " + q.text,
            color = if (q.severity == Severity.WARN) Caution else Mist, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))

        val shot = w.shot ?: return@Card
        Text("Using ${w.shotsUsed} of ${valid.size} shots: ${hhmmss(shot.timeMs)} (UT ${utc(shot.timeMs)}), Hs ${Workbook.format(shot.hsDeg, FieldKind.ALTITUDE)}",
            color = Mist, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        // ---- where the almanac numbers came from, and a way into the book at that page
        val bookTarget = almanacTarget(s.body, shot.timeMs, com.thirdcoastsailing.app.celestial.Field.GHA_HOUR)
        when (level) {
            SkillLevel.BEGINNER -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showExtract = !showExtract }, modifier = Modifier.weight(1f)) {
                        Text(if (showExtract) "From the almanac ▴" else "From the almanac ▾", color = SignalOrange)
                    }
                    if (showExtract && bookTarget != null) TextButton(onClick = { onAlmanac(bookTarget) }) { Text("Open the page ›", color = SignalOrange) }
                }
                if (showExtract) Extract(w)
            }
            SkillLevel.INTERMEDIATE -> Text("Look each value up: \"Table ›\" opens the page, tap the value. Each line is checked as you go.",
                color = Mist, fontSize = 12.sp)
            SkillLevel.ADVANCED -> Text("Look each value up (\"Table ›\" opens the page). \"Check my working\" shows which lines are right.",
                color = Mist, fontSize = 12.sp)
        }
        HorizontalDivider(color = NavyLight, modifier = Modifier.padding(vertical = 6.dp))

        // ---- the working, line by line. Check me: each line checked at once, its numbers shown once right.
        // Navigator: the checks and numbers only after "Check my working".
        val complete = w.lines.all { it.value != null }
        val reveal = level == SkillLevel.INTERMEDIATE || s.checked || readOnly
        Text(androidx.compose.ui.text.buildAnnotatedString {
            withStyle(androidx.compose.ui.text.SpanStyle(color = SignalOrange, fontWeight = FontWeight.Bold)) { append("Orange") }
            append(": read from the sextant or the almanac tables")
        }, color = Mist, fontSize = 12.sp)
        for (line in w.lines) WorkRow(s, line, level, store, typed, readOnly,
            onAlmanac = if (level != SkillLevel.BEGINNER) null else almanacTarget(s.body, shot.timeMs, line.field)?.let { t -> { onAlmanac(t) } },
            onTable = if (level == SkillLevel.BEGINNER || readOnly || !pickable(s.body, line.field)) null
                else almanacTarget(s.body, shot.timeMs, line.field)?.let { t -> { onPick(TablePick(s.id, line.field, "${line.label} (${s.body.name})", t)) } },
            showWorked = when (level) {
                SkillLevel.BEGINNER -> true
                SkillLevel.INTERMEDIATE -> line.check == Check.OK || readOnly
                SkillLevel.ADVANCED -> s.checked || readOnly
            },
            reveal = reveal,
            onShow = if (level == SkillLevel.INTERMEDIATE && !readOnly) { {
                typed.remove("${s.id}:${line.field.name}")
                store.updateSight(s.id) { x -> x.copy(entries = x.entries + (line.field to line.expected)) }
            } } else null)
        // Navigator: the checks only when asked
        if (level == SkillLevel.ADVANCED && !readOnly) {
            if (!s.checked) OutlinedButton(onClick = { store.updateSight(s.id) { it.copy(checked = true) } }, enabled = s.entries.isNotEmpty()) {
                Text("Check my working", color = SignalOrange)
            } else {
                val wrong = w.lines.count { it.check == Check.WRONG }; val empty = w.lines.count { it.value == null }
                Text(when {
                    wrong == 0 && empty == 0 -> "Every line is right ✓"
                    wrong == 0 -> "Right so far ✓ · $empty line${if (empty > 1) "s" else ""} to go"
                    else -> "$wrong line${if (wrong > 1) "s are" else " is"} wrong (struck through). Later lines are checked from your own numbers."
                }, color = if (wrong == 0) Color(0xFF6FCF97) else Alarm, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        // ---- the noon Sun or Polaris: latitude straight from this sight
        if (level == SkillLevel.BEGINNER || complete) LatitudeSight.of(w)?.let { r -> LatitudeBox(r, if (hideGps) null else shot.truth ?: shot.dr.takeIf { shot.gps }) }

        // ---- the line of position: a small plot to teach plotting; tap for the large, labeled one
        val lop = w.lop
        if (lop != null) {
            val course = plotCourse(s.shots.filter { !it.hsDeg.isNaN() }, if (readOnly || hideGps) null else gps)
            var big by remember(s.id) { mutableStateOf(false) }
            LopInsetRow(lop, course, onEnlarge = { big = true })
            if (lop.drMissNm > Workbook.WARN_MISS_NM) Text("This line passes %.0f nm from your %s position: check the time, the reading and the %s."
                .format(lop.drMissNm, if (lop.drIsGps) "GPS" else "DR", if (lop.drIsGps) "body" else "DR"), color = Alarm, fontSize = 12.sp)
            if (big) LopPlotDialog(lop, course, onClose = { big = false })
        }
        else if (level != SkillLevel.BEGINNER) Text("Fill in every line to plot this sight.", color = Mist, fontSize = 12.sp)
    }
}

/**
 * The next shot's entry, always shown under the shots taken: "Shot n", a large MARK TIME · SHOT n button that writes
 * the time (to the second) into the time box, the time box and the angle box (either can be typed by hand), and
 * Enter ✓ to save the shot. After Enter the boxes clear for the next shot.
 */
@Composable
private fun NextShot(s: WorkbookSight, typed: MutableMap<String, String>, gps: BoatFix?, position: LatLon,
                     store: CelestialStore, beginner: Boolean, positionKnown: Boolean = true,
                     navigator: Boolean = false, drNow: () -> LatLon? = { null }) {
    val compass = rememberPhoneHeading(gps)                                    // the phone's top edge, true
    val kBrg = "${s.id}:next:brg"
    val brg = typed[kBrg]?.toDoubleOrNull()
    val n = s.shots.size + 1
    val kTime = "${s.id}:next:time"; val kHs = "${s.id}:next:hs"; val kMs = "${s.id}:next:ms"
    val timeText = typed[kTime] ?: ""
    val hsText = typed[kHs] ?: ""
    val markedMs = typed[kMs]?.toLongOrNull()
    var problem by remember(s.id, n) { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).background(Navy, RoundedCornerShape(14.dp))
            .border(2.dp, SignalOrange, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Shot $n", color = SignalOrange, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("  MARK TIME fills the time; either box can be typed", color = Mist, fontSize = 12.sp)
        }
        if (navigator && drNow() == null) Text("Set your DR in Sight settings first: Navigator works from it.", color = Alarm, fontSize = 12.sp)
        else if (!navigator && gps == null && !positionKnown) Text("No GPS and no DR: shots taken now are worked from a stand-in position (Lake Michigan). Type your DR position in Sight settings first.",
            color = Alarm, fontSize = 12.sp)
        if (beginner && s.shots.isEmpty()) Text(
            "Tap MARK TIME the instant ${when (s.body.kind) { com.thirdcoastsailing.app.celestial.BodyKind.STAR -> "the star"; com.thirdcoastsailing.app.celestial.BodyKind.PLANET -> s.body.name; else -> "the " + s.body.name }} touches the horizon, then type the sextant reading (degrees and minutes, e.g. 38 25.8). Take 3 to 5.",
            color = Mist, fontSize = 12.sp)
        Button(
            onClick = {
                val now = System.currentTimeMillis()
                typed[kMs] = now.toString(); typed[kTime] = hhmmss(now); problem = ""
                // the boat's position at the mark, not when Enter is pressed (a running fix advances shots by it):
                // GPS in Training, the DR in Navigator (with the GPS kept aside for the comparison after the fix)
                val at = if (navigator) drNow() else gps?.let { LatLon(it.lat, it.lon) }
                if (at != null) { typed["${s.id}:next:lat"] = at.lat.toString(); typed["${s.id}:next:lon"] = at.lon.toString() }
                else { typed.remove("${s.id}:next:lat"); typed.remove("${s.id}:next:lon") }
                if (gps != null) { typed["${s.id}:next:tlat"] = gps.lat.toString(); typed["${s.id}:next:tlon"] = gps.lon.toString() }
                else { typed.remove("${s.id}:next:tlat"); typed.remove("${s.id}:next:tlon") }
                // which way you faced: the phone's compass at the mark (change it with the compass points below)
                compass?.let { typed[kBrg] = it.toString() }
            },
            enabled = !navigator || drNow() != null,
            colors = if (markedMs == null) ButtonDefaults.buttonColors(containerColor = SignalOrange, contentColor = Navy)
            else ButtonDefaults.outlinedButtonColors(contentColor = SignalOrange),
            border = if (markedMs == null) null else androidx.compose.foundation.BorderStroke(2.dp, SignalOrange),
            shape = RoundedCornerShape(40.dp),
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            Text(if (markedMs == null) "MARK TIME · SHOT $n" else "Marked ${hhmmss(markedMs)} · tap to re-mark",
                fontWeight = FontWeight.Bold, fontSize = if (markedMs == null) 20.sp else 16.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(150.dp)) {
                TypedBox("hh:mm:ss", timeText, Check.AUTO) { t -> typed[kTime] = t; problem = "" }
            }
            Box(Modifier.weight(1f)) {
                TypedBox("angle 48 34.4", hsText, Check.AUTO) { t -> typed[kHs] = t; problem = "" }
            }
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    // the marked instant (to the millisecond) unless the time box was changed by hand
                    val t = if (markedMs != null && timeText == hhmmss(markedMs)) markedMs
                    else Workbook.parseTimeOfDay(timeText, now, TimeZone.getDefault().getOffset(now).toLong())
                    val hs = Workbook.parse(hsText, FieldKind.ALTITUDE)
                    when {
                        t == null -> problem = "Type the time as 19:46:12, or tap MARK TIME."
                        hs == null || hs < 0.0 || hs > 90.0 -> problem = "Type the sextant reading as degrees and minutes, e.g. 48 34.4."
                        else -> {
                            val markLat = typed["${s.id}:next:lat"]?.toDoubleOrNull()
                            val markLon = typed["${s.id}:next:lon"]?.toDoubleOrNull()
                            val atMark = t == markedMs && markLat != null && markLon != null
                            val here = if (navigator) drNow() else gps?.let { LatLon(it.lat, it.lon) }
                            val dr = if (atMark) LatLon(markLat!!, markLon!!) else here ?: position
                            store.updateSight(s.id) { x -> x.copy(shots = (x.shots + Shot(t, hs, dr, !navigator && (atMark || gps != null),
                                brg, markTruth(typed, s.id, atMark, gps))).sortedBy { it.timeMs }) }
                            clearNext(typed, s.id); problem = ""
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SignalOrange, contentColor = Navy),
            ) { Text("Enter ✓", fontWeight = FontWeight.Bold) }
        }
        // which way you faced (rough is enough): it tells stars at the same altitude apart in "Which body?"
        if (markedMs != null) Column {
            Text("Facing " + (brg?.let { "%03.0f° %s".format(it, Coach.compassPoint(it)) } ?: "not recorded") +
                (if (brg != null && compass != null) "" else " · tap the direction"), color = Mist, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((i, n) in listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW").withIndex()) {
                    val sel = brg != null && com.thirdcoastsailing.app.celestial.BodyId.angleBetween(brg, i * 45.0) < 22.5
                    Text(n, color = if (sel) Navy else SignalOrange, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).background(if (sel) SignalOrange else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable { typed[kBrg] = (i * 45.0).toString() }.padding(vertical = 4.dp))
                }
            }
        }
        // nudges, as on the watch's drums: start from this body's last reading and step it
        val lastHs = s.shots.lastOrNull { it.hsDeg.isFinite() }?.hsDeg
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((label, stepMin) in listOf("−1°" to -60.0, "−1′" to -1.0, "−.1′" to -0.1, "+.1′" to 0.1, "+1′" to 1.0, "+1°" to 60.0))
                OutlinedButton(onClick = {
                    val cur = Workbook.parse(hsText, FieldKind.ALTITUDE) ?: lastHs ?: 0.0
                    typed[kHs] = Workbook.format(((cur * 60.0 + stepMin) / 60.0).coerceIn(0.0, 90.0), FieldKind.ALTITUDE); problem = ""
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp), modifier = Modifier.weight(1f)) {
                    Text(label, color = SignalOrange, fontSize = 12.sp)
                }
        }
        // a time with no angle yet (the watch's "skip"): the angle can be typed on the shot later
        if (markedMs != null) TextButton(onClick = {
            val markLat = typed["${s.id}:next:lat"]?.toDoubleOrNull(); val markLon = typed["${s.id}:next:lon"]?.toDoubleOrNull()
            val here = if (navigator) drNow() else gps?.let { LatLon(it.lat, it.lon) }
            val dr = if (markLat != null && markLon != null) LatLon(markLat, markLon) else here ?: position
            store.updateSight(s.id) { x -> x.copy(shots = (x.shots + Shot(markedMs, Double.NaN, dr, !navigator && gps != null,
                brg, markTruth(typed, s.id, true, gps))).sortedBy { it.timeMs }) }
            clearNext(typed, s.id)
        }) { Text("Save the time only (angle later)", color = SignalOrange, fontSize = 13.sp) }
        if (problem.isNotEmpty()) Text(problem, color = Alarm, fontSize = 12.sp)
    }
}

/** The GPS position kept with a shot (taken at the mark, else now), for the comparison after the fix. */
private fun markTruth(typed: Map<String, String>, id: Long, atMark: Boolean, gps: BoatFix?): LatLon? {
    val la = typed["$id:next:tlat"]?.toDoubleOrNull(); val lo = typed["$id:next:tlon"]?.toDoubleOrNull()
    return if (atMark && la != null && lo != null) LatLon(la, lo) else gps?.let { LatLon(it.lat, it.lon) }
}

/** Empty the next shot's boxes and what the mark kept. */
private fun clearNext(typed: MutableMap<String, String>, id: Long) {
    for (k in listOf("time", "hs", "ms", "lat", "lon", "tlat", "tlon", "brg")) typed.remove("$id:next:$k")
}

/** How far the phone's clock is from GPS time (ms, + = the phone is behind), from a fix; null if unknown. */
private fun clockOffsetMs(f: BoatFix): Long? {
    if (f.elapsedMs <= 0L) return null
    val receivedWall = System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - f.elapsedMs)
    return f.time - receivedWall
}

/** The GPS position at the fix time: kept with the shot nearest the fix (Navigator), or the GPS DR (Training). */
private fun truthAt(plot: CelestialPlot): LatLon? {
    val f = plot.fix ?: return null
    val shots = plot.works.flatMap { it.sight.shots }
    val near = shots.filter { it.truth != null || it.gps }.minByOrNull { abs(it.timeMs - f.timeMs) } ?: return null
    return near.truth ?: near.dr
}

/** The noon Sun or Polaris: latitude worked straight from the sight, and (when shown) the GPS latitude to compare. */
@Composable
private fun LatitudeBox(r: com.thirdcoastsailing.app.celestial.LatitudeResult, truth: LatLon?) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(NavyDeep, RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text(r.title + ": " + Workbook.latText(r.latDeg), color = SignalOrange, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        for (l in r.lines) Column(Modifier.padding(vertical = 2.dp)) {
            Text(l.label, color = Foam, fontSize = 13.sp)
            Text(l.formula, color = Mist, fontSize = 12.sp)
            Text(markedText(l.worked), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        r.note?.let { Text(it, color = Caution, fontSize = 12.sp) }
        truth?.let { t -> Text("GPS latitude ${Workbook.latText(t.lat)}: %.1f′ (%.1f nm) %s".format(abs(r.latDeg - t.lat) * 60.0,
            abs(r.latDeg - t.lat) * 60.0, if (r.latDeg > t.lat) "north of it" else "south of it"), color = Mist, fontSize = 12.sp) }
    }
}

/** How hard the sight was: Easy / Moderate / Hard, which sets how much the line counts and the fix's circle. */
@Composable
private fun ConditionDropdown(current: SightCondition, onPick: (SightCondition) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("Conditions: ${current.title}  ▾", color = Foam) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (c in SightCondition.entries) DropdownMenuItem(
                text = { Column { Text(c.title, fontWeight = FontWeight.Bold); Text(c.description, fontSize = 12.sp) } },
                onClick = { open = false; onPick(c) })
        }
    }
}

/** The almanac figures used for a sight, in fixed-width text, with the ones that matter highlighted. */
@Composable
private fun Extract(w: SightWork) {
    Column(Modifier.fillMaxWidth().background(Navy, RoundedCornerShape(8.dp)).horizontalScroll(rememberScrollState()).padding(8.dp)) {
        for (l in w.extract) Text(l.text, color = if (l.highlight) SignalOrange else Mist, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

/**
 * One line of working: label and value (or, ADVANCED, a box to type it), the equation, and the numbers.
 * ADVANCED: a wrong line is struck through and outlined red, with no explanation. `onAlmanac` (not ADVANCED) opens
 * the almanac book at the row this line's value came from.
 */
@Composable
private fun WorkRow(s: WorkbookSight, line: WorkLine, level: SkillLevel, store: CelestialStore, typed: MutableMap<String, String>,
                    readOnly: Boolean, onAlmanac: (() -> Unit)?, onTable: (() -> Unit)? = null, showWorked: Boolean = true,
                    reveal: Boolean = true, onShow: (() -> Unit)? = null) {
    // checks hidden (Navigator before "Check my working"): a filled line looks neutral
    val shownCheck = if (reveal) line.check else if (line.value != null) Check.AUTO else Check.EMPTY
    val kind = line.field.kind()
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(line.label, color = Foam, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (level == SkillLevel.BEGINNER) {
                Text(Workbook.format(line.expected, kind), color = Foam, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (onAlmanac != null) Text(" ›", color = SignalOrange, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onAlmanac).padding(horizontal = 6.dp))
            } else if (readOnly) {
                // a saved ADVANCED workbook: what was typed, struck through if it was wrong
                Text(line.value?.let { Workbook.format(it, kind) } ?: "—", color = if (line.check == Check.WRONG) Alarm else Foam,
                    fontFamily = FontFamily.Monospace, fontSize = 14.sp,
                    textDecoration = if (line.check == Check.WRONG) TextDecoration.LineThrough else TextDecoration.None)
            } else {
                val key = "${s.id}:${line.field.name}"
                if (onTable != null) Text("Table ›", color = SignalOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { typed.remove(key); onTable() }.padding(horizontal = 6.dp))
                Box(Modifier.widthIn(min = 130.dp, max = 170.dp)) {
                    TypedBox(hintFor(kind), typed[key] ?: s.entries[line.field]?.let { Workbook.format(it, kind) } ?: "", shownCheck) { t ->
                        typed[key] = t
                        val v = Workbook.parse(t, kind)
                        store.updateSight(s.id) { x -> x.copy(entries = if (v == null) x.entries - line.field else x.entries + (line.field to v)) }
                    }
                }
            }
        }
        Text(line.formula, color = Mist, fontSize = 12.sp)
        if (showWorked) Text(markedText(line.worked), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        // Check me: stuck on a line? show the right value (later lines then follow from it)
        if (onShow != null && line.check != Check.OK) Text(if (line.check == Check.WRONG) "Not right · show the answer" else "Show the answer",
            color = if (line.check == Check.WRONG) Alarm else SignalOrange, fontSize = 12.sp,
            modifier = Modifier.clickable(onClick = onShow).padding(vertical = 2.dp))
    }
}

/** Example format shown in an empty number box for each kind of value. */
private fun hintFor(k: FieldKind) = when (k) {
    FieldKind.ANGLE, FieldKind.ALTITUDE -> "d mm.m"
    FieldKind.DEC, FieldKind.LAT -> "N d mm.m"
    FieldKind.LON -> "d mm.m W"
    FieldKind.MINUTES -> "±m.m"
    FieldKind.BEARING -> "ddd.d"
    FieldKind.NM -> "+toward / −away"
}

/** Check me / Navigator: lines whose value is looked up on an almanac page (a computed declination is worked, not picked). */
private fun pickable(body: SkyBody, f: com.thirdcoastsailing.app.celestial.Field): Boolean {
    return when (f) {
        WbField.GHA_HOUR, WbField.INCREMENT, WbField.V, WbField.V_CORR, WbField.SHA, WbField.DEC_HOUR, WbField.D, WbField.D_CORR, WbField.DIP, WbField.REFRACTION -> true
        WbField.DEC -> body is SkyBody.Star
        else -> false
    }
}

/**
 * Training: the body this sight most likely was, worked from the almanac at the shot's time and position, and up to
 * 3 alternates, from the bodies visible at that time of day. "Use" switches the sight to that body.
 */
@Composable
private fun BodyGuessBox(g: BodyGuess, current: SkyBody, onUse: ((SkyBody) -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(NavyDeep, RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text("Which body? · ${g.sky.title.lowercase()} bodies, from the almanac" + (g.facingDeg?.let { " · you faced %03.0f°".format(it) } ?: ""),
            color = Foam, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (g.candidates.isEmpty()) { Text("No visible body is near that reading: check the time, the reading and the position.", color = Caution, fontSize = 12.sp); return@Column }
        for ((i, c) in g.candidates.withIndex()) Row(verticalAlignment = Alignment.CenterVertically) {
            val mark = when (c.rateOk) { true -> " · rising/falling ✓"; false -> " · rising/falling ✗"; null -> "" } +
                when (c.bearingOk) { true -> " · direction ✓"; false -> " · direction ✗"; null -> "" }
            Text((if (i == 0) "Most likely  " else "or  ") + c.body.name, color = if (i == 0) SignalOrange else Foam,
                fontSize = 13.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.width(150.dp))
            Text("Hc ${Workbook.alt(c.hcDeg)} · Zn %03.0f° · %.0f′ off$mark".format(c.znDeg, c.offMin), color = Mist, fontSize = 12.sp,
                modifier = Modifier.weight(1f))
            if (onUse != null && c.body.name != current.name) Text("Use", color = SignalOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onUse(c.body) }.padding(horizontal = 6.dp))
        }
    }
}

/** Altitude against time for one sight's shots, with the line through the kept ones; shots left out are red. */
@Composable
private fun ShotTrend(shots: List<Shot>, kept: List<Shot>, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier.background(NavyDeep, RoundedCornerShape(8.dp))) {
        val t0 = shots.minOf { it.timeMs }.toDouble(); val t1 = shots.maxOf { it.timeMs }.toDouble()
        val h0 = shots.minOf { it.hsDeg }; val h1 = shots.maxOf { it.hsDeg }
        val pad = 10f
        fun x(t: Long) = pad + ((t - t0) / (t1 - t0).coerceAtLeast(1.0)).toFloat() * (size.width - 2 * pad)
        fun y(h: Double) = size.height - pad - ((h - h0) / (h1 - h0).coerceAtLeast(1.0 / 600)).toFloat() * (size.height - 2 * pad)
        if (kept.size >= 2) {
            val mt = kept.map { it.timeMs.toDouble() }.average(); val mh = kept.map { it.hsDeg }.average()
            val sxx = kept.sumOf { (it.timeMs - mt) * (it.timeMs - mt) }
            val slope = if (sxx > 0) kept.sumOf { (it.timeMs - mt) * (it.hsDeg - mh) } / sxx else 0.0
            val a = shots.minOf { it.timeMs }; val b = shots.maxOf { it.timeMs }
            drawLine(Color(0xFF8FBCE0), androidx.compose.ui.geometry.Offset(x(a), y(mh + slope * (a - mt))),
                androidx.compose.ui.geometry.Offset(x(b), y(mh + slope * (b - mt))), strokeWidth = 3f)
        }
        for (sh in shots) drawCircle(if (sh in kept) Foam else Alarm, 7f, androidx.compose.ui.geometry.Offset(x(sh.timeMs), y(sh.hsDeg)))
    }
}

/** The final workbook: each reduced body's line, any advance to the fix time, the fix, its circle and the GPS check. */
@Composable
private fun FixWorkbookCard(plot: CelestialPlot, truth: LatLon?) {
    val lines = remember(plot, truth) { runCatching { FixWorking.lines(plot.works, plot.fix, truth) }.getOrDefault(emptyList()) }
    if (lines.isEmpty()) return
    Card {
        Text("Fix workbook", color = Foam, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        for (l in lines) Column(Modifier.padding(vertical = 3.dp)) {
            Text(l.label, color = Foam, fontSize = 14.sp)
            Text(l.formula, color = Mist, fontSize = 12.sp)
            Text(markedText(l.worked), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
    }
}

/** The fix from the workbook's lines of position: position, uncertainty and distance from GPS, with the plot and "Save fix". */
@Composable
private fun FixCard(plot: CelestialPlot, gps: BoatFix?, onSave: (() -> Unit)?, training: Boolean = true, revealed: Boolean = true,
                    onReveal: () -> Unit = {}) {
    if (plot.lops.isEmpty()) return
    Card {
        if (training) for (q in SightQuality.fix(plot.fix?.lops ?: plot.lops)) Text("⚠ " + q.text,
            color = if (q.severity == Severity.WARN) Caution else Mist, fontSize = 12.sp)
        val f = plot.fix
        if (f == null) {
            Text(if (plot.lops.size == 1) "One line of position (on the chart). Add another body for a fix."
            else "Lines of position on the chart. They're too close to parallel for a fix: add a body at a different bearing.",
                color = Foam)
            return@Card
        }
        Text("Fix  ${formatLat(f.position.lat)}  ${formatLon(f.position.lon)}", color = Foam, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("At ${hhmmss(f.timeMs)} from ${f.lops.size} lines · they cross within %.1f nm".format(f.residualNm), color = Mist, fontSize = 13.sp)
        for (wn in plot.warnings) Text(wn, color = Alarm, fontSize = 12.sp)

        // ---- the fix plotted: lines, where you looked, the circle, GPS / DR and the boat
        FixPlot(f, plotCourse(plot.works.flatMap { w -> w.sight.shots.filter { !it.hsDeg.isNaN() } }, gps), Modifier.padding(top = 6.dp))

        // ---- how sure: the circle drawn round the fix on the chart, and what it's based on
        val u = f.uncertainty
        if (u != null) {
            HorizontalDivider(color = NavyLight, modifier = Modifier.padding(vertical = 6.dp))
            Text("Within %.1f nm, about 95%% of the time".format(u.radius95Nm), color = Foam, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Shown as a circle round the fix on the chart. It comes from how each sight was rated and how many shots it had, and from how widely the lines cross.",
                color = Mist, fontSize = 12.sp)
            for (l in u.lines) Text("${l.bodyName} · ${l.condition.title} · ${l.shotsUsed} shot${if (l.shotsUsed == 1) "" else "s"} · ±%.1f′".format(l.sigmaNm),
                color = Mist, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            u.enlarged?.let { k ->
                Text("The lines disagree more than their conditions suggest, so the circle is %.1f× bigger.".format(k), color = SignalOrange, fontSize = 12.sp)
            }
        }

        // ---- error against the GPS (or the typed DR when there was no GPS)
        HorizontalDivider(color = NavyLight, modifier = Modifier.padding(vertical = 6.dp))
        if (f.drIsGps) {
            Text("Error compared with GPS", color = Foam, fontWeight = FontWeight.Bold)
            Text("%.1f nm · GPS position to fix %03.0f°T".format(f.offsetNm, f.offsetBearing), color = SignalOrange, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (u != null) Text(if (f.offsetNm <= u.radius95Nm) "Inside the %.1f nm circle: as good as the sights allow.".format(u.radius95Nm)
                else "Outside the %.1f nm circle: worth checking the time, the readings and the working.".format(u.radius95Nm),
                color = Mist, fontSize = 12.sp)
        } else {
            Text("Your DR against the fix", color = Foam, fontWeight = FontWeight.Bold)
            Text("%.1f nm · DR to fix %03.0f°T".format(f.offsetNm, f.offsetBearing), color = SignalOrange, fontSize = 15.sp)
            val truth = truthAt(plot)
            if (truth != null && !revealed) OutlinedButton(onClick = onReveal, modifier = Modifier.padding(top = 4.dp)) {
                Text("Compare with GPS", color = SignalOrange)
            } else if (truth != null) {
                val d = distanceNm(truth, f.position)
                Text("Error compared with GPS", color = Foam, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                Text("%.1f nm · GPS position to fix %03.0f°T".format(d, bearing(truth, f.position)), color = SignalOrange, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (u != null) Text(if (d <= u.radius95Nm) "Inside the %.1f nm circle: as good as the sights allow.".format(u.radius95Nm)
                    else "Outside the %.1f nm circle: worth checking the time, the readings and the working.".format(u.radius95Nm),
                    color = Mist, fontSize = 12.sp)
                Text("Your DR was %.1f nm from GPS.".format(distanceNm(truth, f.drAtFix)), color = Mist, fontSize = 12.sp)
            } else Text("No GPS at the time, so there is nothing to compare with.", color = Mist, fontSize = 12.sp)
        }
        if (onSave != null) {
            Text("Shown on the chart. Save it to keep it in the fix log and start the next workbook.", color = Mist, fontSize = 12.sp)
            Button(onClick = onSave, colors = ButtonDefaults.buttonColors(containerColor = SignalOrange, contentColor = Navy),
                modifier = Modifier.padding(top = 6.dp)) { Text("Save fix ✓", fontWeight = FontWeight.Bold) }
        }
    }
}

// ==================================================================== small parts

/** Notice shown wherever the stand-in position is in use: no GPS and no DR typed in. */
@Composable
private fun NoPositionNotice() {
    Text("No GPS and no DR position. Type your DR (below, in the Workbook) so sights are worked from where you are. Until then the app uses a stand-in, %s %s (Lake Michigan), and lines and fixes will be wrong anywhere else."
        .format(formatLat(FALLBACK_POSITION.lat), formatLon(FALLBACK_POSITION.lon)),
        color = NavyDeep, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).background(Caution, RoundedCornerShape(8.dp)).padding(8.dp))
}


@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Navy, RoundedCornerShape(12.dp)).border(1.dp, NavyLight, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
}

/** Label on the left, value on the right in fixed-width digits. */
@Composable
private fun KeyValue(k: String, v: String) {
    Row { Text(k, color = Mist, fontSize = 13.sp, modifier = Modifier.weight(1f)); Text(v, color = Foam, fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
}

/** A text box for a number; keeps its own text while typing and reports each change. */
@Composable
private fun NumberBox(label: String, initial: String, key: String, numeric: Boolean = true, onChange: (String) -> Unit) {
    var text by remember(key) { mutableStateOf(initial) }
    OutlinedTextField(
        value = text, onValueChange = { text = it; onChange(it) }, singleLine = true,
        label = { Text(label, fontSize = 12.sp) },
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/** Entry box for a sextant reading or a workbook line: red outline when ADVANCED checking finds it wrong. */
@Composable
private fun TypedBox(hint: String, text: String, check: Check, onChange: (String) -> Unit) {
    val ok = Color(0xFF6FCF97)
    val outline = when (check) { Check.WRONG -> Alarm; Check.OK -> ok; else -> NavyLight }
    OutlinedTextField(
        value = text, onValueChange = onChange, singleLine = true,
        placeholder = { Text(hint, fontSize = 12.sp, color = Mist) },
        isError = check == Check.WRONG,
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Foam,
            textDecoration = if (check == Check.WRONG) TextDecoration.LineThrough else TextDecoration.None),
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = outline, focusedBorderColor = if (check == Check.WRONG) Alarm else SignalOrange,
            errorBorderColor = Alarm),
        trailingIcon = { if (check == Check.OK) Text("✓", color = ok) },
        modifier = Modifier.fillMaxWidth(),
    )
}

// ==================================================================== time helpers

/** "19:52 · 17 Oct" for a saved fix. */
private fun fixLabel(ms: Long) = SimpleDateFormat("HH:mm · d MMM", Locale.getDefault()).format(Date(ms))
/** Local time as "HH:mm". */
private fun hhmm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
/** Local time as "HH:mm:ss". */
private fun hhmmss(ms: Long) = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
/** UTC time as "HH:mm:ss" (what the almanac uses). */
private fun utc(ms: Long) = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
/** UTC date as "Fri 16 Oct 2026". */
private fun dateUtc(ms: Long) = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
/** Midnight UTC at the start of the day of ms. */
private fun utcDayStart(ms: Long) = ms - Math.floorMod(ms, 86_400_000L)

/** Midnight at the start of today, local time (UTC ms). */
fun localDayStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
