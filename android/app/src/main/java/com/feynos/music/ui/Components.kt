@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import android.net.Uri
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.compose.runtime.LaunchedEffect
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.feynos.music.App
import com.feynos.music.Graph
import com.feynos.music.data.*
import com.feynos.music.util.*
import kotlinx.coroutines.CancellationException

val graph: Graph get() = App.graph

// ---------------- Navigation ----------------

class Navi(val nav: NavHostController, private val beforeNavigate: () -> Unit) {
    private fun go(route: String) {
        beforeNavigate()
        nav.navigate(route)
    }

    fun album(id: String) = go("album/${Uri.encode(id)}")
    fun artist(id: String) = go("artist/${Uri.encode(id)}")
    fun playlist(id: String) = go("playlist/${Uri.encode(id)}")
    fun mix(id: String) = go("mix/${Uri.encode(id)}")
    fun lbPlaylist(mbid: String) = go("lb/${Uri.encode(mbid)}")
    fun genre(name: String) = go("genre/${Uri.encode(name)}")
    fun albums(type: String) = go("albums/${Uri.encode(type)}")
    fun route(route: String) = go(route)
    fun back() {
        nav.popBackStack()
    }
}

val LocalNavi = staticCompositionLocalOf<Navi> { error("Navi not provided") }

// ---------------- Async loading ----------------

class LoadResult<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var version by mutableIntStateOf(0)
    fun reload() {
        version++
    }
}

@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): LoadResult<T> {
    val r = remember(*keys) { LoadResult<T>() }
    LaunchedEffect(*keys, r.version) {
        r.loading = true
        r.error = null
        try {
            r.data = block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            r.error = e.message ?: e.toString()
        } finally {
            r.loading = false
        }
    }
    return r
}

// ---------------- Images ----------------

@Composable
fun Cover(
    id: String?,
    modifier: Modifier = Modifier,
    size: Int = 300,
    shape: Shape = RoundedCornerShape(6.dp),
    placeholder: ImageVector = Icons.Rounded.MusicNote,
    albumId: String? = null,
) {
    val ctx = LocalContext.current
    val found by graph.covers.overrides.collectAsStateWithLifecycle()
    val override = (albumId ?: albumIdFromCover(id))?.let { found[it] }
    val url = override ?: remember(id, size) { graph.coverUrl(id, size) }
    val cacheKey = if (override != null) "o:$override" else "c:$id:$size"
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(
            placeholder, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxSize(0.4f),
        )
        if (url != null) {
            val request = remember(url) {
                ImageRequest.Builder(ctx).data(url)
                    .memoryCacheKey(cacheKey).diskCacheKey(cacheKey)
                    .crossfade(true).build()
            }
            AsyncImage(
                model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (override == null) graph.covers.requestLookup(albumId ?: albumIdFromCover(id)) },
            )
        } else if (albumId != null) {
            LaunchedEffect(albumId) { graph.covers.requestLookup(albumId) }
        }
    }
}

@Composable
fun WebImage(url: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(ctx).data(url).crossfade(true).build() },
        contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier,
    )
}

fun colorFor(seed: String): Color {
    val palette = listOf(
        0xFF6C3CE0, 0xFF1E88E5, 0xFF00897B, 0xFFE53935, 0xFFF4511E, 0xFF8E24AA,
        0xFF3949AB, 0xFF43A047, 0xFFD81B60, 0xFF6D4C41, 0xFF00ACC1, 0xFFC0CA33,
    )
    return Color(palette[(seed.hashCode() and 0x7fffffff) % palette.size])
}

