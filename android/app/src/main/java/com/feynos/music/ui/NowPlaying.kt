@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import com.feynos.music.data.*
import com.feynos.music.player.PlayerState
import com.feynos.music.util.formatMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FallbackBg = Color(0xFF2B2140)

/** Extracts a dark, vibrant colour from album art for Spotify-style gradients. */
@Composable
fun rememberDominantColor(coverId: String?, albumId: String? = null): Color {
    val ctx = LocalContext.current
    var color by remember { mutableStateOf(FallbackBg) }
    val found by graph.covers.overrides.collectAsStateWithLifecycle()
    val url = (albumId ?: com.feynos.music.util.albumIdFromCover(coverId))?.let { found[it] } ?: graph.coverUrl(coverId, 200)
    LaunchedEffect(url) {
        if (url == null) {
            color = FallbackBg
            return@LaunchedEffect
        }
        val req = ImageRequest.Builder(ctx).data(url).allowHardware(false).size(200)
            .memoryCacheKey("pal:$url").build()
        val bmp = (ctx.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val p = withContext(Dispatchers.Default) { Palette.from(bmp).generate() }
        val c = p.getDarkVibrantColor(p.getMutedColor(p.getDominantColor(FallbackBg.toArgb())))
        color = lerp(Color(c), Color.Black, 0.15f)
    }
    return animateColorAsState(color, tween(600), label = "dominant").value
}

@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val ps by graph.player.state.collectAsStateWithLifecycle()
    val song = ps.song ?: return
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val bg = rememberDominantColor(song.coverArt, song.albumId)
    var sheet by remember { mutableStateOf<String?>(null) }
    var sideTab by remember { mutableIntStateOf(0) }
    var showSleep by remember { mutableStateOf(false) }
    val layout = LocalUiLayout.current

    val glass = LocalGlass.current
    Box(
        Modifier.fillMaxSize()
            .then(
                if (glass) Modifier
                else Modifier.background(MaterialTheme.colorScheme.background)
                    .background(Brush.verticalGradient(listOf(bg, lerp(bg, MaterialTheme.colorScheme.background, 0.85f)))),
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        if (glass) GlassBackdrop()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (!wide && layout == UiLayout.APPLE) Grabber(onClose) else NowPlayingTopBar(song, onClose, onSleep = { showSleep = true })
            if (!wide && layout == UiLayout.SPOTIFY) {
                SpotifyPortrait(ps, song, bg, onSleep = { showSleep = true }, onLyrics = { sheet = "lyrics" }, onQueue = { sheet = "queue" })
            } else if (!wide && layout == UiLayout.APPLE) {
                ApplePortrait(ps, song, onSleep = { showSleep = true }, onLyrics = { sheet = "lyrics" }, onQueue = { sheet = "queue" })
            } else if (!wide && layout == UiLayout.YOUTUBE) {
                YoutubePortrait(ps, song, onLyrics = { sheet = "lyrics" }, onQueue = { sheet = "queue" })
            } else if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                        // Biggest square that fits both the width and the height available.
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val side = if (maxWidth < maxHeight) maxWidth else maxHeight
                            ArtOrVisualizer(song, Modifier.size(side).shadow(24.dp, RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        PlayerControls(ps, song, onSleep = { showSleep = true }, onLyrics = { sideTab = 0 }, onQueue = { sideTab = 1 })
                    }
                    Spacer(Modifier.width(24.dp))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        ChipRow(listOf("Lyrics", "Up next"), sideTab) { sideTab = it }
                        Spacer(Modifier.height(8.dp))
                        if (sideTab == 0) LyricsView(song, ps, Modifier.fillMaxSize())
                        else QueueView(ps, Modifier.fillMaxSize())
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                    Spacer(Modifier.weight(0.5f))
                    ArtOrVisualizer(song, Modifier.fillMaxWidth().aspectRatio(1f).shadow(24.dp, RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp))
                    Spacer(Modifier.weight(0.5f))
                    PlayerControls(ps, song, onSleep = { showSleep = true }, onLyrics = { sheet = "lyrics" }, onQueue = { sheet = "queue" })
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = lerp(bg, MaterialTheme.colorScheme.surface, 0.6f),
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
                if (sheet == "lyrics") LyricsView(song, ps, Modifier.fillMaxSize()) else QueueView(ps, Modifier.fillMaxSize())
            }
        }
    }
    if (showSleep) SleepTimerDialog(ps) { showSleep = false }
}

