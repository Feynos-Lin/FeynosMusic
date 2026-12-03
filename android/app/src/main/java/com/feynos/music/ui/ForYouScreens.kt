@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.feynos.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.feynos.music.data.*
import com.feynos.music.util.timeAgo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ======================= For You =======================

private data class LbOverview(
    val playlists: List<LbPlaylistRef>,
    val topArtists: List<Pair<String, Int>>,
    val topTracks: List<LbTrack>,
    val listenCount: Long?,
)

@Composable
fun ForYouScreen() {
    val nav = LocalNavi.current
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val version by graph.dataVersion.collectAsStateWithLifecycle()
    val generating by graph.generatingMixes.collectAsStateWithLifecycle()
    val mixes = rememberLoad(version) { withContext(Dispatchers.IO) { graph.db.mixes() } }
    val lb = rememberLoad(settings.lbUser, settings.lbToken) {
        if (!settings.lbConnected) null
        else coroutineScope {
            val user = settings.lbUser
            val pls = async { runCatching { graph.lb.createdFor(user) }.getOrDefault(emptyList()) }
            val arts = async { runCatching { graph.lb.topArtists(user, "week", 10) }.getOrDefault(emptyList()) }
            val tracks = async { runCatching { graph.lb.topRecordings(user, "week", 10) }.getOrDefault(emptyList()) }
            val count = async { runCatching { graph.lb.listenCount(user) }.getOrNull() }
            LbOverview(pls.await(), arts.await(), tracks.await(), count.await())
        }
    }
    val cols = (LocalConfiguration.current.screenWidthDp / 180).coerceIn(2, 5)
    val scope = rememberCoroutineScope()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text(
                "Made for you", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 16.dp),
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (settings.lastMixGen > 0) "Your mixes refresh every Monday · last updated ${timeAgo(settings.lastMixGen)}"
                    else "Your mixes refresh every Monday",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (generating) CircularProgressIndicator(Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp)
                else TextButton(onClick = { graph.generateMixesNow() }) {
                    Icon(Icons.Rounded.Autorenew, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh")
                }
            }
        }
        val list = mixes.data.orEmpty()
        if (list.isEmpty()) {
            item {
                EmptyState(
                    Icons.Rounded.AutoAwesome,
                    if (generating) "Making your mixes…" else "No mixes yet",
                    "Mixes are built from what you listen to here, your Navidrome library and your ListenBrainz history. " +
                        "Play some music, then tap Refresh.",
                )
            }
        } else {
            items(list.chunked(cols)) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    row.forEach { m -> MixCard(m, Modifier.weight(1f)) }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        item { SectionHeader("ListenBrainz") }
        if (!settings.lbConnected) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable { nav.route("settings") },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Connect ListenBrainz", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            "Keep your listening history in your MusicBrainz account, get weekly Jams and Exploration playlists, and better mixes.",
                            color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Set up in Settings →", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val o = lb.data
            if (o == null) {
                item { if (lb.loading) LoadingBox() else ErrorBox(lb.error ?: "Couldn't reach ListenBrainz") { lb.reload() } }
            } else {
                item {
                    Text(
                        "Signed in as ${settings.lbUser}" + (o.listenCount?.let { " · $it listens" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                if (o.playlists.isNotEmpty()) {
                    item { SectionHeader("Created for you") }
                    items(o.playlists) { p ->
                        ListItem(
                            headlineContent = { Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("ListenBrainz playlist" + (p.date?.take(10)?.let { " · $it" } ?: "")) },
                            leadingContent = { GradientTile(p.title, Icons.Rounded.Explore, Modifier.size(56.dp), seed = p.title.substringBefore(" ")) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { nav.lbPlaylist(p.mbid) },
                        )
                    }
                }
                if (o.topTracks.isNotEmpty()) {
                    item { SectionHeader("Your top tracks this week") }
                    items(o.topTracks) { t ->
                        ListItem(
                            headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${t.artist} · ${t.count} plays", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { Icon(Icons.Rounded.PlayArrow, "Play") },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                scope.launch {
                                    val s = graph.matcher.match(t.title, t.artist, t.mbid)
                                    if (s != null) graph.player.play(listOf(s)) else graph.toast("That song isn't in your library")
                                }
                            },
                        )
                    }
                }
                if (o.topArtists.isNotEmpty()) {
                    item { SectionHeader("Your top artists this week") }
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            val max = o.topArtists.maxOf { it.second }.coerceAtLeast(1)
                            o.topArtists.forEach { (name, count) -> BarRow(name, count, max) }
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { nav.route("history") }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.History, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("History")
                }
                OutlinedButton(onClick = { nav.route("stats") }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.BarChart, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Stats")
                }
            }
        }
    }
}

@Composable
private fun BarRow(label: String, value: Int, max: Int) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("$value", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Box(Modifier.fillMaxWidth(value.toFloat() / max).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

// ======================= History =======================

@Composable
fun HistoryScreen() {
    val nav = LocalNavi.current
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Listening history", onBack = { nav.back() })
        if (settings.lbConnected) ChipRow(listOf("On this device", "ListenBrainz"), tab) { tab = it }
        if (tab == 0 || !settings.lbConnected) LocalHistory() else LbHistory(settings.lbUser)
    }
}

@Composable
private fun LocalHistory() {
    val history = remember { mutableStateListOf<Pair<Song, Long>>() }
    var end by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= history.size - 10 } }
    LaunchedEffect(nearEnd, history.size, end) {
        if (!nearEnd || end) return@LaunchedEffect
        val page = withContext(Dispatchers.IO) { graph.db.history(100, history.size) }
        history.addAll(page)
        if (page.size < 100) end = true
    }
    if (end && history.isEmpty()) {
        EmptyState(Icons.Rounded.History, "Nothing played yet", "Songs you listen to will show up here.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(history) { i, (song, at) ->
            SongRow(song, onClick = { graph.player.play(history.map { it.first }, i) }, subtitle = "${song.artist.orEmpty()} · ${timeAgo(at)}")
        }
    }
}