@Composable
fun MixArt(mix: Mix, modifier: Modifier = Modifier) {
    val c = colorFor(mix.id + mix.title)
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(listOf(c, lerp(c, Color.Black, 0.6f))))) {
        if (mix.coverArt != null) {
            Cover(
                mix.coverArt,
                Modifier.fillMaxSize(0.55f).align(Alignment.BottomEnd).padding(10.dp).alpha(0.9f),
                size = 300, shape = RoundedCornerShape(6.dp),
            )
        }
        Text(
            mix.title,
            color = Color.White,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).fillMaxWidth(0.85f),
        )
        Box(Modifier.align(Alignment.BottomStart).padding(12.dp).width(28.dp).height(4.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun GradientTile(title: String, icon: ImageVector, modifier: Modifier = Modifier, seed: String = title) {
    val c = colorFor(seed)
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(listOf(c, lerp(c, Color.White, 0.35f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.fillMaxSize(0.38f))
    }
}

// ---------------- Rows & cards ----------------

@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showCover: Boolean = true,
    subtitle: String? = null,
    extraMenu: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    val ps by graph.player.state.collectAsStateWithLifecycle()
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    val current = ps.song?.id == song.id
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) {
                if (current && ps.isPlaying) Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                else Text("$number", color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (showCover) {
            Cover(song.coverArt, Modifier.size(48.dp), size = 150, shape = RoundedCornerShape(4.dp), albumId = song.albumId)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (song.id in downloads) {
                    Icon(Icons.Rounded.DownloadDone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    subtitle ?: song.artist.orEmpty(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            SongMenu(song, menu, { menu = false }, extraMenu)
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onDismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, null) },
        onClick = {
            onDismiss()
            action()
        },
    )
}

@Composable
fun SongMenu(song: Song, expanded: Boolean, onDismiss: () -> Unit, extra: (@Composable (() -> Unit) -> Unit)? = null) {
    val nav = LocalNavi.current
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    val starred = overrides[song.id] ?: (song.starred != null)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuItem("Play next", Icons.AutoMirrored.Rounded.PlaylistPlay, onDismiss) {
            graph.player.playNext(listOf(song)); graph.toast("Playing next")
        }
        MenuItem("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic, onDismiss) {
            graph.player.addToQueue(listOf(song)); graph.toast("Added to queue")
        }
        MenuItem("Start radio", Icons.Rounded.Radio, onDismiss) { graph.startRadio(song) }
        MenuItem(if (starred) "Remove from Liked" else "Like", if (starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, onDismiss) {
            graph.toggleStar(song)
        }
        MenuItem("Add to playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, onDismiss) { graph.addToPlaylistRequest.value = listOf(song) }
        if (song.id in downloads) MenuItem("Remove download", Icons.Rounded.DeleteOutline, onDismiss) { graph.removeDownload(song) }
        else MenuItem("Download", Icons.Rounded.Download, onDismiss) { graph.download(listOf(song)) }
        song.albumId?.let { id -> MenuItem("Go to album", Icons.Rounded.Album, onDismiss) { nav.album(id) } }
        song.artistId?.let { id -> MenuItem("Go to artist", Icons.Rounded.Person, onDismiss) { nav.artist(id) } }
        extra?.invoke(onDismiss)
    }
}

@Composable
fun AlbumCard(album: Album, modifier: Modifier = Modifier.width(150.dp), subtitle: String? = null) {
    val nav = LocalNavi.current
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable { nav.album(album.id) }.padding(4.dp)) {
        Cover(album.coverArt, Modifier.fillMaxWidth().aspectRatio(1f), size = 400, placeholder = Icons.Rounded.Album, albumId = album.id)
        Text(
            album.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            subtitle ?: album.artist.orEmpty(), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ArtistCircle(artist: Artist, modifier: Modifier = Modifier.width(120.dp)) {
    val nav = LocalNavi.current
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = artist.id.isNotBlank()) { nav.artist(artist.id) }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (artist.coverArt != null || artist.artistImageUrl.isNullOrBlank()) {
                Cover(artist.coverArt, Modifier.fillMaxSize(), size = 300, shape = CircleShape, placeholder = Icons.Rounded.Person)
            } else {
                WebImage(artist.artistImageUrl.orEmpty(), Modifier.fillMaxSize().clip(CircleShape))
            }
        }
        Text(
            artist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        Text("Artist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MixCard(mix: Mix, modifier: Modifier = Modifier.width(150.dp)) {
    val nav = LocalNavi.current
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable { nav.mix(mix.id) }.padding(4.dp)) {
        MixArt(mix, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            mix.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
fun SongCard(song: Song, onClick: () -> Unit, modifier: Modifier = Modifier.width(140.dp)) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(4.dp)) {
        Cover(song.coverArt, Modifier.fillMaxWidth().aspectRatio(1f), size = 400, albumId = song.albumId)
        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(song.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SectionHeader(title: String, onSeeAll: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onSeeAll != null) TextButton(onClick = onSeeAll) { Text("See all") }
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        else Spacer(Modifier.width(12.dp))
        Text(
            title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun ErrorBox(message: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/** Generic "loads, then shows" screen with a back button. */
@Composable
fun <T> LoadedScreen(r: LoadResult<T>, title: String, actions: @Composable RowScope.() -> Unit = {}, content: @Composable (T) -> Unit) {
    val nav = LocalNavi.current
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = { nav.back() }, actions = actions)
        val d = r.data
        val err = r.error
        when {
            d != null -> content(d)
            err != null -> ErrorBox(err) { r.reload() }
            else -> LoadingBox()
        }
    }
}

/** Big header used by albums, playlists, mixes. */
@Composable
fun CollectionHeader(
    coverId: String?,
    title: String,
    subtitle: String,
    meta: String,
    songs: List<Song>,
    onSubtitle: (() -> Unit)? = null,
    cover: (@Composable () -> Unit)? = null,
    albumId: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    val allDownloaded = songs.isNotEmpty() && songs.all { it.id in downloads }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(0.62f).widthIn(max = 300.dp).aspectRatio(1f).shadow(18.dp, RoundedCornerShape(8.dp))) {
            if (cover != null) cover() else Cover(coverId, Modifier.fillMaxSize(), size = 800, shape = RoundedCornerShape(8.dp), albumId = albumId)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.titleSmall,
                color = if (onSubtitle != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).then(if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier),
            )
        }
        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            actions()
            IconButton(onClick = { graph.download(songs) }) {
                Icon(
                    if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download, "Download",
                    tint = if (allDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { graph.player.addToQueue(songs); graph.toast("Added to queue") }) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { graph.player.play(songs, shuffle = true) }, enabled = songs.isNotEmpty()) {
                Icon(Icons.Rounded.Shuffle, "Shuffle", modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(8.dp))
            FilledIconButton(onClick = { graph.player.play(songs) }, enabled = songs.isNotEmpty(), modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.PlayArrow, "Play", modifier = Modifier.size(32.dp))
            }
        }
    }
}

@Composable
fun ChipRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(options) { i, label ->
            FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(label) })
        }
    }
}
