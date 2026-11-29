package com.thirdcoastsailing.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.thirdcoastsailing.app.ui.theme.Caution
import com.thirdcoastsailing.app.ui.theme.Foam
import com.thirdcoastsailing.app.ui.theme.Mist
import com.thirdcoastsailing.app.ui.theme.Navy
import com.thirdcoastsailing.app.ui.theme.NavyLight
import com.thirdcoastsailing.app.ui.theme.SignalOrange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menu → Backup: save boats, custom polars, the track (also as GPX), the route, barograph log, Celestial workbooks and
 * settings to one file in Downloads, and restore from such a file (UserFiles, UserBackup). Charts are saved separately
 * from the Charts screen. Nothing leaves the phone unless the user moves the file.
 */
@Composable
fun BackupScreen(appVersion: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<UserFiles.Pending?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        appScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { UserFiles.readBackup(context, uri) } }
            busy = false
            r.onSuccess { pending = it }.onFailure { msg = "Can't restore: ${it.message ?: "unreadable file"}" }
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Navy).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MenuIconView(MenuIcon.BACKUP, Modifier.size(28.dp))
                Text("Backup", color = Foam, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                TextButton(onClick = onClose) { Text("Done ✓", color = SignalOrange, fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.height(10.dp))
            Card {
                Text("Save a backup", color = SignalOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("One file in Download/ThirdCoastSailing with your boats and custom polars, the trip track (also as a " +
                    "GPX file for other apps), the route, the barograph log, the Celestial workbooks and the app's settings.",
                    color = Foam, fontSize = 13.5.sp)
                Text("Not included: an active anchor watch or MOB, the paired watch (pair it again), downloaded weather, " +
                    "and charts (save those from Charts → Save charts to Downloads).", color = Mist, fontSize = 12.sp)
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true; msg = null
                    appScope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { UserFiles.saveBackup(context, appVersion) } }
                        busy = false
                        msg = r.fold({ "Saved: $it" }, { "Backup failed: ${it.message ?: "could not write the file"}" })
                    }
                }) { Text(if (busy) "Working…" else "Save backup to Downloads", color = SignalOrange) }
            }
            Spacer(Modifier.height(12.dp))
            Card {
                Text("Restore", color = SignalOrange, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Pick a backup file. It replaces your boats, track, route, barograph log, Celestial workbooks and " +
                    "settings with the ones in the file, then the app restarts. You're asked first.", color = Foam, fontSize = 13.5.sp)
                OutlinedButton(enabled = !busy, onClick = { msg = null; picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                    Text("Restore from a backup…", color = SignalOrange)
                }
            }
            msg?.let { Text(it, color = if (it.startsWith("Saved")) Foam else Caution, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
            Text("Moving to a different install (for example from GitHub to Google Play): save a backup and save the " +
                "charts, uninstall, install the new copy, then Restore from a backup… and Charts → Import from a folder….",
                color = Mist, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }

    pending?.let { p ->
        val blocked = UserFiles.blocker()
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = { Text(blocked ?: (UserFiles.describe(p.manifest) + "\n\nYour current boats, track, route, barograph log, " +
                "Celestial workbooks and settings will be replaced. The app restarts afterwards.")) },
            confirmButton = {
                if (blocked == null) TextButton(onClick = {
                    pending = null
                    // main thread: it stops the track recording and then restarts the app (small files, quick)
                    val r = runCatching { UserFiles.restore(context, p) }
                    msg = "Restore failed: ${r.exceptionOrNull()?.message ?: "unknown error"}"   // only reached on failure
                }) { Text("Restore", color = SignalOrange) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(if (blocked == null) "Cancel" else "OK") } },
        )
    }
}

/** A rounded box on the Backup screen. */
@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyLight).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}
