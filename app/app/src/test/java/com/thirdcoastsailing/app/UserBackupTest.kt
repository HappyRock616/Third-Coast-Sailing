package com.thirdcoastsailing.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The user backup file (UserBackup): zip round trip, manifest checks, settings filter and types, track and GPX. */
class UserBackupTest {

    private fun manifest() = UserBackup.manifestJson(UserBackup.Manifest("0.10.2", 1_795_900_000_000L, mapOf("boats.json" to 2, "trackPoints" to 3)))

    @Test fun zipRoundTripKeepsKnownFilesAndSkipsPolars() {
        val out = ByteArrayOutputStream()
        UserBackup.zip(out, listOf(
            UserBackup.MANIFEST to manifest().toByteArray(),
            UserBackup.BOATS to "{\"boats\":[]}".toByteArray(),
            "polars/My_boat.pol" to "TWA\\TWS\t6".toByteArray(),
            UserBackup.TRACK to "42.1,-86.2,1000\n".toByteArray(),
            "evil/../../x" to "no".toByteArray(),
        ))
        val files = UserBackup.unzip(ByteArrayInputStream(out.toByteArray()))
        assertEquals(setOf(UserBackup.MANIFEST, UserBackup.BOATS, UserBackup.TRACK), files.keys)
        assertEquals("42.1,-86.2,1000\n", files.getValue(UserBackup.TRACK).decodeToString())
        val m = UserBackup.parseManifest(files.getValue(UserBackup.MANIFEST).decodeToString())
        assertEquals("0.10.2", m.appVersion)
        assertEquals(1_795_900_000_000L, m.createdMs)
        assertEquals(2, m.items["boats.json"])
    }

    @Test fun refusesFilesThatAreNotTcsBackups() {
        fun zipOf(vararg e: Pair<String, String>) = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z -> e.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        }.toByteArray()
        val cases = listOf(
            zipOf("boats.json" to "{}"),                                                    // no manifest
            zipOf("manifest.json" to "{\"format\":\"selfwatch-backup\",\"version\":1}"),    // someone else's
            zipOf("manifest.json" to "{\"format\":\"tcs-backup\",\"version\":99}"),          // newer app
            zipOf("manifest.json" to "not json"),
            "plain text, not a zip".toByteArray(),
        )
        for (c in cases) try {
            UserBackup.unzip(ByteArrayInputStream(c)); fail("accepted a bad file")
        } catch (e: IllegalArgumentException) { assertTrue(e.message!!.isNotEmpty()) }
    }

    @Test fun settingsKeepOnlyChosenKeysWithTheirTypes() {
        val prefs = mapOf(
            PREFS to mapOf(PrefKeys.NIGHT to true, PrefKeys.GAUGE_SCALE to 1.25f, PrefKeys.ROUTE_PIN_NEXT to 3, "route" to "42.1,-86.2;42.2,-86.3",
                PrefKeys.DISCLAIMER_ACCEPTED to true, PrefKeys.WATCH_NEARBY_ASKED to true),
            "tcs_anchor" to mapOf("radiusFt" to "150.0", "lat" to "42.0", "lon" to "-86.0", "armed" to true),
            "tcs_trip" to mapOf("nm" to "12.5", "elapsedBeforeMs" to 3_600_000L, "on" to true),
            "tcs_celestial" to mapOf("state" to "{\"x\":1}", "seen" to setOf("b", "a")),
            "tcs_mob" to mapOf("lat" to "42.0"),
            "tcs_watch" to mapOf("gbDevice" to "AA:BB"),
        )
        val back = UserBackup.parseSettings(UserBackup.settingsJson(prefs))
        assertEquals(mapOf(PrefKeys.NIGHT to true, PrefKeys.GAUGE_SCALE to 1.25f, PrefKeys.ROUTE_PIN_NEXT to 3, "route" to "42.1,-86.2;42.2,-86.3"), back[PREFS])
        assertEquals(mapOf("radiusFt" to "150.0"), back["tcs_anchor"])                 // no anchor point, not armed
        assertEquals(mapOf("nm" to "12.5", "elapsedBeforeMs" to 3_600_000L), back["tcs_trip"])
        assertEquals(mapOf("state" to "{\"x\":1}", "seen" to setOf("a", "b")), back["tcs_celestial"])
        assertFalse(back.containsKey("tcs_mob"))
        assertFalse(back.containsKey("tcs_watch"))
    }

    @Test fun settingsFromABackupCanNotAddOtherKeys() {
        val sneaky = "{\"tcs\":{\"disclaimerAccepted\":[\"b\",\"true\"],\"night\":[\"b\",\"true\"]},\"tcs_mob\":{\"lat\":[\"s\",\"1\"]}}"
        val back = UserBackup.parseSettings(sneaky)
        assertEquals(mapOf(PrefKeys.NIGHT to true), back[PREFS])
        assertFalse(back.containsKey("tcs_mob"))
    }

    @Test fun trackLinesOldAndNew() {
        assertEquals(UserBackup.TrackPt(42.5, -86.25, null), UserBackup.parseTrackLine("42.5,-86.25"))
        assertEquals(UserBackup.TrackPt(42.5, -86.25, 1_795_900_000_000L), UserBackup.parseTrackLine("42.5,-86.25,1795900000000"))
        assertNull(UserBackup.parseTrackLine(""))
        assertNull(UserBackup.parseTrackLine("abc,def"))
        assertNull(UserBackup.parseTrackLine("95,10"))
    }

    @Test fun gpxHasEveryPointAndTimesWhereKnown() {
        val g = UserBackup.trackGpx(listOf(
            UserBackup.TrackPt(42.5, -86.25, null),
            UserBackup.TrackPt(42.51, -86.24, 0L + 1_795_900_000_000L),
        ), 1_795_900_100_000L, "0.10.2")
        assertTrue(g.startsWith("<?xml"))
        assertTrue(g.contains("xmlns=\"http://www.topografix.com/GPX/1/1\""))
        assertTrue(g.contains("<trkpt lat=\"42.500000\" lon=\"-86.250000\"/>"))
        assertTrue(g.contains("<trkpt lat=\"42.510000\" lon=\"-86.240000\"><time>2026-11-28T"))
        assertEquals(2, Regex("<trkpt ").findAll(g).count())
        assertTrue(g.trimEnd().endsWith("</gpx>"))
    }

    @Test fun fileNameHasTheDate() = assertEquals("TCS-backup-2026-11-29_1432.zip", UserBackup.fileName("2026-11-29_1432"))
}

/** Saved chart folders: the region id comes from the chart file name, with or without its build stamp. */
class ChartRegionIdTest {
    @Test fun stampedAndPlainNames() {
        assertEquals("ontario", chartRegionId("ontario_20261119_0159_chart.pmtiles"))
        assertEquals("ontario", chartRegionId("ontario_chart.pmtiles"))
        assertEquals("mass_ri", chartRegionId("mass_ri_20261119_chart.pmtiles"))
        assertEquals("gulf_of_maine", chartRegionId("gulf_of_maine_20261119_015903_chart.pmtiles"))
    }
}
