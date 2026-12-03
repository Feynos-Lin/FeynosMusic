@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.*
import com.feynos.music.util.stripHtml
import com.feynos.music.util.timeAgo
import com.feynos.music.util.totalDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ======================= Album =======================

@Composable
fun AlbumScreen(id: String) {
    val nav = LocalNavi.current
    val r = rememberLoad(id) { graph.api.album(id) }
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    var pickCover by remember { mutableStateOf(false) }
    LoadedScreen(r, "") { album ->
        if (pickCover) CoverPickerDialog(album) { pickCover = false }
        val songs = album.song
        val starred = overrides[album.id] ?: (album.starred != null)
        val multiDisc = songs.mapNotNull { it.discNumber }.distinct().size > 1
        val artistId = album.artistId
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    coverId = album.coverArt,
                    title = album.name,
                    subtitle = album.artist.orEmpty(),
                    onSubtitle = if (artistId != null) ({ nav.artist(artistId) }) else null,
                    meta = listOfNotNull("Album", album.year?.toString(), "${songs.size} songs", totalDuration(album.duration)).joinToString(" · "),
                    songs = songs,
                    albumId = album.id,
                ) {
                    IconButton(onClick = { graph.toggleStarId(album.id, starred, "album") }) {
                        Icon(
                            if (starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like album",
                            tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { graph.addToPlaylistRequest.value = songs }) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PinButton(Pin("album", album.id, album.name, album.artist.orEmpty(), album.coverArt))
                    IconButton(onClick = { pickCover = true }) {
                        Icon(Icons.Rounded.ImageSearch, "Find cover art", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            songs.forEachIndexed { i, s ->
                if (multiDisc && s.discNumber != songs.getOrNull(i - 1)?.discNumber) {
                    item {
                        Text(
                            "Disc ${s.discNumber ?: 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                }
                item { SongRow(s, onClick = { graph.player.play(songs, i) }, number = s.track ?: (i + 1), showCover = false) }
            }
            item {
                Text(
                    listOfNotNull(album.genre, album.year?.toString()).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

// ======================= Artist =======================

private data class ArtistPage(val artist: Artist, val info: ArtistInfo?, val top: List<Song>, val collabs: List<Album> = emptyList())

@Composable
fun ArtistScreen(id: String) {
    val r = rememberLoad(id) {
        coroutineScope {
            val a = async { graph.api.artist(id) }
            val info = async { runCatching { graph.api.artistInfo(id) }.getOrNull() }
            val artist = a.await()
            val top = runCatching { graph.api.topSongs(artist.name, 20) }.getOrDefault(emptyList())
            // Albums from entries like "Eminem & D12" that are filed under this artist.
            val collabs = ArtistGroups.membersOf(artist, graph.api)
                .map { m -> async { runCatching { graph.api.artist(m.id).album }.getOrDefault(emptyList()) } }
                .awaitAll().flatten().distinctBy { it.id }.filter { c -> artist.album.none { it.id == c.id } }
                .sortedByDescending { it.year ?: 0 }
            ArtistPage(artist, info.await(), top, collabs)
        }
    }
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LoadedScreen(r, r.data?.artist?.name ?: "") { page ->
        val artist = page.artist
        val starred = overrides[artist.id] ?: (artist.starred != null)
        var showAll by remember { mutableStateOf(false) }
        var bioExpanded by remember { mutableStateOf(false) }
        val albums = artist.album.sortedByDescending { it.year ?: 0 }
        val image = page.info?.largeImageUrl?.takeIf { it.startsWith("http") && !it.contains("2a96cbd8b46e442fc41c2b86b821562f") }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(1.5f)) {
                    if (image != null) WebImage(image, Modifier.fillMaxSize())
                    else Cover(artist.coverArt, Modifier.fillMaxSize(), size = 1000, shape = RoundedCornerShape(0.dp), placeholder = Icons.Rounded.Person)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background)),
                        ),
                    )
                    Text(
                        artist.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { graph.toggleStarId(artist.id, starred, "artist") }, modifier = Modifier.padding(start = 8.dp)) {
                        Text(if (starred) "Following" else "Follow")
                    }
                    IconButton(onClick = { graph.startArtistRadio(artist.id, artist.name) }) { Icon(Icons.Rounded.Radio, "Artist radio") }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        scope.launch {
                            val all = coroutineScope {
                                (artist.album + page.collabs).map { al -> async { runCatching { graph.api.album(al.id).song }.getOrDefault(emptyList()) } }
                                    .awaitAll().flatten()
                            }
                            graph.player.play(all, shuffle = true)
                        }
                    }) { Icon(Icons.Rounded.Shuffle, "Shuffle all", modifier = Modifier.size(28.dp)) }
                    FilledIconButton(
                        onClick = { graph.player.play(page.top.ifEmpty { albums.firstOrNull()?.song ?: emptyList() }) },
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Rounded.PlayArrow, "Play", modifier = Modifier.size(32.dp)) }
                }
            }
            if (page.top.isNotEmpty()) {
                item { SectionHeader("Popular") }
                val shown = if (showAll) page.top else page.top.take(5)
                itemsIndexed(shown) { i, s -> SongRow(s, onClick = { graph.player.play(page.top, i) }, number = i + 1) }
                if (page.top.size > 5) {
                    item {
                        TextButton(onClick = { showAll = !showAll }, modifier = Modifier.padding(start = 8.dp)) {
                            Text(if (showAll) "Show less" else "See more")
                        }
                    }
                }
            }
            if (albums.isNotEmpty()) {
                item { SectionHeader("Discography") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(albums) { a -> AlbumCard(a, subtitle = listOfNotNull(a.year?.toString(), "Album").joinToString(" · ")) }
                    }
                }
            }
            if (page.collabs.isNotEmpty()) {
                item { SectionHeader("Collaborations") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(page.collabs) { a -> AlbumCard(a, subtitle = listOfNotNull(a.year?.toString(), a.artist).joinToString(" · ")) }
                    }
                }
            }
            val similar = page.info?.similarArtist.orEmpty()
            if (similar.isNotEmpty()) {
                item { SectionHeader("Fans also like") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) { items(similar) { a -> ArtistCircle(a) } }
                }
            }
            val bio = page.info?.biography?.let { stripHtml(it) }.orEmpty()
            if (bio.isNotBlank()) {
                item { SectionHeader("About") }
                item {
                    Text(
                        bio, maxLines = if (bioExpanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { bioExpanded = !bioExpanded }.padding(16.dp),
                    )
                }
            }
        }
    }
}

