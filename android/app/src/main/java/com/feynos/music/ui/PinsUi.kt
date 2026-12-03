package com.feynos.music.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.Pin

/** Pin / unpin button for album and playlist pages. */
@Composable
fun PinButton(pin: Pin) {
    val pins by graph.pins.list.collectAsStateWithLifecycle()
    val pinned = pins.any { it.id == pin.id }
    IconButton(onClick = {
        val now = graph.pins.toggle(pin)
        graph.toast(if (now) "Pinned to Home" else "Unpinned from Home")
    }) {
        Icon(
            if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
            if (pinned) "Unpin from Home" else "Pin to Home",
            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The "Pinned" row at the top of Home. */
fun LazyListScope.pinnedRow(pins: List<Pin>) {
    if (pins.isEmpty()) return
    item { SectionHeader("Pinned") }
    item {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(pins, key = { it.id }) { p -> PinCard(p, first = p == pins.first(), last = p == pins.last()) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinCard(p: Pin, first: Boolean, last: Boolean) {
    val nav = LocalNavi.current
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.width(150.dp).clip(RoundedCornerShape(8.dp))
                .combinedClickable(
                    onClick = { if (p.kind == "playlist") nav.playlist(p.id) else nav.album(p.id) },
                    onLongClick = { menu = true },
                )
                .padding(4.dp),
        ) {
            Cover(
                p.coverArt, Modifier.fillMaxWidth().aspectRatio(1f), size = 400,
                placeholder = if (p.kind == "playlist") Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.Album,
                albumId = if (p.kind == "album") p.id else null,
            )
            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(
                p.subtitle.ifBlank { if (p.kind == "playlist") "Playlist" else "Album" }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Unpin") }, leadingIcon = { Icon(Icons.Outlined.PushPin, null) }, onClick = {
                menu = false
                graph.pins.remove(p.id)
            })
            if (!first) DropdownMenuItem(text = { Text("Move left") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }, onClick = {
                menu = false
                graph.pins.move(p.id, -1)
            })
            if (!last) DropdownMenuItem(text = { Text("Move right") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, null) }, onClick = {
                menu = false
                graph.pins.move(p.id, 1)
            })
        }
    }
}
