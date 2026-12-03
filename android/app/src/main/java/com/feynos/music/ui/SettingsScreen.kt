@file:OptIn(ExperimentalMaterial3Api::class)

package com.feynos.music.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.BuildConfig
import com.feynos.music.data.AppSettings
import com.feynos.music.update.UpdateInfo
import com.feynos.music.util.timeAgo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun bitrateLabel(b: Int) = if (b == 0) "Original quality" else "$b kbps"

@Composable
fun SettingsScreen() {
    val nav = LocalNavi.current
    val ctx = LocalContext.current
    val s by graph.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val generating by graph.generatingMixes.collectAsStateWithLifecycle()
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    var choice by remember { mutableStateOf<String?>(null) }
    var lbToken by remember { mutableStateOf("") }
    var lbName by remember { mutableStateOf("") }
    var lbBusy by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val pending = rememberLoad(s.lbToken) { withContext(Dispatchers.IO) { graph.db.pendingLbCount() } }

    fun set(t: (AppSettings) -> AppSettings) {
        scope.launch { graph.settings.update(t) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Header("Account")
            Item(Icons.Rounded.Dns, "Navidrome server", "${s.username} @ ${s.serverUrl}")
            Item(Icons.AutoMirrored.Rounded.Logout, "Sign out", "Downloads stay on this device") { confirmLogout = true }

            Header("ListenBrainz")
            if (s.lbConnected) {
                if (s.lbViaServer) {
                    Item(Icons.Rounded.CheckCircle, "Connected as ${s.lbUser}", "Your Navidrome server sends your listens. Keep \"Scrobble to Navidrome\" on.")
                } else {
                    Item(Icons.Rounded.CheckCircle, "Connected as ${s.lbUser}", "Listens are stored in your MetaBrainz account")
                    Toggle(Icons.Rounded.CloudUpload, "Send listens to ListenBrainz", "Scrobble every song you play", s.scrobbleLb) { v -> set { it.copy(scrobbleLb = v) } }
                    if (s.serverLbLinked && s.scrobbleLb && s.scrobbleNavidrome) {
                        Text(
                            "Your Navidrome account also sends listens to ListenBrainz, so songs may be counted twice. Turn this off, or turn off \"Scrobble to Navidrome\".",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    val count = pending.data ?: 0
                    if (count > 0) {
                        Item(Icons.Rounded.Sync, "$count listens waiting to upload", "Tap to retry now") {
                            com.feynos.music.work.Workers.flushListenBrainz(ctx)
                            graph.toast("Retrying uploads")
                        }
                    }
                }
                Item(Icons.Rounded.LinkOff, "Disconnect ListenBrainz", null) { set { it.copy(lbToken = "", lbUser = "", lbViaServer = false) } }
            } else {
                Text(
                    if (s.serverLbLinked) "Your Navidrome account is linked to ListenBrainz, so just enter your ListenBrainz user name. No token needed."
                    else "If ListenBrainz is linked in your Navidrome web page (Settings > Personal), just enter your ListenBrainz user name. Otherwise paste your user token from listenbrainz.org/settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lbName, onValueChange = { lbName = it }, singleLine = true, label = { Text("User name (Navidrome link)") },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = lbName.isNotBlank() && !lbBusy, onClick = {
                        scope.launch {
                            lbBusy = true
                            try {
                                val user = graph.lb.userExists(lbName)
                                if (user == null) graph.toast("There's no ListenBrainz user called ${lbName.trim()}")
                                else {
                                    graph.settings.update { it.copy(lbToken = "", lbUser = user, lbViaServer = true, scrobbleNavidrome = true) }
                                    lbName = ""
                                    graph.toast("Connected to ListenBrainz as $user")
                                    graph.generateMixesNow(quiet = true)
                                }
                            } catch (e: Exception) {
                                graph.toast("Couldn't reach ListenBrainz: ${e.message}")
                            }
                            lbBusy = false
                        }
                    }) { Text(if (lbBusy) "…" else "Use") }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lbToken, onValueChange = { lbToken = it }, singleLine = true, label = { Text("Or a user token") },
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = lbToken.isNotBlank() && !lbBusy, onClick = {
                        scope.launch {
                            lbBusy = true
                            try {
                                val user = graph.lb.validate(lbToken)
                                if (user == null) graph.toast("That token isn't valid")
                                else {
                                    val token = lbToken.trim()
                                    // Avoid counting songs twice when Navidrome sends them too.
                                    graph.settings.update {
                                        it.copy(lbToken = token, lbUser = user, lbViaServer = false,
                                            scrobbleLb = if (it.serverLbLinked && it.scrobbleNavidrome) false else it.scrobbleLb)
                                    }
                                    lbToken = ""
                                    graph.toast("Connected to ListenBrainz as $user")
                                    graph.generateMixesNow(quiet = true)
                                }
                            } catch (e: Exception) {
                                graph.toast("Couldn't reach ListenBrainz: ${e.message}")
                            }
                            lbBusy = false
                        }
                    }) { Text(if (lbBusy) "…" else "Connect") }
                }
                TextButton(
                    onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org/settings/"))) },
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Get my token") }
            }

            Header("Scrobbling")
            Toggle(Icons.Rounded.Equalizer, "Scrobble to Navidrome", "Updates play counts and Last.fm (if set up on the server)", s.scrobbleNavidrome) { v ->
                set { it.copy(scrobbleNavidrome = v) }
            }

            Header("Streaming")
            Item(Icons.Rounded.Wifi, "Wi-Fi quality", bitrateLabel(s.wifiBitrate)) { choice = "wifi" }
            Item(Icons.Rounded.SignalCellularAlt, "Mobile data quality", bitrateLabel(s.mobileBitrate)) { choice = "mobile" }
            Item(Icons.Rounded.GraphicEq, "Transcode format", if (s.format == "raw") "Server default" else s.format) { choice = "format" }
            Item(Icons.Rounded.Storage, "Streaming cache", "${s.cacheMb} MB (applies after restart)") { choice = "cache" }
            Item(Icons.Rounded.CleaningServices, "Clear streaming cache", null) { graph.clearStreamCache() }

            Header("Downloads")
            Toggle(Icons.Rounded.HighQuality, "Download original files", "Off: download at mobile quality to save space", s.downloadOriginal) { v ->
                set { it.copy(downloadOriginal = v) }
            }
            Item(Icons.Rounded.DownloadDone, "${downloads.size} songs downloaded", "Manage downloads") { nav.route("downloads") }
            if (downloads.isNotEmpty()) Item(Icons.Rounded.DeleteOutline, "Remove all downloads", null) { graph.removeAllDownloads() }

            Header("Weekly mixes")
            Item(
                Icons.Rounded.AutoAwesome,
                if (generating) "Making your mixes…" else "Refresh mixes now",
                if (s.lastMixGen > 0) "Last updated ${timeAgo(s.lastMixGen)} · automatically every Monday" else "Automatically every Monday",
            ) { graph.generateMixesNow() }
            Toggle(Icons.AutoMirrored.Rounded.PlaylistAddCheck, "Save mixes to Navidrome", "Keep a copy of each mix as a server playlist, so other apps see it too", s.syncMixes) { v ->
                set { it.copy(syncMixes = v) }
            }

            Header("Cover art")
            Item(Icons.Rounded.ImageSearch, "Find missing cover art", "Looks up art on MusicBrainz, Deezer and iTunes") { nav.route("covers") }
            Toggle(Icons.Rounded.Autorenew, "Fix new albums automatically", "Checks for missing art every Monday with your mixes", s.autoCovers) { v ->
                set { it.copy(autoCovers = v) }
            }

            Header("Appearance")
            LayoutPicker(s.layout) { id -> set { it.copy(layout = id) } }
            ThemePicker(current = s.theme, overridden = s.dynamicColor) { id -> set { it.copy(theme = id, dynamicColor = false) } }
            Toggle(Icons.Rounded.Palette, "Use wallpaper colours", "Material You colours on Android 12+ (replaces the theme)", s.dynamicColor) { v -> set { it.copy(dynamicColor = v) } }

            Header("Watch")
            Item(Icons.Rounded.Watch, "Install or update the watch app", "Wear OS remote for this phone, installed over Wi-Fi") { nav.route("watch") }

            Header("Updates")
            Toggle(Icons.Rounded.SystemUpdate, "Check for updates on start", "Looks for new releases on GitHub", s.autoUpdate) { v -> set { it.copy(autoUpdate = v) } }
            Item(Icons.Rounded.Refresh, if (checking) "Checking…" else "Check for updates", "You have version ${BuildConfig.VERSION_NAME}") {
                if (!checking) scope.launch {
                    checking = true
                    val info = runCatching { graph.updater.check() }.getOrNull()
                    checking = false
                    if (info != null) update = info else graph.toast("You're on the latest version")
                }
            }
            Item(Icons.Rounded.Info, "Feynos Music ${BuildConfig.VERSION_NAME}", graph.updater.repo.ifBlank { "Built locally" })
        }
    }

    when (choice) {
        "wifi" -> ChoiceDialog("Wi-Fi quality", listOf(0, 320, 256, 192, 128, 96), s.wifiBitrate, ::bitrateLabel, { choice = null }) { v ->
            set { it.copy(wifiBitrate = v) }
        }
        "mobile" -> ChoiceDialog("Mobile data quality", listOf(0, 320, 256, 192, 128, 96, 64), s.mobileBitrate, ::bitrateLabel, { choice = null }) { v ->
            set { it.copy(mobileBitrate = v) }
        }
        "format" -> ChoiceDialog(
            "Transcode format", listOf("raw", "opus", "mp3", "aac"), s.format,
            { f -> if (f == "raw") "Server default" else f }, { choice = null },
        ) { v -> set { it.copy(format = v) } }
        "cache" -> ChoiceDialog("Streaming cache", listOf(256, 512, 1024, 2048, 4096, 8192), s.cacheMb, { "$it MB" }, { choice = null }) { v ->
            set { it.copy(cacheMb = v) }
        }
    }
    update?.let { UpdateDialog(it) { update = null } }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Sign out?") },
            text = { Text("You'll need your server address and password to sign back in.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    scope.launch { graph.logout() }
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun Item(icon: ImageVector, title: String, subtitle: String?, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { st -> @Composable { Text(st) } },
        leadingContent = { Icon(icon, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
private fun Toggle(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { st -> @Composable { Text(st) } },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            onPick(o)
                            onDismiss()
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o == selected, onClick = {
                            onPick(o)
                            onDismiss()
                        })
                        Text(label(o))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Swatches for each colour theme; tap one to switch. */
@Composable
private fun ThemePicker(current: String, overridden: Boolean, onPick: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Theme", style = MaterialTheme.typography.bodyLarge)
        Text(
            if (overridden) "Wallpaper colours are on. Pick a theme to use it instead." else themeById(current).name,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Themes.forEach { t ->
                val selected = !overridden && t.id == current
                Column(
                    Modifier.width(76.dp).clickable { onPick(t.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(56.dp)
                            .border(if (selected) 3.dp else 1.dp, if (selected) Color(t.accent) else MaterialTheme.colorScheme.outline, CircleShape)
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(Color(t.background)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(t.accent)))
                        if (selected) Icon(Icons.Rounded.Check, null, tint = Color(t.onAccent), modifier = Modifier.size(16.dp))
                    }
                    Text(
                        t.name.substringBefore(" ("), style = MaterialTheme.typography.labelSmall,
                        maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                    )
                    t.name.substringAfter("(", "").removeSuffix(")").takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}