// ======================= Playlist =======================

@Composable
fun PlaylistScreen(id: String) {
    val nav = LocalNavi.current
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val r = rememberLoad(id, version) { graph.api.playlist(id) }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    LoadedScreen(r, "") { pl ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    coverId = pl.coverArt, title = pl.name,
                    subtitle = pl.comment?.takeIf { it.isNotBlank() } ?: pl.owner?.let { "by $it" }.orEmpty(),
                    meta = "Playlist · ${pl.entry.size} songs · ${totalDuration(pl.duration)}",
                    songs = pl.entry,
                ) {
                    PinButton(Pin("playlist", pl.id, pl.name, "Playlist · ${pl.entry.size} songs", pl.coverArt))
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (pl.entry.isEmpty()) {
                item { EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "This playlist is empty", "Add songs with the ⋮ menu on any track.") }
            }
            itemsIndexed(pl.entry) { i, s ->
                SongRow(s, onClick = { graph.player.play(pl.entry, i) }, extraMenu = { close ->
                    DropdownMenuItem(
                        text = { Text("Remove from this playlist") },
                        leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) },
                        onClick = {
                            close()
                            scope.launch {
                                try {
                                    graph.api.removeFromPlaylist(pl.id, listOf(i))
                                    graph.bump()
                                } catch (e: Exception) {
                                    graph.toast("Couldn't remove: ${e.message}")
                                }
                            }
                        },
                    )
                })
            }
        }
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Delete \"${pl.name}\"?") },
                text = { Text("This removes the playlist from your Navidrome server.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        scope.launch {
                            try {
                                graph.api.deletePlaylist(pl.id)
                                graph.bump()
                                graph.toast("Playlist deleted")
                                nav.back()
                            } catch (e: Exception) {
                                graph.toast("Couldn't delete: ${e.message}")
                            }
                        }
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            )
        }
    }
}

// ======================= Mix (generated) =======================

