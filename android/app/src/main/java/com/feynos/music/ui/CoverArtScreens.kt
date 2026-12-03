@file:OptIn(ExperimentalMaterial3Api::class)

package com.feynos.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.Album
import com.feynos.music.data.CoverRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pick artwork for one album from MusicBrainz / Deezer / iTunes. */
@Composable
fun CoverPickerDialog(album: Album, onDismiss: () -> Unit) {
    val r = rememberLoad(album.id) { graph.covers.candidates(album.artist.orEmpty(), album.name) }
    val found by graph.covers.overrides.collectAsStateWithLifecycle()
    val current = found[album.id]
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cover art") },
        text = {
            Column {
                Text(
                    "Tap an image to use it for \"${album.name}\".",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                val list = r.data
                when {
                    list == null && r.error == null -> LoadingBox()
                    list == null || list.isEmpty() -> Text("No artwork found online for this album.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(96.dp),
                        modifier = Modifier.heightIn(max = 380.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(list) { c ->
                            val selected = c.url == current
                            Column(
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable {
                                        graph.covers.set(album, c.url, "manual")
                                        graph.toast("Cover updated")
                                    }
                                    .padding(4.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    WebImage(c.thumb, Modifier.fillMaxSize())
                                }
                                Text(c.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                Text(
                                    listOf(c.title, c.artist).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (current != null) {
                    Spacer(Modifier.height(12.dp))
                    Row {
                        TextButton(enabled = !saving, onClick = {
                            scope.launch {
                                saving = true
                                try {
                                    val where = graph.covers.saveToPhone(album, current)
                                    graph.toast("Saved to $where")
                                } catch (e: Exception) {
                                    graph.toast("Couldn't save: ${e.message}")
                                }
                                saving = false
                            }
                        }) { Text(if (saving) "Saving…" else "Save image") }
                        TextButton(onClick = {
                            graph.covers.clear(album.id)
                            graph.toast("Using the server's artwork")
                        }) { Text("Use server art") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** Scan the whole library for albums without art. */
@Composable
fun CoverArtScreen() {
    val nav = LocalNavi.current
    val scan by graph.covers.scan.collectAsStateWithLifecycle()
    val found by graph.covers.overrides.collectAsStateWithLifecycle()
    val r = rememberLoad(found, scan.running) {
        withContext(Dispatchers.IO) { graph.db.coverRows().filter { it.missing || it.url != null }.sortedBy { it.name.lowercase() } }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Cover art", onBack = { nav.back() })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Find missing cover art", fontWeight = FontWeight.Bold)
                        Text(
                            "Finds albums that only show Navidrome's placeholder and looks up the real cover on " +
                                "MusicBrainz (Cover Art Archive), Deezer and iTunes. Found covers show everywhere in this app, " +
                                "including the lock screen. To fix one by hand, open the album and tap the image icon.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        if (scan.running) {
                            Text("${scan.phase}… ${scan.done}/${scan.total}", style = MaterialTheme.typography.bodyMedium)
                            if (scan.missing > 0) {
                                Text(
                                    "${scan.missing} albums need art · ${scan.found} found so far",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { if (scan.total > 0) scan.done.toFloat() / scan.total else 0f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { graph.covers.stopScan() }) { Text("Stop") }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { graph.covers.startScan(full = false) }) { Text("Scan library") }
                                OutlinedButton(onClick = { graph.covers.startScan(full = true) }) { Text("Re-check everything") }
                            }
                        }
                    }
                }
            }
            val rows = r.data.orEmpty()
            val fixed = rows.filter { it.url != null }
            val notFound = rows.filter { it.url == null && it.missing }
            if (fixed.isNotEmpty()) {
                item { SectionHeader("Fixed (${fixed.size})") }
                items(fixed) { row -> CoverRowItem(row, onClick = { nav.album(row.albumId) }) }
            }
            if (notFound.isNotEmpty()) {
                item { SectionHeader("Still missing (${notFound.size})") }
                items(notFound) { row -> CoverRowItem(row, onClick = { nav.album(row.albumId) }) }
            }
            if (rows.isEmpty() && !scan.running) {
                item { EmptyState(Icons.Rounded.ImageSearch, "Nothing scanned yet", "Tap Scan library to check every album.") }
            }
        }
    }
}

@Composable
private fun CoverRowItem(row: CoverRow, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                row.artist + (row.source?.let { " · ${if (it == "manual") "picked by you" else it}" } ?: " · tap to pick by hand"),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { Cover(row.coverArt, Modifier.size(52.dp), size = 150, albumId = row.albumId) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
