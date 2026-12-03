@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.feynos.music.data.*
import com.feynos.music.player.PlayerState
import com.feynos.music.update.UpdateInfo
import kotlinx.coroutines.launch

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

@Composable
fun AppShell() {
    val nav = rememberNavController()
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val navi = remember(nav) { Navi(nav) { showPlayer = false } }
    val ps by graph.player.state.collectAsStateWithLifecycle()
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val snack = remember { SnackbarHostState() }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    val addRequest by graph.addToPlaylistRequest.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { graph.messages.collect { snack.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        graph.maybeGenerateMixes()
        if (graph.settings.current.autoUpdate) update = runCatching { graph.updater.check() }.getOrNull()
    }

    val appSettings by graph.settings.state.collectAsStateWithLifecycle()
    val layout = UiLayout.of(appSettings.layout)
    val tabs = remember(layout) { tabsFor(layout).map { NavTab(it.route, it.label, it.icon) } }
    val entry by nav.currentBackStackEntryAsState()

    fun select(route: String) {
        showPlayer = false
        // If that tab's page is already underneath (e.g. Home under Settings), go straight back to it.
        if (nav.popBackStack(route, inclusive = false)) return
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id)
            launchSingleTop = true
        }
    }

    CompositionLocalProvider(LocalNavi provides navi, LocalUiLayout provides layout) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (LocalGlass.current) GlassBackdrop()
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        Spacer(Modifier.height(12.dp))
                        tabs.forEach { t ->
                            NavigationRailItem(
                                selected = entry?.destination?.hierarchy?.any { it.route == t.route } == true,
                                onClick = { select(t.route) },
                                icon = { Icon(t.icon, t.label) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().then(if (wide) Modifier.navigationBarsPadding() else Modifier)) {
                    Box(Modifier.weight(1f)) {
                        NavHost(
                            navController = nav,
                            startDestination = "home",
                            enterTransition = { fadeIn(tween(180)) },
                            exitTransition = { fadeOut(tween(180)) },
                        ) {
                            composable("home") { HomeScreen() }
                            composable("search") { SearchScreen() }
                            composable("foryou") { ForYouScreen() }
                            composable("library") { LibraryScreen() }
                            composable("album/{id}") { AlbumScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("artist/{id}") { ArtistScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("playlist/{id}") { PlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("mix/{id}") { MixScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("lb/{id}") { LbPlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("genre/{id}") { GenreScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("albums/{id}") { AlbumsScreen(it.arguments?.getString("id").orEmpty()) }
                            composable("liked") { LikedScreen() }
                            composable("downloads") { DownloadsScreen() }
                            composable("history") { HistoryScreen() }
                            composable("stats") { StatsScreen() }
                            composable("settings") { SettingsScreen() }
                            composable("covers") { CoverArtScreen() }
                            composable("jam") { JamScreen() }
                            composable("watch") { WatchScreen() }
                        }
                        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
                    }
                    JamBanner()
                    if (ps.song != null) when (layout) {
                        UiLayout.APPLE -> FloatingMiniPlayer(ps, onOpen = { showPlayer = true })
                        UiLayout.YOUTUBE -> FlatMiniPlayer(ps, onOpen = { showPlayer = true })
                        else -> MiniPlayer(ps, onOpen = { showPlayer = true })
                    }
                    if (!wide) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                            tabs.forEach { t ->
                                NavigationBarItem(
                                    selected = entry?.destination?.hierarchy?.any { it.route == t.route } == true,
                                    onClick = { select(t.route) },
                                    icon = { Icon(t.icon, t.label) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = showPlayer && ps.song != null,
                enter = slideInVertically(tween(300)) { it },
                exit = slideOutVertically(tween(250)) { it },
            ) {
                NowPlayingScreen(onClose = { showPlayer = false })
            }
        }
        BackHandler(enabled = showPlayer) { showPlayer = false }
        addRequest?.let { songs -> AddToPlaylistDialog(songs) { graph.addToPlaylistRequest.value = null } }
        update?.let { info -> UpdateDialog(info) { update = null } }
    }
}

@Composable
fun MiniPlayer(ps: PlayerState, onOpen: () -> Unit) {
    val song = ps.song ?: return
    var drag by remember { mutableFloatStateOf(0f) }
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    val starred = overrides[song.id] ?: (song.starred != null)
    val bg = rememberDominantColor(song.coverArt, song.albumId)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(lerp(bg, MaterialTheme.colorScheme.surfaceContainerHigh, 0.35f))
            .clickable(onClick = onOpen)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag < -120f) graph.player.next() else if (drag > 120f) graph.player.previous()
                        drag = 0f
                    },
                    onDragCancel = { drag = 0f },
                ) { _, amount -> drag += amount }
            },
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.coverArt, Modifier.size(44.dp), size = 150, shape = RoundedCornerShape(6.dp), albumId = song.albumId)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.basicMarquee())
                Text(
                    song.artist.orEmpty(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { graph.toggleStar(song) }) {
                Icon(
                    if (starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like",
                    tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = { graph.player.toggle() }) {
                if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(30.dp))
            }
        }
        val progress = if (ps.durationMs > 0) (ps.positionMs.toFloat() / ps.durationMs).coerceIn(0f, 1f) else 0f
        Box(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp).fillMaxWidth()
                .height(2.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
        ) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White))
        }
    }
}

@Composable
fun AddToPlaylistDialog(songs: List<Song>, onDismiss: () -> Unit) {
    val r = rememberLoad(Unit) { graph.api.playlists() }
    var newName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it }, singleLine = true,
                        label = { Text("New playlist") }, modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            scope.launch {
                                try {
                                    graph.api.createPlaylist(name, songs.map { it.id })
                                    graph.toast("Created \"$name\"")
                                    graph.bump()
                                } catch (e: Exception) {
                                    graph.toast("Couldn't create playlist: ${e.message}")
                                }
                                onDismiss()
                            }
                        },
                    ) { Icon(Icons.Rounded.Add, "Create") }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                val list = r.data
                when {
                    list == null && r.error == null -> LoadingBox()
                    list == null -> Text(r.error ?: "", color = MaterialTheme.colorScheme.error)
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list) { p ->
                            ListItem(
                                headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${p.songCount} songs") },
                                leadingContent = { Cover(p.coverArt, Modifier.size(44.dp), size = 150) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        try {
                                            graph.api.addToPlaylist(p.id, songs.map { it.id })
                                            graph.toast("Added to ${p.name}")
                                            graph.bump()
                                        } catch (e: Exception) {
                                            graph.toast("Couldn't add: ${e.message}")
                                        }
                                        onDismiss()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun UpdateDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    var progress by remember { mutableStateOf<Float?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { Text("Update available: ${info.version}") },
        text = {
            Column {
                val p = progress
                if (p != null) {
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    info.notes.ifBlank { "A new version is ready." },
                    modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = progress == null,
                onClick = {
                    scope.launch {
                        progress = 0f
                        try {
                            val file = graph.updater.download(info) { v -> progress = v }
                            if (graph.updater.install(file)) onDismiss()
                            else graph.toast("Allow installs from Feynos Music, then tap Update again")
                        } catch (e: Exception) {
                            graph.toast("Update failed: ${e.message}")
                        }
                        progress = null
                    }
                },
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = progress == null) { Text("Later") } },
    )
}
