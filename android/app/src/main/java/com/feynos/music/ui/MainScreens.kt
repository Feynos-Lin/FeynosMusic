@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

// ======================= Login =======================

@Composable
fun LoginScreen() {
    var server by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun submit() {
        if (busy || server.isBlank() || user.isBlank()) return
        focus.clearFocus()
        scope.launch {
            busy = true
            error = null
            try {
                graph.login(server, user, pass)
            } catch (e: Exception) {
                error = e.message ?: "Couldn't connect"
            }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.background)))
            .statusBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.height(48.dp))
        Box(
            Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(44.dp)) }
        Spacer(Modifier.height(20.dp))
        Text("Feynos Music", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
        Text("Sign in to your Navidrome server", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(
            value = server, onValueChange = { server = it }, singleLine = true,
            label = { Text("Server address") }, placeholder = { Text("music.example.com or 192.168.1.10:4533") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = user, onValueChange = { user = it }, singleLine = true, label = { Text("Username") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { submit() }, enabled = !busy && server.isNotBlank() && user.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("Connect")
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Tip: if you leave out http:// or https://, both are tried. Your password is never stored, only a salted token.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ======================= Home =======================

private data class HomeData(
    val genres: List<Genre>,
    val quickPicks: List<Song>,
    val recent: List<Song>,
    val mixes: List<Mix>,
    val newest: List<Album>,
    val frequent: List<Album>,
    val recentAlbums: List<Album>,
    val random: List<Album>,
    val starred: List<Album>,
    val serverError: String?,
)

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun HomeScreen() {
    val nav = LocalNavi.current
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val data = rememberLoad(version) {
        coroutineScope {
            val recent = async(Dispatchers.IO) { graph.db.recentSongs(20) }
            val mixes = async(Dispatchers.IO) { graph.db.mixes() }
            var err: String? = null
            suspend fun albums(type: String): List<Album> = try {
                graph.api.albumList(type, 20)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message
                emptyList()
            }
            val newest = async { albums("newest") }
            val frequent = async { albums("frequent") }
            val recentAlbums = async { albums("recent") }
            val random = async { albums("random") }
            val starred = async { albums("starred") }
            val genres = async { runCatching { graph.api.genres().sortedByDescending { it.songCount }.take(14) }.getOrDefault(emptyList()) }
            val m = mixes.await()
            val picks = async(Dispatchers.IO) {
                (m.firstOrNull()?.let { graph.db.mixSongs(it.id) }.orEmpty() + recent.await()).distinctBy { it.id }.take(20)
            }
            HomeData(
                genres.await(), picks.await(),
                recent.await(), mixes.await(), newest.await(), frequent.await(),
                recentAlbums.await(), random.await(), starred.await(), err,
            )
        }
    }
    val d = data.data
    val layout = LocalUiLayout.current
    val pins by graph.pins.list.collectAsStateWithLifecycle()
    PullToRefreshBox(isRefreshing = data.loading && d != null, onRefresh = { data.reload() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { HomeHeader(layout) }
            pinnedRow(pins)
            if (d == null) {
                item { if (data.error != null) ErrorBox(data.error ?: "") { data.reload() } else LoadingBox() }
                return@LazyColumn
            }
            if (d.serverError != null && d.newest.isEmpty() && d.random.isEmpty()) {
                item {
                    ErrorBox("Can't reach your server right now (${d.serverError}). Downloaded music still plays.") { data.reload() }
                }
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = { nav.route("downloads") }) { Text("Open downloads") }
                    }
                }
            }
            when (layout) {
                UiLayout.APPLE -> { appleHome(d, nav); return@LazyColumn }
                UiLayout.YOUTUBE -> { youtubeHome(d, nav); return@LazyColumn }
                UiLayout.SPOTIFY -> item { SpotifyChips() }
                else -> {}
            }
            item { QuickGrid(d, if (layout == UiLayout.SPOTIFY) 8 else 6) }
            if (d.mixes.isNotEmpty()) {
                item { SectionHeader("Made for you") { nav.route("foryou") } }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(d.mixes) { m -> MixCard(m) }
                    }
                }
            }
            if (d.recent.isNotEmpty()) {
                item { SectionHeader("Jump back in") { nav.route("history") } }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(d.recent) { i, s -> SongCard(s, onClick = { graph.player.play(d.recent, i) }) }
                    }
                }
            }
            albumRow("Recently played albums", d.recentAlbums) { nav.albums("recent") }
            albumRow("Recently added", d.newest) { nav.albums("newest") }
            albumRow("Your most played", d.frequent) { nav.albums("frequent") }
            albumRow("Liked albums", d.starred) { nav.albums("starred") }
            albumRow("Something different", d.random) { nav.albums("random") }
        }
    }
}

