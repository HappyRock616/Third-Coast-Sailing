package com.thirdcoastsailing.app.watch

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thirdcoastsailing.app.HoldToResetArrow
import com.thirdcoastsailing.app.MenuButton
import com.thirdcoastsailing.app.MenuIcon
import com.thirdcoastsailing.app.ui.theme.Foam
import com.thirdcoastsailing.app.ui.theme.Mist
import com.thirdcoastsailing.app.ui.theme.Navy
import com.thirdcoastsailing.app.ui.theme.SignalOrange

/*
 * Garmin watch UI: one box in the menu (near the bottom, under Boat) and, while pairing, a banner at the top of the
 * chart. There is no separate page.
 */

/**
 * Menu box, built from the same MenuButton as Boat, Celestial and Charts so it is the same height. Paired: the
 * watch's model name, "connected" (orange) or "paired", and the hold-to-reset arrow beside it like Anchor and
 * Barograph. Not paired: "Watch · tap to set up" until a watch has reached TCS, then "tap to pair". A tap opens the
 * watch screen (WatchSetupScreen: the Pair button and the Gadgetbridge checklist). While "Pair" is looking (3 minutes):
 * "looking… · tap to see", and a tap opens the watch screen, where the search shows and is stopped; it never stops it
 * from here. Problems (no Gadgetbridge; Bluetooth off on the direct link) show in the same line. A line too long for the box scrolls sideways, so the box stays one line and the menu
 * doesn't grow.
 */
@Composable
fun WatchMenuBox(onSetup: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val w = WatchStore.paired
    val st = WatchLink.status
    val searching = WatchLink.searching
    val connected = w != null && st.connected > 0 && WatchLink.isConnected(w.watchId)
    val problem = st.problem
    val btOff = problem == WatchLink.BT_OFF
    val value = when {
        searching -> "looking… · " + (problem ?: "tap to see")
        btOff -> "Bluetooth off · tap to turn it on"
        problem != null -> problem
        w != null -> if (connected) "connected" else "paired"
        WatchStore.reachedMs > 0L -> "tap to pair"
        else -> "tap to set up"
    }
    val orange = problem == null && (connected || searching)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Box(Modifier.weight(1f)) {
            MenuButton(MenuIcon.WATCH, w?.label ?: "Watch", value, valueColor = if (orange) SignalOrange else Mist,
                borderWidth = if (searching) 2.5.dp else 1.5.dp, scrollValue = true) {
                if (btOff) runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                else onSetup()                                       // also while looking: the search shows there

            }
        }
        if (w != null) HoldToResetArrow(onReset = { WatchLink.removeWatch(w.watchId) }, boxSize = 40.dp)
    }
}

/**
 * "Allow vívoactive 5? code 4821": a banner at the top of the chart, like the anchor and MOB boxes, while a watch
 * that picked this boat waits. The code must match the one on the watch.
 */
@Composable
fun WatchPairBanner(modifier: Modifier = Modifier) {
    val req = WatchLink.pairRequest ?: return
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Navy, shape).border(2.dp, SignalOrange, shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Allow ${req.label}?", color = Foam, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("code", color = Mist, fontSize = 14.sp)
            Text("%04d".format(req.code), color = SignalOrange, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
        }
        Text("Check it matches the code on the watch", color = Mist, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { WatchLink.denyPending() }) { Text("Don't allow", color = Foam, fontSize = 16.sp) }
            TextButton(onClick = { WatchLink.allowPending() }) { Text("Allow", color = SignalOrange, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
