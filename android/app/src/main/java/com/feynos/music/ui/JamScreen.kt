@file:OptIn(ExperimentalMaterial3Api::class)

package com.feynos.music.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.jam.JamRole

private fun jamPermissions(): Array<String> {
    // Google's Nearby service still checks for location access on every Android version.
    val list = mutableListOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    if (Build.VERSION.SDK_INT >= 31) {
        list += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
    }
    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.NEARBY_WIFI_DEVICES
    return list.toTypedArray()
}

@Composable
fun JamScreen() {
    val nav = LocalNavi.current
    val ctx = LocalContext.current
    val jam by graph.jam.state.collectAsStateWithLifecycle()
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (jamPermissions().filter { it != Manifest.permission.ACCESS_FINE_LOCATION }.all { result[it] == true || ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) {
            pendingAction?.invoke()
        } else {
            // Without these, Bluetooth jams won't work, but Wi-Fi jams (and the Apple TV) still will.
            graph.toast("Bluetooth jams need Nearby devices and Location. Using Wi-Fi only.")
            pendingAction?.invoke()
        }
        pendingAction = null
    }

    fun withPermissions(action: () -> Unit) {
        val missing = jamPermissions().filter {
            it != Manifest.permission.ACCESS_FINE_LOCATION && ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) action() else {
            pendingAction = action
            launcher.launch(jamPermissions())
        }
    }

    DisposableEffect(Unit) {
        onDispose { if (graph.jam.state.value.role == JamRole.NONE) graph.jam.stopSearching() }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Jam", onBack = { nav.back() })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)))
                        .padding(20.dp),
                ) {
                    Column {
                        Icon(Icons.Rounded.Groups, null, tint = Color.White, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when (jam.role) {
                                JamRole.HOST -> "Your jam is live"
                                JamRole.GUEST -> "You're in ${jam.hostName}'s jam"
                                JamRole.NONE -> "Listen together"
                            },
                            color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
                        )
                        Text(
                            when (jam.role) {
                                JamRole.HOST -> "Music plays from this phone. Friends nearby can join from their Jam screen and control everything."
                                JamRole.GUEST -> "Music plays on ${jam.hostName}'s phone. Anything you play, queue or skip happens there."
                                JamRole.NONE -> "Play through one phone (like the one on the car stereo) while everyone adds songs and controls the music from their own phone."
                            },
                            color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            jam.error?.let { err ->
                item { Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
            }
            when (jam.role) {
                JamRole.NONE -> {
                    item {
                        Spacer(Modifier.height(16.dp))
                        BigChoice(
                            Icons.Rounded.Speaker, "Start a jam",
                            "Use this phone for the music (the one connected to the stereo).",
                        ) { withPermissions { graph.jam.startHosting() } }
                        Spacer(Modifier.height(12.dp))
                        BigChoice(Icons.Rounded.PersonAdd, "Join a jam", "Find a jam started on a phone nearby.") {
                            withPermissions { graph.jam.startSearching() }
                        }
                    }
                    if (jam.searching) {
                        item {
                            Row(Modifier.padding(top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(12.dp))
                                Text("Looking for jams nearby…", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "Phones nearby show up over Bluetooth; jams on the same Wi-Fi (including an Apple TV) show up with \"(Wi-Fi)\". The other device needs to tap Start a jam.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(jam.found) { ep ->
                            ListItem(
                                headlineContent = { Text(ep.name) },
                                supportingContent = { Text(if (jam.connectingTo == ep.id) "Joining…" else "Tap to join") },
                                leadingContent = { Icon(Icons.Rounded.Speaker, null, tint = MaterialTheme.colorScheme.primary) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable(enabled = jam.connectingTo == null) { graph.jam.join(ep) },
                            )
                        }
                    }
                }
                else -> {
                    item {
                        Text(
                            "In the jam (${jam.members.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                        )
                    }
                    items(jam.members.withIndex().toList()) { (i, name) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(colorFor(name)),
                                contentAlignment = Alignment.Center,
                            ) { Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(name)
                                if (i == 0) Text("Playing the music", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Each person's listens go to their own Navidrome and ListenBrainz history for the songs they added.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { graph.jam.leave() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (jam.role == JamRole.HOST) "End jam for everyone" else "Leave jam") }
                    }
                }
            }
        }
    }
}

@Composable
private fun BigChoice(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Small bar above the mini player while a jam is running. */
@Composable
fun JamBanner() {
    val nav = LocalNavi.current
    val jam by graph.jam.state.collectAsStateWithLifecycle()
    if (jam.role == JamRole.NONE) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(8.dp))
            .background(Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)))
            .clickable { nav.route("jam") }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Groups, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (jam.role == JamRole.HOST) "Jam live · ${jam.members.size} ${if (jam.members.size == 1) "person" else "people"}"
            else "In ${jam.hostName}'s jam · ${jam.members.size} people",
            color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
            textAlign = TextAlign.Start,
        )
    }
}