@Composable
fun MixScreen(id: String) {
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val r = rememberLoad(id, version) {
        withContext(Dispatchers.IO) {
            val m = graph.db.mix(id) ?: error("This mix has been refreshed. Open it again from For You.")
            m to graph.db.mixSongs(id)
        }
    }
    LoadedScreen(r, "") { (mix, songs) ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    coverId = mix.coverArt, title = mix.title, subtitle = mix.description,
                    meta = "Made for you · ${songs.size} songs · updated ${timeAgo(mix.createdAt)}",
                    songs = songs, cover = { MixArt(mix, Modifier.fillMaxSize()) },
                ) {
                    IconButton(onClick = { graph.saveAsPlaylist("Feynos · ${mix.title}", songs) }) {
                        Icon(Icons.Rounded.CloudUpload, "Save to Navidrome", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            itemsIndexed(songs) { i, s -> SongRow(s, onClick = { graph.player.play(songs, i) }) }
        }
    }
}

// ======================= ListenBrainz playlist =======================

@Composable
fun LbPlaylistScreen(mbid: String) {
    val r = rememberLoad(mbid) { graph.lb.playlist(mbid) ?: error("Playlist not found on ListenBrainz") }
    val matches = remember(mbid) { mutableStateMapOf<Int, Song?>() }
    var done by remember(mbid) { mutableStateOf(false) }
    LaunchedEffect(r.data) {
        val pl = r.data ?: return@LaunchedEffect
        graph.matcher.matchAll(pl.second) { i, s -> matches[i] = s }
        done = true
    }
    LoadedScreen(r, "") { (title, tracks) ->
        val songs = tracks.indices.mapNotNull { matches[it] }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    coverId = songs.firstOrNull()?.coverArt, title = title, subtitle = "ListenBrainz",
                    meta = if (done) "${songs.size} of ${tracks.size} tracks are in your library" else "Finding tracks in your library… ${matches.size}/${tracks.size}",
                    songs = songs,
                ) {
                    IconButton(onClick = { graph.saveAsPlaylist(title.substringBefore(" for ").trim().ifBlank { title }, songs) }, enabled = songs.isNotEmpty()) {
                        Icon(Icons.Rounded.CloudUpload, "Save to Navidrome", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            itemsIndexed(tracks) { i, t ->
                val s = matches[i]
                if (s != null) {
                    SongRow(s, onClick = { graph.player.play(songs, songs.indexOf(s).coerceAtLeast(0)) })
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (matches.containsKey(i)) Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            else CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f).alpha(0.5f)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (matches.containsKey(i)) "${t.artist} · not in your library" else t.artist,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ======================= Genre / album lists / liked / downloads =======================

@Composable
fun GenreScreen(name: String) {
    val r = rememberLoad(name) {
        coroutineScope {
            val songs = async { graph.api.songsByGenre(name, 300) }
            val albums = async { runCatching { graph.api.albumList("byGenre", 30, genre = name) }.getOrDefault(emptyList()) }
            songs.await() to albums.await()
        }
    }
    LoadedScreen(r, name) { (songs, albums) ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                CollectionHeader(
                    coverId = null, title = name, subtitle = "Genre", meta = "${songs.size} songs", songs = songs,
                    cover = { GradientTile(name, Icons.Rounded.Equalizer, Modifier.fillMaxSize(), seed = name) },
                )
            }
            if (albums.isNotEmpty()) {
                item { SectionHeader("Albums") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(albums) { a -> AlbumCard(a) }
                    }
                }
                item { SectionHeader("Songs") }
            }
            itemsIndexed(songs) { i, s -> SongRow(s, onClick = { graph.player.play(songs, i) }) }
        }
    }
}

@Composable
fun AlbumsScreen(type: String) {
    val nav = LocalNavi.current
    val title = when (type) {
        "newest" -> "Recently added"
        "recent" -> "Recently played"
        "frequent" -> "Most played"
        "starred" -> "Liked albums"
        "random" -> "Random albums"
        "highest" -> "Top rated"
        else -> "Albums"
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = { nav.back() })
        AlbumGrid(type)
    }
}

@Composable
fun LikedScreen() {
    val nav = LocalNavi.current
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val r = rememberLoad(version) { graph.api.starred() }
    var tab by remember { mutableIntStateOf(0) }
    LoadedScreen(r, "") { st ->
        Column(Modifier.fillMaxSize()) {
            ChipRow(listOf("Songs (${st.song.size})", "Albums (${st.album.size})", "Artists (${st.artist.size})"), tab) { tab = it }
            when (tab) {
                0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        CollectionHeader(
                            coverId = null, title = "Liked Songs", subtitle = "", meta = "${st.song.size} songs", songs = st.song,
                            cover = { GradientTile("Liked", Icons.Rounded.Favorite, Modifier.fillMaxSize(), seed = "liked-songs") },
                        )
                    }
                    itemsIndexed(st.song) { i, s -> SongRow(s, onClick = { graph.player.play(st.song, i) }) }
                }
                1 -> if (st.album.isEmpty()) EmptyState(Icons.Rounded.Album, "No liked albums", "Tap the heart on an album to save it here.")
                else androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    items(st.album.size) { i -> AlbumCard(st.album[i], Modifier.fillMaxWidth()) }
                }
                else -> if (st.artist.isEmpty()) EmptyState(Icons.Rounded.Person, "No followed artists", "Follow artists to see them here.")
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(st.artist) { a ->
                        ListItem(
                            headlineContent = { Text(a.name) },
                            supportingContent = { Text("${a.albumCount} albums") },
                            leadingContent = { Cover(a.coverArt, Modifier.size(48.dp), size = 150, shape = CircleShape, placeholder = Icons.Rounded.Person) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { nav.artist(a.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen() {
    val nav = LocalNavi.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Downloads", onBack = { nav.back() })
        DownloadsContent()
    }
}
