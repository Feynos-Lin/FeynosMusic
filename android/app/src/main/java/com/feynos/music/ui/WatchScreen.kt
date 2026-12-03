package com.feynos.music.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Settings > Watch: installs and updates the Feynos Music watch app over Wi-Fi. */
@Composable
fun WatchScreen() {
    val nav = LocalNavi.current
    val inst = graph.watchInstaller
    val scope = rememberCoroutineScope()
    val pairing by inst.pairing.collectAsStateWithLifecycle()
    val connect by inst.connect.collectAsStateWithLifecycle()
    var paired by remember { mutableStateOf(inst.paired) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var latest by remember { mutableStateOf<String?>(null) }
    var onWatch by remember { mutableStateOf<String?>(null) }

    // Pairing fields (filled in automatically when the watch is found).
    var pairAddr by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    // Install address (the one on the watch's Wireless debugging screen).
    var addr by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        inst.startDiscovery()
        onDispose { inst.stopDiscovery() }
    }
    LaunchedEffect(Unit) { latest = runCatching { inst.latestRelease()?.version }.getOrNull() }
    LaunchedEffect(pairing) { pairing.firstOrNull()?.let { if (pairAddr.isBlank()) pairAddr = "${it.host}:${it.port}" } }
    LaunchedEffect(connect) {
        val pick = connect.firstOrNull { it.host == inst.lastHost } ?: connect.firstOrNull()
        if (pick != null && addr.isBlank()) addr = "${pick.host}:${pick.port}"
    }

    fun split(s: String): Pair<String, Int>? {
        val t = s.trim()
        val i = t.lastIndexOf(':')
        if (i <= 0) return null
        val port = t.substring(i + 1).toIntOrNull() ?: return null
        return t.substring(0, i) to port
    }

    fun doWork(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                block()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            busy = false
            status = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Watch app", onBack = { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Installs Feynos Music on your Wear OS watch (like the OnePlus Watch 2) straight from this phone, over Wi-Fi. " +
                    "The watch app is a remote for this phone: what's playing, controls, volume, up next and your library.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            latest?.let { Text("Newest watch app: $it" + (onWatch?.let { w -> " · on your watch: $w" } ?: ""), fontWeight = FontWeight.Bold) }

            StepCard(1, "Turn on wireless debugging on the watch") {
                Text("• Settings › System › About › Versions: tap Build number 7 times.")
                Text("• Settings › Developer options: turn on ADB debugging, then Wireless debugging.")
                Text("• Make sure the watch and this phone are on the same Wi-Fi.")
            }

            StepCard(2, if (paired) "Pair (done)" else "Pair this phone with the watch") {
                if (paired) {
                    Text("This phone is paired. Pair again only if installing says it isn't allowed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("On the watch, open Wireless debugging › Pair new device. Enter the code it shows.")
                if (pairing.isNotEmpty()) Text("Found: ${pairing.joinToString { "${it.host}:${it.port}" }}", color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(pairAddr, { pairAddr = it }, label = { Text("Pairing IP address & port") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("6-digit pairing code") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                Button(enabled = !busy && code.length == 6 && split(pairAddr) != null, onClick = {
                    val (h, p) = split(pairAddr)!!
                    doWork {
                        status = "Pairing…"
                        graph.watchInstaller.pair(h, p, code)
                        paired = true
                        code = ""
                        graph.toast("Paired with the watch")
                    }
                }) { Text("Pair") }
            }

            StepCard(3, "Install or update") {
                Text("Use the IP address & port shown at the top of the watch's Wireless debugging screen (not the pairing one).")
                if (connect.isNotEmpty()) Text("Found: ${connect.joinToString { "${it.host}:${it.port}" }}", color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(addr, { addr = it }, label = { Text("Watch IP address & port") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy && split(addr) != null, onClick = {
                        val (h, p) = split(addr)!!
                        doWork {
                            val v = graph.watchInstaller.install(h, p) { status = it }
                            onWatch = v
                            graph.toast("Watch app $v installed")
                        }
                    }) { Text(if (onWatch == null) "Install on watch" else "Update watch app") }
                    OutlinedButton(enabled = !busy && split(addr) != null, onClick = {
                        val (h, p) = split(addr)!!
                        doWork {
                            status = "Checking the watch…"
                            onWatch = graph.watchInstaller.installedVersion(h, p) ?: "not installed"
                        }
                    }) { Text("Check watch") }
                }
            }

            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(status ?: "Working…")
                }
            }
            error?.let { e ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("That didn't work", fontWeight = FontWeight.Bold)
                        Text(e)
                        Text(
                            "Check that wireless debugging is still on (the watch turns it off when it changes Wi-Fi or restarts), " +
                                "that the address matches the watch screen, and try pairing again.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Text(
                "When you're done, you can turn ADB debugging off on the watch to save battery. Turn it back on to update.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StepCard(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$n. $title", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