@Composable
private fun LbHistory(user: String) {
    val r = rememberLoad(user) { graph.lb.recentListens(user, 100) }
    val scope = rememberCoroutineScope()
    val list = r.data
    when {
        list != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isEmpty()) item { EmptyState(Icons.Rounded.History, "No listens yet", "Your ListenBrainz history is empty.") }
            items(list) { t ->
                ListItem(
                    headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            t.artist + (t.listenedAt?.let { " · ${timeAgo(it * 1000)}" } ?: ""),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        scope.launch {
                            val s = graph.matcher.match(t.title, t.artist, t.mbid)
                            if (s != null) graph.player.play(listOf(s)) else graph.toast("That song isn't in your library")
                        }
                    },
                )
            }
        }
        r.error != null -> ErrorBox(r.error ?: "") { r.reload() }
        else -> LoadingBox()
    }
}

// ======================= Stats =======================

private data class StatsData(
    val stats: com.feynos.music.data.LocalDb.Stats,
    val topSongs: List<Pair<Song, Int>>,
    val topArtists: List<com.feynos.music.data.LocalDb.ArtistCount>,
    val days: List<Pair<String, Int>>,
)

@Composable
fun StatsScreen() {
    val nav = LocalNavi.current
    var range by remember { mutableIntStateOf(0) }
    val ranges = listOf("7 days", "30 days", "1 year", "All time")
    val r = rememberLoad(range) {
        withContext(Dispatchers.IO) {
            val day = 86_400_000L
            val now = System.currentTimeMillis()
            val since = when (range) {
                0 -> now - 7 * day
                1 -> now - 30 * day
                2 -> now - 365 * day
                else -> 0L
            }
            val db = graph.db
            val bucketDays = if (range == 0) 7 else 30
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val todayStart = cal.timeInMillis
            val times = db.playTimes(todayStart - (bucketDays - 1) * day)
            val fmt = SimpleDateFormat(if (bucketDays == 7) "EEE" else "d", Locale.getDefault())
            val days = (0 until bucketDays).map { i ->
                val start = todayStart - (bucketDays - 1 - i) * day
                fmt.format(Date(start)) to times.count { it >= start && it < start + day }
            }
            StatsData(db.stats(since), db.topSongs(since, 10), db.topArtists(since, 10), days)
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Your stats", onBack = { nav.back() })
        ChipRow(ranges, range) { range = it }
        val d = r.data
        if (d == null) LoadingBox() else StatsBody(d)
    }
}

@Composable
private fun StatsBody(d: StatsData) {
    val nav = LocalNavi.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Plays", "${d.stats.plays}", Modifier.weight(1f))
                    StatTile("Minutes", "${d.stats.seconds / 60}", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Songs", "${d.stats.songs}", Modifier.weight(1f))
                    StatTile("Artists", "${d.stats.artists}", Modifier.weight(1f))
                }
            }
            item {
                Text(
                    "Plays per day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                )
                DayChart(d.days)
            }
            if (d.topArtists.isNotEmpty()) {
                item { Text("Top artists", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)) }
                item {
                    val max = d.topArtists.maxOf { it.count }.coerceAtLeast(1)
                    Column {
                        d.topArtists.forEach { a ->
                            Box(Modifier.clickable(enabled = a.id != null) { a.id?.let { nav.artist(it) } }) { BarRow(a.name, a.count, max) }
                        }
                    }
                }
            }
            if (d.topSongs.isNotEmpty()) {
                item { Text("Top songs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)) }
                itemsIndexed(d.topSongs) { i, (song, count) ->
                    SongRow(
                        song, onClick = { graph.player.play(d.topSongs.map { it.first }, i) },
                        number = i + 1, subtitle = "${song.artist.orEmpty()} · $count plays",
                        modifier = Modifier.offset(x = (-16).dp),
                    )
                }
            }
        }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DayChart(days: List<Pair<String, Int>>) {
    val bar = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val max = (days.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
    Column {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val w = size.width / days.size
            days.forEachIndexed { i, (_, c) ->
                val h = size.height * c / max
                drawRoundRect(track, topLeft = Offset(i * w + w * 0.15f, 0f), size = Size(w * 0.7f, size.height), cornerRadius = CornerRadius(6f))
                if (c > 0) drawRoundRect(bar, topLeft = Offset(i * w + w * 0.15f, size.height - h), size = Size(w * 0.7f, h), cornerRadius = CornerRadius(6f))
            }
        }
        if (days.size <= 7) {
            Row(Modifier.fillMaxWidth()) {
                days.forEach { (label, _) ->
                    Text(
                        label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
}