@Composable
private fun HomeHeader(layout: UiLayout) {
    val nav = LocalNavi.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (layout) {
            UiLayout.APPLE -> Text("Listen Now", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            UiLayout.YOUTUBE -> Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("Music", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            else -> Text(greeting(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        if (layout == UiLayout.YOUTUBE) IconButton(onClick = { nav.route("search") }) { Icon(Icons.Rounded.Search, "Search") }
        IconButton(onClick = { nav.route("jam") }) { Icon(Icons.Rounded.Groups, "Jam") }
        IconButton(onClick = { nav.route("history") }) { Icon(Icons.Rounded.History, "History") }
        if (layout != UiLayout.YOUTUBE) IconButton(onClick = { nav.route("stats") }) { Icon(Icons.Rounded.BarChart, "Stats") }
        IconButton(onClick = { nav.route("settings") }) { Icon(Icons.Rounded.Settings, "Settings") }
    }
}

/** Spotify-style filter chips under the greeting. */
@Composable
private fun SpotifyChips() {
    val nav = LocalNavi.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(selected = true, onClick = {}, label = { Text("Music") }) }
        item { FilterChip(selected = false, onClick = { nav.route("foryou") }, label = { Text("Made for you") }) }
        item { FilterChip(selected = false, onClick = { nav.route("liked") }, label = { Text("Liked") }) }
        item { FilterChip(selected = false, onClick = { nav.route("downloads") }, label = { Text("Downloaded") }) }
        item { FilterChip(selected = false, onClick = { nav.route("stats") }, label = { Text("Stats") }) }
    }
}

/** Apple Music-style Listen Now: big Top Picks cards, then larger shelves. */
private fun LazyListScope.appleHome(d: HomeData, nav: Navi) {
    if (d.mixes.isNotEmpty()) {
        item { SectionHeader("Top Picks for You") { nav.route("foryou") } }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(d.mixes) { m ->
                    Column(Modifier.width(250.dp)) {
                        Text("MADE FOR YOU", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.size(250.dp, 310.dp).shadow(10.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable { nav.mix(m.id) }) {
                            MixArt(m, Modifier.fillMaxSize())
                            Box(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                                    .padding(14.dp),
                            ) {
                                Text(m.description, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    if (d.recent.isNotEmpty()) {
        item { SectionHeader("Recently Played") { nav.route("history") } }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(d.recent) { i, s -> SongCard(s, onClick = { graph.player.play(d.recent, i) }, modifier = Modifier.width(170.dp)) }
            }
        }
    }
    bigAlbumRow("Recently Added", d.newest) { nav.albums("newest") }
    bigAlbumRow("Heavy Rotation", d.frequent) { nav.albums("frequent") }
    bigAlbumRow("Your Favorites", d.starred) { nav.albums("starred") }
    bigAlbumRow("Discover", d.random) { nav.albums("random") }
}

private fun LazyListScope.bigAlbumRow(title: String, albums: List<Album>, onSeeAll: () -> Unit) {
    if (albums.isEmpty()) return
    item { SectionHeader(title, onSeeAll) }
    item {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(albums) { a -> AlbumCard(a, Modifier.width(170.dp)) }
        }
    }
}

/** YouTube Music-style Home: mood chips, Listen again, Quick picks. */
private fun LazyListScope.youtubeHome(d: HomeData, nav: Navi) {
    if (d.genres.isNotEmpty()) {
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(d.genres) { g ->
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.1f))
                            .clickable { nav.genre(g.value) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text(g.value, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
    if (d.recent.isNotEmpty() || d.recentAlbums.isNotEmpty()) {
        item { SectionHeader("Listen again") { nav.route("history") } }
        item {
            LazyHorizontalGrid(
                rows = GridCells.Fixed(2), modifier = Modifier.height(340.dp),
                contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(d.recentAlbums.take(8)) { a -> AlbumCard(a, Modifier.width(118.dp)) }
                itemsIndexed(d.recent.take(12)) { i, s -> SongCard(s, onClick = { graph.player.play(d.recent, i) }, modifier = Modifier.width(118.dp)) }
            }
        }
    }
    if (d.quickPicks.isNotEmpty()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quick picks", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { graph.player.play(d.quickPicks) }) { Text("Play all") }
            }
        }
        item {
            LazyHorizontalGrid(rows = GridCells.Fixed(4), modifier = Modifier.height(256.dp)) {
                itemsIndexed(d.quickPicks) { i, s -> SongRow(s, onClick = { graph.player.play(d.quickPicks, i) }, modifier = Modifier.width(320.dp)) }
            }
        }
    }
    if (d.mixes.isNotEmpty()) {
        item { SectionHeader("Mixed for you") { nav.route("foryou") } }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(d.mixes) { m -> MixCard(m, Modifier.width(170.dp)) }
            }
        }
    }
    albumRow("Albums for you", d.random) { nav.albums("random") }
    albumRow("New releases", d.newest) { nav.albums("newest") }
    albumRow("Your favorites", d.frequent) { nav.albums("frequent") }
    albumRow("Liked albums", d.starred) { nav.albums("starred") }
}

private fun LazyListScope.albumRow(title: String, albums: List<Album>, onSeeAll: () -> Unit) {
    if (albums.isEmpty()) return
    item { SectionHeader(title, onSeeAll) }
    item {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(albums) { a -> AlbumCard(a) }
        }
    }
}

private class Tile(val title: String, val onClick: () -> Unit, val art: @Composable (Modifier) -> Unit)

@Composable
private fun QuickGrid(d: HomeData, max: Int = 6) {
    val nav = LocalNavi.current
    val tiles = buildList<Tile> {
        add(Tile("Liked Songs", { nav.route("liked") }) { m -> GradientTile("Liked", Icons.Rounded.Favorite, m, seed = "liked-songs") })
        d.mixes.take(3).forEach { mix -> add(Tile(mix.title, { nav.mix(mix.id) }) { m -> MixArt(mix, m) }) }
        d.recentAlbums.take(max - size).forEach { a -> add(Tile(a.name, { nav.album(a.id) }) { m -> Cover(a.coverArt, m, size = 150, shape = RoundedCornerShape(0.dp), albumId = a.id) }) }
        if (size < max) add(Tile("Downloads", { nav.route("downloads") }) { m -> GradientTile("Downloads", Icons.Rounded.DownloadDone, m, seed = "dl") })
    }
    val cols = if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Row(
                        Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = t.onClick),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        t.art(Modifier.size(56.dp))
                        Text(
                            t.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ======================= Search =======================

@Composable
fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    LaunchedEffect(query) {
        if (query.isBlank()) {
            result = null
            loading = false
            return@LaunchedEffect
        }
        delay(300)
        loading = true
        try {
            val raw = graph.api.search(query.trim(), 40, 20, 50)
            result = raw.copy(artist = com.feynos.music.data.ArtistGroups.tidySearch(raw.artist, query.trim(), graph.api, 8))
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }
    val genres = rememberLoad(Unit) { graph.api.genres().sortedByDescending { it.songCount } }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Search", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        TextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("What do you want to listen to?") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            shape = RoundedCornerShape(10.dp),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        val res = result
        val g = genres.data
        when {
            query.isBlank() || res == null -> when {
                g != null && g.isNotEmpty() -> GenreGrid(g)
                genres.loading -> LoadingBox()
                else -> {}
            }
            res.song.isEmpty() && res.album.isEmpty() && res.artist.isEmpty() ->
                EmptyState(Icons.Rounded.SearchOff, "No results", error ?: "Nothing in your library matches \"$query\".")
            else -> SearchResults(res)
        }
    }
}

@Composable
private fun GenreGrid(genres: List<Genre>) {
    val nav = LocalNavi.current
    Column {
        Text(
            "Browse genres", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(genres) { genre ->
                Box(
                    Modifier.height(90.dp).clip(RoundedCornerShape(8.dp))
                        .background(Brush.linearGradient(listOf(colorFor(genre.value), lerp(colorFor(genre.value), Color.Black, 0.4f))))
                        .clickable { nav.genre(genre.value) }.padding(12.dp),
                ) {
                    Text(genre.value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text(
                        "${genre.songCount} songs", color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResults(res: SearchResult) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (res.artist.isNotEmpty()) {
            item { SectionHeader("Artists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) { items(res.artist) { a -> ArtistCircle(a) } }
            }
        }
        if (res.album.isNotEmpty()) {
            item { SectionHeader("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) { items(res.album) { a -> AlbumCard(a) } }
            }
        }
        if (res.song.isNotEmpty()) {
            item { SectionHeader("Songs") }
            itemsIndexed(res.song) { i, s -> SongRow(s, onClick = { graph.player.play(res.song, i) }) }
        }
    }
}

// ======================= Library =======================

@Composable
fun LibraryScreen() {
    val nav = LocalNavi.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Your Library", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, "New playlist") }
            IconButton(onClick = { nav.route("settings") }) { Icon(Icons.Rounded.Settings, "Settings") }
        }
        ChipRow(listOf("Playlists", "Albums", "Artists", "Downloads"), tab) { tab = it }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> PlaylistsTab()
            1 -> AlbumGrid("alphabeticalByName")
            2 -> ArtistsTab()
            else -> DownloadsContent()
        }
    }
    if (creating) CreatePlaylistDialog { creating = false }
}

@Composable
private fun LibraryRow(title: String, subtitle: String, onClick: () -> Unit, art: @Composable (Modifier) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art(Modifier.size(60.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun PlaylistsTab() {
    val nav = LocalNavi.current
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    val r = rememberLoad(version) { graph.api.playlists() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            LibraryRow("Liked Songs", "Your favourite tracks", { nav.route("liked") }) { m ->
                GradientTile("Liked", Icons.Rounded.Favorite, m.clip(RoundedCornerShape(4.dp)), seed = "liked-songs")
            }
        }
        item {
            LibraryRow("Downloads", "${downloads.size} songs on this device", { nav.route("downloads") }) { m ->
                GradientTile("Downloads", Icons.Rounded.DownloadDone, m, seed = "dl")
            }
        }
        item {
            LibraryRow("Listening history", "Everything you've played", { nav.route("history") }) { m ->
                GradientTile("History", Icons.Rounded.History, m, seed = "history")
            }
        }
        item {
            LibraryRow("Your stats", "Top artists, songs and listening time", { nav.route("stats") }) { m ->
                GradientTile("Stats", Icons.Rounded.BarChart, m, seed = "stats-x")
            }
        }
        val list = r.data
        when {
            list != null -> items(list) { p ->
                LibraryRow(p.name, "Playlist · ${p.songCount} songs" + (p.owner?.let { " · $it" } ?: ""), { nav.playlist(p.id) }) { m ->
                    Cover(p.coverArt, m, size = 200, shape = RoundedCornerShape(4.dp), placeholder = Icons.AutoMirrored.Rounded.QueueMusic)
                }
            }
            r.error != null -> item { ErrorBox(r.error ?: "") { r.reload() } }
            else -> item { LoadingBox() }
        }
    }
}

@Composable
fun AlbumGrid(type: String, modifier: Modifier = Modifier) {
    val albums = remember(type) { mutableStateListOf<Album>() }
    var end by remember(type) { mutableStateOf(false) }
    var loading by remember(type) { mutableStateOf(false) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    val state = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= state.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(type, nearEnd, albums.size, end) {
        if (!nearEnd || end || loading) return@LaunchedEffect
        loading = true
        try {
            val page = graph.api.albumList(type, 60, albums.size)
            albums.addAll(page)
            if (page.size < 60 || type == "random") end = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
            end = true
        } finally {
            loading = false
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
    ) {
        items(albums) { a -> AlbumCard(a, Modifier.fillMaxWidth()) }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
        val err = error
        if (err != null && albums.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(err) }
    }
}

@Composable
private fun ArtistsTab() {
    val r = rememberLoad(Unit) { com.feynos.music.data.ArtistGroups.group(graph.api.artists()).sortedBy { it.name.lowercase() } }
    val list = r.data
    when {
        list != null -> LazyVerticalGrid(
            columns = GridCells.Adaptive(120.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        ) { items(list) { a -> ArtistCircle(a, Modifier.fillMaxWidth()) } }
        r.error != null -> ErrorBox(r.error ?: "") { r.reload() }
        else -> LoadingBox()
    }
}

@Composable
fun DownloadsContent() {
    val downloads by graph.downloads.collectAsStateWithLifecycle()
    val active by graph.activeDownloads.collectAsStateWithLifecycle()
    val r = rememberLoad(downloads) { withContext(Dispatchers.IO) { graph.db.downloadedSongs() to graph.db.downloadsSize() } }
    val data = r.data
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (active.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Downloading ${active.size} song${if (active.size == 1) "" else "s"}…")
                }
            }
        }
        if (data == null) {
            item { LoadingBox() }
            return@LazyColumn
        }
        val (songs, size) = data
        if (songs.isEmpty()) {
            item {
                EmptyState(
                    Icons.Rounded.Download, "No downloads yet",
                    "Tap the download button on any album, playlist or mix to listen offline.",
                )
            }
            return@LazyColumn
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${songs.size} songs · ${"%.1f".format(size / 1048576.0)} MB",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { graph.player.play(songs, shuffle = true) }) { Icon(Icons.Rounded.Shuffle, "Shuffle") }
                FilledIconButton(onClick = { graph.player.play(songs) }) { Icon(Icons.Rounded.PlayArrow, "Play") }
            }
        }
        itemsIndexed(songs) { i, s ->
            SongRow(s, onClick = { graph.player.play(songs, i) })
        }
    }
}

@Composable
fun CreatePlaylistDialog(initialSongs: List<Song> = emptyList(), onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val n = name.trim()
                scope.launch {
                    try {
                        graph.api.createPlaylist(n, initialSongs.map { it.id })
                        graph.toast("Created \"$n\"")
                        graph.bump()
                    } catch (e: Exception) {
                        graph.toast("Couldn't create playlist: ${e.message}")
                    }
                    onDismiss()
                }
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
