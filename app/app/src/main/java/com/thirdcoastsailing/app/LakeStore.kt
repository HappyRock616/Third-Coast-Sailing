package com.thirdcoastsailing.app

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.File

/** One imported lake package stored inside the app. */
data class Lake(
    val id: String,            // superior, michigan, huron, erie, ontario
    val name: String,          // display name
    val chartsAsOf: String,    // newest NOAA chart issue date in the package (yyyy-mm-dd)
    val built: String,         // package build date (yyyy-mm-dd)
    val pmtiles: File,
)

/** Region order for lists: the lakes west to east, then the coastal zones (same order as WeatherRepo.LAKE_BOX). */
val REGION_ORDER: List<String> = WeatherRepo.LAKE_BOX.keys.toList()

/** Short names for the coastal zones (the lakes keep their one-word names, e.g. "Michigan"). */
private val ZONE_NAMES = mapOf(
    "maine" to "Gulf of Maine", "mass_ri" to "Massachusetts & Rhode Island", "long_island" to "Long Island Sound & NY Harbor",
    "new_jersey" to "New Jersey & Delaware Bay", "chesapeake" to "Chesapeake Bay & Delmarva",
    "north_carolina" to "Virginia Beach to Cape Fear", "carolina_georgia" to "Cape Fear to St. Marys",
    "florida_east" to "Florida East Coast", "florida_keys" to "Biscayne Bay & Keys", "florida_west" to "Florida Gulf Coast",
    "northern_gulf" to "Panhandle to Pontchartrain", "louisiana" to "Louisiana", "texas" to "Texas",
    "southern_california" to "Southern California", "central_california" to "Central California",
    "norcal_oregon" to "N. California & Oregon", "washington" to "Washington & Puget Sound", "hawaii" to "Hawaii",
)

/** Display name of a region id: "Michigan", "Massachusetts & Rhode Island"; unknown ids are title-cased. */
fun regionName(id: String): String =
    ZONE_NAMES[id] ?: id.split('_').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

/**
 * Lake packages live in the app's private storage: files/packages/<lake>/.
 * Import copies them from a folder the user picks in Android's system file picker,
 * so no storage permission is needed (works the same on stock, GrapheneOS and LineageOS).
 */
class LakeStore(private val context: Context) {

    private val root = File(context.filesDir, "packages").apply { mkdirs() }

    // Display order: the lakes west to east, then the coastal zones (Atlantic north to south, Gulf, Pacific, Hawaii)
    private val order = REGION_ORDER