@Composable
private fun NowPlayingTopBar(song: Song, onClose: () -> Unit, onSleep: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", modifier = Modifier.size(32.dp)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val jamState by graph.jam.state.collectAsStateWithLifecycle()
            Text(
                when (jamState.role) {
                    com.feynos.music.jam.JamRole.NONE -> "PLAYING FROM"
                    com.feynos.music.jam.JamRole.HOST -> "JAM · ${jamState.members.size} PEOPLE"
                    com.feynos.music.jam.JamRole.GUEST -> "JAM ON ${jamState.hostName.uppercase()}'S PHONE"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (jamState.role == com.feynos.music.jam.JamRole.NONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
            Text(
                song.album ?: "Your queue", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            val nav = LocalNavi.current
            SongMenu(song, menu, { menu = false }) { close ->
                DropdownMenuItem(
                    text = { Text("Jam") },
                    leadingIcon = { Icon(Icons.Rounded.Groups, null) },
                    onClick = {
                        close()
                        nav.route("jam")
                    },
                )
                DropdownMenuItem(
                    text = { Text("Sleep timer") },
                    leadingIcon = { Icon(Icons.Rounded.Bedtime, null) },
                    onClick = {
                        close()
                        onSleep()
                    },
                )
            }
        }
    }
}

@Composable
private fun PlayerControls(ps: PlayerState, song: Song, onSleep: () -> Unit, onLyrics: () -> Unit, onQueue: () -> Unit) {
    val nav = LocalNavi.current
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    val starred = overrides[song.id] ?: (song.starred != null)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    maxLines = 1, modifier = Modifier.basicMarquee(),
                )
                Text(
                    song.artist.orEmpty(), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = song.artistId != null) { song.artistId?.let { nav.artist(it) } },
                )
            }
            IconButton(onClick = { graph.toggleStar(song) }) {
                Icon(
                    if (starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like",
                    tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        SeekBar(ps)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { graph.player.toggleShuffle() }) {
                Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (ps.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { graph.player.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(38.dp))
            }
            FilledIconButton(
                onClick = { graph.player.toggle() },
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
            ) {
                if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(28.dp), color = Color.Black, strokeWidth = 3.dp)
                else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = { graph.player.next() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = { graph.player.cycleRepeat() }) {
                Icon(
                    if (ps.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                    tint = if (ps.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val sleeping = ps.sleepAt != null || ps.sleepEndOfTrack
            IconButton(onClick = onSleep) {
                Icon(Icons.Rounded.Bedtime, "Sleep timer", tint = if (sleeping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            VisualizerButton()
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onLyrics) { Icon(Icons.Rounded.FormatQuote, "Lyrics", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SeekBar(ps: PlayerState) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    val dur = ps.durationMs.coerceAtLeast(1L)
    val shown = if (dragging) value else ps.positionMs.toFloat() / dur
    Slider(
        value = shown.coerceIn(0f, 1f),
        onValueChange = {
            dragging = true
            value = it
        },
        onValueChangeFinished = {
            graph.player.seekTo((value * dur).toLong())
            dragging = false
        },
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
    )
    Row(Modifier.fillMaxWidth()) {
        Text(
            formatMs(if (dragging) (value * dur).toLong() else ps.positionMs),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(formatMs(ps.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LyricsView(song: Song, ps: PlayerState, modifier: Modifier = Modifier) {
    val r = rememberLoad(song.id) { graph.api.lyrics(song) }
    val lyrics = r.data
    when {
        r.loading -> LoadingBox(modifier)
        lyrics == null || lyrics.lines.isEmpty() -> Box(modifier, contentAlignment = Alignment.Center) {
            Text("No lyrics found for this song", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> {
            val listState = rememberLazyListState()
            val current = if (lyrics.synced) lyrics.lines.indexOfLast { (it.timeMs ?: 0L) <= ps.positionMs + 300 } else -1
            LaunchedEffect(current) { if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0)) }
            LazyColumn(modifier, state = listState, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 24.dp)) {
                itemsIndexed(lyrics.lines) { i, line ->
                    val base = MaterialTheme.colorScheme.onSurface
                    Text(
                        line.text.ifBlank { "♪" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            !lyrics.synced -> base
                            i == current -> base
                            i < current -> base.copy(alpha = 0.55f)
                            else -> base.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = lyrics.synced) { line.timeMs?.let { graph.player.seekTo(it) } }
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun QueueView(ps: PlayerState, modifier: Modifier = Modifier) {
    LazyColumn(modifier) {
        item {
            Text("Now playing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
        }
        ps.song?.let { s -> item { QueueRow(s, highlight = true, onClick = {}) } }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (ps.shuffle) "Next up (shuffled)" else "Next up",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                if (ps.upNext.isNotEmpty()) TextButton(onClick = { graph.player.clearUpNext() }) { Text("Clear") }
            }
        }
        if (ps.upNext.isEmpty()) {
            item { Text("Nothing queued", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
        itemsIndexed(ps.upNext) { pos, (idx, s) ->
            QueueRow(s, highlight = false, onClick = { graph.player.skipTo(idx) }) {
                if (!ps.shuffle) {
                    IconButton(onClick = { graph.player.move(idx, idx - 1) }, enabled = pos > 0) {
                        Icon(Icons.Rounded.ArrowUpward, "Move up", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { graph.player.move(idx, idx + 1) }, enabled = pos < ps.upNext.size - 1) {
                        Icon(Icons.Rounded.ArrowDownward, "Move down", modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = { graph.player.removeAt(idx) }) { Icon(Icons.Rounded.Close, "Remove", modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

@Composable
private fun QueueRow(song: Song, highlight: Boolean, onClick: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val jam by graph.jam.state.collectAsStateWithLifecycle()
    val by = jam.addedBy[song.id]
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song.coverArt, Modifier.size(44.dp), size = 150, shape = RoundedCornerShape(4.dp), albumId = song.albumId)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                song.artist.orEmpty() + (by?.let { " · added by $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}

@Composable
fun SleepTimerDialog(ps: PlayerState, onDismiss: () -> Unit) {
    val options = listOf(5, 15, 30, 45, 60, 90)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                val left = ps.sleepAt?.let { ((it - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0) }
                if (left != null) Text("Pausing in about $left min", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
                if (ps.sleepEndOfTrack) Text("Pausing at the end of this track", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
                options.forEach { m ->
                    Text(
                        "$m minutes",
                        modifier = Modifier.fillMaxWidth().clickable {
                            graph.player.setSleepMinutes(m)
                            onDismiss()
                        }.padding(vertical = 12.dp),
                    )
                }
                Text(
                    "End of track",
                    modifier = Modifier.fillMaxWidth().clickable {
                        graph.player.setSleepEndOfTrack()
                        onDismiss()
                    }.padding(vertical = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                graph.player.setSleepMinutes(null)
                onDismiss()
            }) { Text("Turn off") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ======================= Layout variants (phone, portrait) =======================

@Composable
private fun Grabber(onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.4f)))
    }
}

/** Spotify-style: the usual player, then lyrics and queue cards when you scroll down. */
@Composable
private fun SpotifyPortrait(ps: PlayerState, song: Song, bg: Color, onSleep: () -> Unit, onLyrics: () -> Unit, onQueue: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val page = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Column(Modifier.height(page)) {
                Spacer(Modifier.weight(0.5f))
                ArtOrVisualizer(song, Modifier.fillMaxWidth().aspectRatio(1f).shadow(24.dp, RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp))
                Spacer(Modifier.weight(0.5f))
                PlayerControls(ps, song, onSleep = onSleep, onLyrics = onLyrics, onQueue = onQueue)
                Spacer(Modifier.height(16.dp))
            }
            val card = lerp(bg, Color.White, 0.12f)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Lyrics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onLyrics) { Text("Expand") }
                }
                LyricsView(song, ps, Modifier.fillMaxWidth().height(320.dp))
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(lerp(bg, Color.White, 0.06f)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Next in queue", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onQueue) { Text("Open queue") }
                }
                if (ps.upNext.isEmpty()) Text("Nothing queued", color = MaterialTheme.colorScheme.onSurfaceVariant)
                ps.upNext.take(5).forEach { (idx, s) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { graph.player.skipTo(idx) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(s.coverArt, Modifier.size(40.dp), size = 150, shape = RoundedCornerShape(4.dp), albumId = s.albumId)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Apple Music-style: artwork shrinks when paused, big transport buttons, extras along the bottom. */
@Composable
private fun ApplePortrait(ps: PlayerState, song: Song, onSleep: () -> Unit, onLyrics: () -> Unit, onQueue: () -> Unit) {
    val scale by animateFloatAsState(if (ps.isPlaying) 1f else 0.8f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "art")
    var menu by remember { mutableStateOf(false) }
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val on = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
        Spacer(Modifier.weight(0.35f))
        ArtOrVisualizer(song, Modifier.fillMaxWidth().aspectRatio(1f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(if (ps.isPlaying) 30.dp else 10.dp, RoundedCornerShape(12.dp)), RoundedCornerShape(12.dp))
        Spacer(Modifier.weight(0.45f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.basicMarquee())
                Text(song.artist.orEmpty(), style = MaterialTheme.typography.titleMedium, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                FilledTonalIconButton(onClick = { menu = true }, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.White.copy(alpha = 0.15f))) {
                    Icon(Icons.Rounded.MoreHoriz, "More")
                }
                SongMenu(song, menu, { menu = false })
            }
        }
        Spacer(Modifier.height(10.dp))
        SeekBar(ps)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { graph.player.previous() }, modifier = Modifier.size(64.dp)) { Icon(Icons.Rounded.FastRewind, "Previous", modifier = Modifier.size(44.dp)) }
            IconButton(onClick = { graph.player.toggle() }, modifier = Modifier.size(84.dp)) {
                if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
                else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(64.dp))
            }
            IconButton(onClick = { graph.player.next() }, modifier = Modifier.size(64.dp)) { Icon(Icons.Rounded.FastForward, "Next", modifier = Modifier.size(44.dp)) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val sleeping = ps.sleepAt != null || ps.sleepEndOfTrack
            IconButton(onClick = onLyrics) { Icon(Icons.Rounded.FormatQuote, "Lyrics", tint = dim) }
            IconButton(onClick = { graph.player.toggleShuffle() }) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (ps.shuffle) on else dim) }
            IconButton(onClick = { graph.player.cycleRepeat() }) {
                Icon(if (ps.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat", tint = if (ps.repeat != Player.REPEAT_MODE_OFF) on else dim)
            }
            IconButton(onClick = onSleep) { Icon(Icons.Rounded.Bedtime, "Sleep timer", tint = if (sleeping) on else dim) }
            VisualizerButton(dim)
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", tint = dim) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** YouTube Music-style: action pills under the title and Up next / Lyrics tabs at the bottom. */
@Composable
private fun YoutubePortrait(ps: PlayerState, song: Song, onLyrics: () -> Unit, onQueue: () -> Unit) {
    val overrides by graph.starOverrides.collectAsStateWithLifecycle()
    val starred = overrides[song.id] ?: (song.starred != null)
    val on = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.weight(0.4f))
        ArtOrVisualizer(song, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(6.dp))
        Spacer(Modifier.weight(0.4f))
        Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.basicMarquee())
        Text(song.artist.orEmpty(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Pill(if (starred) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbUpOffAlt, if (starred) "Liked" else "Like", if (starred) on else null) { graph.toggleStar(song) } }
            item { Pill(Icons.AutoMirrored.Rounded.PlaylistAdd, "Save") { graph.addToPlaylistRequest.value = listOf(song) } }
            item { Pill(Icons.Rounded.Radio, "Radio") { graph.startRadio(song) } }
            item { Pill(Icons.Rounded.Download, "Download") { graph.download(listOf(song)) } }
            item {
                val settings by graph.settings.state.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()
                var menu by remember { mutableStateOf(false) }
                Box {
                    Pill(Icons.Rounded.GraphicEq, if (settings.visualizer == "off") "Visualizer" else visualizerLabel(settings.visualizer), if (settings.visualizer != "off") on else null) { menu = true }
                    VisualizerMenu(menu) { menu = false }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SeekBar(ps)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { graph.player.toggleShuffle() }) {
                Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (ps.shuffle) on else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { graph.player.previous() }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(38.dp)) }
            FilledIconButton(
                onClick = { graph.player.toggle() }, modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
            ) {
                if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(28.dp), color = Color.Black, strokeWidth = 3.dp)
                else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = { graph.player.next() }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(38.dp)) }
            IconButton(onClick = { graph.player.cycleRepeat() }) {
                Icon(
                    if (ps.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                    tint = if (ps.repeat != Player.REPEAT_MODE_OFF) on else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onQueue) { Text("UP NEXT", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
            TextButton(onClick = onLyrics) { Text("LYRICS", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}


/** Picks a visualizer style, and opens it full screen when one is on. */
@Composable
fun VisualizerButton(tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val on = settings.visualizer != "off"
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) {
            Icon(Icons.Rounded.GraphicEq, "Visualizer", tint = if (on) MaterialTheme.colorScheme.primary else tint)
        }
        VisualizerMenu(menu) { menu = false }
    }
    if (on) {
        IconButton(onClick = { FullVisualizer.open = true }) {
            Icon(Icons.Rounded.Fullscreen, "Full-screen visualizer", tint = tint)
        }
    }
}
