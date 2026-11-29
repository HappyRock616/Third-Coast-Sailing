package com.thirdcoastsailing.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/*
 * Files the user saves to Downloads and brings back (menu → Backup, Charts → Save charts to Downloads), so TCS can be
 * uninstalled and installed again (for example from Google Play instead of GitHub, which are signed differently)
 * without losing boats, polars, the track, settings or charts. Only when the user taps; nothing is sent anywhere.
 *
 * Everything goes in Download/ThirdCoastSailing/ through MediaStore (no storage permission on Android 10+). After a
 * reinstall the app can't see files the old install made, so restoring uses the system picker: Restore from a backup…
 * (one file) and Charts → Import from a folder… (the saved charts folder; checked against the signed chart list).
 */
object UserFiles {
    const val FOLDER = "ThirdCoastSailing"

    /** Progress or result of Save charts to Downloads, shown on the Charts screen; null = nothing to show. */
    var chartsMsg by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Save charts to Downloads is running. */
    var savingCharts by androidx.compose.runtime.mutableStateOf(false)

    private fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))

    /** Write one file to Download/<relDir>/<name>; returns its uri, or throws. Half-written files are removed. */
    private fun saveToDownloads(c: Context, relDir: String, name: String, mime: String, write: (OutputStream) -> Unit): Uri {
        val r = c.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + relDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("Downloads refused the file")
        try {
            (r.openOutputStream(uri) ?: throw IllegalStateException("could not open the file")).use(write)
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { r.delete(uri, null, null) }
            throw e
        }
    }

    // ---- charts

    /**
     * Copy every installed region (manifest, chart tiles, routing data) to Download/ThirdCoastSailing/charts-<date>/
     * <region>/. Charts → Import from a folder… on that folder puts them back. Returns the folder and region count.
     */
    fun saveCharts(c: Context, progress: (String) -> Unit): Pair<String, Int> {
        val root = File(c.filesDir, "packages")
        val dirs = root.listFiles()?.filter { it.isDirectory && File(it, "manifest.json").exists() }?.sortedBy { it.name }.orEmpty()
        require(dirs.isNotEmpty()) { "no charts on this phone" }
        val folder = "$FOLDER/charts-${stamp()}"
        for (d in dirs) {
            val id = d.name
            // the chart file carries its build stamp ("ontario_20261119_0159_chart.pmtiles"); .mbtiles copies aren't needed
            val files = d.listFiles().orEmpty().filter { f ->
                f.isFile && (f.name == "manifest.json" || f.name.endsWith("_chart.pmtiles") || f.name == "${id}_hazards.gpkg")
            }.sortedBy { it.name }
            for (f in files) {
                progress("Saving $id: ${f.name}")
                saveToDownloads(c, "$folder/$id", f.name, if (f.name.endsWith(".json")) "application/json" else "application/octet-stream") { out ->
                    f.inputStream().use { it.copyTo(out, 256 * 1024) }
                }
            }
        }
        return "Download/$folder" to dirs.size
    }

    // ---- backup

    /** Every preferences file the backup reads, with all its values. */
    private fun allPrefs(c: Context): Map<String, Map<String, Any?>> =
        UserBackup.PREF_KEYS.keys.associateWith { c.getSharedPreferences(it, Context.MODE_PRIVATE).all }

    /**
     * Save the backup to Download/ThirdCoastSailing/TCS-backup-<date>.zip (see [UserBackup] for what's inside).
     * Returns the path shown to the user.
     */
    fun saveBackup(c: Context, appVersion: String): String {
        val now = System.currentTimeMillis()
        val entries = mutableListOf<Pair<String, ByteArray>>()
        val items = LinkedHashMap<String, Int>()

        val boatsFile = File(c.filesDir, "boats.json")
        val store = BoatStore(c)
        val boats = store.load()                                             // creates the default boat if there is none
        entries += UserBackup.BOATS to (if (boatsFile.isFile) boatsFile.readBytes() else ByteArray(0))
        items[UserBackup.BOATS] = boats.boats.size
        // custom polars only (boats with the owner's measurements), as .pol for other software
        val used = mutableSetOf<String>()
        for (b in boats.boats.filter { it.manual.isNotEmpty() }) {
            var n = b.name.replace(Regex("[^A-Za-z0-9._-]+"), "_").ifEmpty { "boat" }
            while (!used.add(n)) n += "_"
            entries += "${UserBackup.POLAR_DIR}$n.pol" to runCatching { store.polar(b).toPol() }.getOrDefault("").toByteArray()
        }
        items["customPolars"] = used.size

        val trackFile = File(c.filesDir, "trip_track.csv")
        val trackLines = if (trackFile.isFile) trackFile.readLines() else emptyList()
        val pts = trackLines.mapNotNull { UserBackup.parseTrackLine(it) }
        entries += UserBackup.TRACK to trackLines.joinToString("\n", postfix = if (trackLines.isEmpty()) "" else "\n").toByteArray()
        entries += UserBackup.GPX to UserBackup.trackGpx(pts, now, appVersion).toByteArray()
        items["trackPoints"] = pts.size

        val baro = File(c.filesDir, "baro_log.csv")
        val baroBytes = if (baro.isFile) baro.readBytes() else ByteArray(0)
        entries += UserBackup.BARO to baroBytes
        items["baroReadings"] = baroBytes.count { it == '\n'.code.toByte() }

        entries += UserBackup.SETTINGS to UserBackup.settingsJson(allPrefs(c)).toByteArray()
        val cel = c.getSharedPreferences("tcs_celestial", Context.MODE_PRIVATE).all.isNotEmpty()
        items["celestial"] = if (cel) 1 else 0
        val routeLen = (appPrefs(c).getString("route", "") ?: "").split(';').count { it.isNotBlank() }
        items["routePins"] = routeLen

        entries.add(0, UserBackup.MANIFEST to UserBackup.manifestJson(UserBackup.Manifest(appVersion, now, items)).toByteArray())
        val name = UserBackup.fileName(stamp())
        saveToDownloads(c, FOLDER, name, "application/zip") { out -> UserBackup.zip(out, entries) }
        return "Download/$FOLDER/$name"
    }

    /** A backup read from the picker, checked, waiting for the user to confirm. */
    class Pending(val manifest: UserBackup.Manifest, val files: Map<String, ByteArray>)

    /** Read and check a picked backup file (throws IllegalArgumentException with a short reason). */
    fun readBackup(c: Context, uri: Uri): Pending {
        val files = (c.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("could not open the file")).use { UserBackup.unzip(it) }
        val m = UserBackup.parseManifest(files.getValue(UserBackup.MANIFEST).decodeToString())
        return Pending(m, files)
    }

    /** Why a restore can't run now, or null. Safety first: never replace data under a running anchor watch or MOB. */
    fun blocker(): String? = when {
        AnchorWatch.state.armed -> "Turn off the anchor watch first"
        MobWatch.state.active -> "Reset the MOB first"
        else -> null
    }

    /**
     * Replace boats, track, barograph log and settings with the backup's, then restart the app so everything is read
     * again. Track recording and barograph logging are left off (switch them on again after the restore).
     */
    @android.annotation.SuppressLint("ApplySharedPref")   // commit(): written before the app restarts
    fun restore(c: Context, p: Pending) {
        blocker()?.let { throw IllegalStateException(it) }
        TripTrack.setOn(c, false)
        val dir = c.filesDir
        fun put(name: String, bytes: ByteArray?) {
            val f = File(dir, name)
            if (bytes == null || bytes.isEmpty()) { f.delete(); return }
            val tmp = File(dir, "$name.restore")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
        p.files[UserBackup.BOATS]?.takeIf { it.isNotEmpty() }?.let { put("boats.json", it) }
        put("trip_track.csv", p.files[UserBackup.TRACK])
        put("baro_log.csv", p.files[UserBackup.BARO])
        // settings: each backed-up preferences file has its kept keys replaced (other keys stay)
        val settings = p.files[UserBackup.SETTINGS]?.let { UserBackup.parseSettings(it.decodeToString()) }.orEmpty()
        for ((file, keys) in UserBackup.PREF_KEYS) {
            val values = settings[file] ?: continue
            val e = c.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            if (keys == null) e.clear() else keys.forEach { e.remove(it) }
            for ((k, v) in values) when (v) {
                is String -> e.putString(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
            if (file == "tcs_trip") e.putBoolean("on", false).putLong("runStartMs", 0L)
            e.commit()
        }
        // rebuild the .pol files from the restored boats (they are what Export .pol shares)
        runCatching { File(dir, "polars").listFiles()?.forEach { it.delete() }; BoatStore(c).let { it.save(it.load()) } }
        restart(c)
    }

    /** Start the app afresh (every store reads its saved state once per process). */
    private fun restart(c: Context) {
        val launch = c.packageManager.getLaunchIntentForPackage(c.packageName)?.component ?: return
        c.startActivity(Intent.makeRestartActivityTask(launch))
        Runtime.getRuntime().exit(0)
    }

    /** Short text for the restore question: when it was made and what it holds. */
    fun describe(m: UserBackup.Manifest): String {
        val i = m.items
        val date = if (m.createdMs > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(m.createdMs)) else "unknown date"
        return buildString {
            append("Saved $date by version ${m.appVersion}.\n\n")
            append("${i[UserBackup.BOATS] ?: 0} boat(s), ${i["customPolars"] ?: 0} with a custom polar\n")
            append("Track: ${i["trackPoints"] ?: 0} points\n")
            append("Route: ${i["routePins"] ?: 0} pins\n")
            append("Barograph: ${i["baroReadings"] ?: 0} readings\n")
            append(if ((i["celestial"] ?: 0) > 0) "Celestial workbooks and settings\n" else "No Celestial workbooks\n")
            append("App settings (layers, night mode, gauge, anchor radius)")
        }
    }
}