    /** All lakes that have a chart file. */
    fun list(): List<Lake> {
        recoverSwaps()
        return (root.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { read(it) }
            .sortedBy { order.indexOf(it.id).let { i -> if (i < 0) 99 else i } }
    }

    /**
     * A chart swap (update or import) moves the old folder aside as ".<id>.old" first. If the app was stopped in the
     * middle, put the old charts back when the new ones never arrived; otherwise drop the leftover.
     */
    private fun recoverSwaps() {
        for (old in root.listFiles().orEmpty()) {
            if (!old.isDirectory || !old.name.startsWith(".") || !old.name.endsWith(".old")) continue
            val dest = File(root, old.name.removePrefix(".").removeSuffix(".old"))
            if (dest.exists()) old.deleteRecursively() else old.renameTo(dest)
        }
    }

    /** One installed lake from its folder: needs a chart file; dates come from manifest.json when it is there. */
    private fun read(dir: File): Lake? {
        val pm = dir.listFiles()?.firstOrNull { it.name.endsWith("_chart.pmtiles") } ?: return null
        var built = ""
        var asOf = ""
        var name = ""
        val man = File(dir, "manifest.json")
        if (man.exists()) {
            runCatching {
                val m = JSONObject(man.readText())
                built = m.optString("built_utc").take(10)
                if (m.optString("kind") == "coast") name = m.optString("name").take(60)   // coastal zones: "Massachusetts & Rhode Island"
                val cells = m.optJSONObject("sources")?.optJSONObject("enc")?.optJSONArray("cells")
                if (cells != null) {
                    var newest = ""
                    for (i in 0 until cells.length()) {
                        val d = cells.getJSONObject(i).optString("issue_date")
                        if (d > newest) newest = d
                    }
                    if (newest.length == 8) asOf = "${newest.take(4)}-${newest.substring(4, 6)}-${newest.takeLast(2)}"
                }
            }
        }
        // known zones use the short name (fits the lists); a zone this version doesn't know uses its manifest name
        val display = if (dir.name in ZONE_NAMES) regionName(dir.name) else name.ifBlank { regionName(dir.name) }
        return Lake(dir.name, display, asOf, built, pm)
    }

    /** Delete a lake package from the phone (frees its storage). */
    fun remove(id: String) {
        File(root, id).deleteRecursively()
    }

    /** A folder import copied into the app but not installed yet. unverified = lakes that don't match the signed chart list. */
    class StagedImport(val lakes: List<Pair<String, File>>, val unverified: List<String>)

    private val importStage = File(context.filesDir, "import_staging")

    /**
     * Import step 1: copy from a picked folder into the app's import area and check each file against the signed
     * chart list (catalog). The folder can be one lake (contains manifest.json) or the whole "packages" folder
     * (one sub-folder per lake). Lakes whose files all match the published charts are "verified"; anything else
     * (self-built or altered charts) is reported so the user can decide.
     * @param catalog the last signature-checked chart list (empty when none was ever fetched: nothing verifies)
     * @param progress called with a short status line while copying
     */
    fun stageImport(treeUri: Uri, catalog: List<CatalogLake>, progress: (String) -> Unit): StagedImport {
        importStage.deleteRecursively()
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return StagedImport(emptyList(), emptyList())
        val lakeDirs = if (tree.findFile("manifest.json") != null) listOf(tree)
        else tree.listFiles().filter { it.isDirectory && it.findFile("manifest.json") != null }
        val staged = mutableListOf<Pair<String, File>>()
        val unverified = mutableListOf<String>()
        for (d in lakeDirs) {
            val chart = d.listFiles().firstOrNull { it.name?.endsWith("_chart.pmtiles") == true } ?: continue
            // downloaded charts carry their build stamp ("ontario_20261119_0159_chart.pmtiles"): the region id is the part before it
            val id = chartRegionId(chart.name!!)
            if (!CatalogTrust.validId(id)) continue                      // only plain lake names ("michigan")
            val dir = File(importStage, id).apply { mkdirs() }
            // Chart tiles, routing data and manifest; the .mbtiles copy is not needed on the phone
            val wanted = d.listFiles().filter { f ->
                val n = f.name ?: ""
                CatalogTrust.validName(n) && (n == "manifest.json" || n == chart.name || n == "${id}_hazards.gpkg")
            }
            for (f in wanted) {
                progress("Importing $id: ${f.name}")
                context.contentResolver.openInputStream(f.uri)?.use { input ->
                    File(dir, f.name!!).outputStream().use { out -> CatalogTrust.copyCapped(input, out, CatalogTrust.MAX_CHART_FILE_BYTES) }
                }
            }
            staged += id to dir
            if (!matchesCatalog(id, dir, catalog)) unverified += id
        }
        return StagedImport(staged, unverified)
    }

    /**
     * True when every copied file of a lake matches the signed chart list: the chart tiles and manifest by their
     * checksum, the routing file by its checksum before compression.
     */
    private fun matchesCatalog(id: String, dir: File, catalog: List<CatalogLake>): Boolean {
        val lake = catalog.firstOrNull { it.id == id } ?: return false
        val files = dir.listFiles()?.toList().orEmpty()
        if (files.none { it.name.endsWith("_chart.pmtiles") }) return false
        return files.all { f ->
            val sha = CatalogTrust.sha256(f)
            when {
                f.name.endsWith("_chart.pmtiles") -> lake.files.any { it.name.endsWith("_chart.pmtiles") && it.sha256 == sha }
                f.name == "manifest.json" -> lake.files.any { it.name == "manifest.json" && it.sha256 == sha }
                f.name.endsWith("_hazards.gpkg") -> lake.files.any { it.name.endsWith("_hazards.gpkg") && it.sha256Raw == sha }
                else -> false
            }
        }
    }

    /** Import step 2: move the staged lakes into place (replacing older copies of the same files). Returns their ids. */
    fun commitImport(s: StagedImport, progress: (String) -> Unit): List<String> {
        val done = mutableListOf<String>()
        val chartOnly = mutableListOf<String>()        // imported without the routing/depth file: say so
        for ((id, dir) in s.lakes) {
            // the whole folder is replaced (not merged), so an old routing file can't stay next to a newer chart
            val dest = File(root, id)
            val old = File(root, ".$id.old").apply { deleteRecursively() }
            if (dest.exists() && !dest.renameTo(old)) { progress("Could not replace the old $id charts"); continue }
            if (!dir.renameTo(dest)) {
                old.renameTo(dest)                                      // put the old charts back
                progress("Could not import $id"); continue
            }
            old.deleteRecursively()
            done += id
            if (!File(dest, "${id}_hazards.gpkg").exists()) chartOnly += id
        }
        importStage.deleteRecursively()
        progress(if (done.isEmpty()) "No chart package found in that folder" else "Imported: ${done.joinToString()}" +
            (if (chartOnly.isEmpty()) "" else " (${chartOnly.joinToString()}: chart only, no routing or depth data)"))
        return done
    }

    /** Import cancelled: drop the copied files. */
    fun discardImport() { importStage.deleteRecursively() }
}

/** Region id from a chart file name: "ontario_chart.pmtiles" and "ontario_20261119_0159_chart.pmtiles" are both "ontario". */
fun chartRegionId(chartFile: String): String =
    chartFile.removeSuffix("_chart.pmtiles").replace(Regex("""_\d{8}(_\d{4,6})?$"""), "")
