package com.feynos.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.feynos.music.player.PlayerState

/** App layouts. The "-style" ones follow the structure of other music apps (no logos or branding). */
enum class UiLayout(val id: String, val label: String, val blurb: String) {
    FEYNOS("feynos", "Feynos", "Four tabs, quick-pick grid on Home"),
    SPOTIFY("spotify", "Spotify-style", "Home, Search and Your Library tabs, filter chips, lyrics and queue cards under the player"),
    APPLE("apple", "Apple Music-style", "Listen Now with big Top Picks, floating mini player, artwork that shrinks when paused"),
    YOUTUBE("youtube", "YouTube Music-style", "Mood chips, Listen again and Quick picks on Home, flat mini player, Up next / Lyrics tabs");

    companion object {
        fun of(id: String): UiLayout = values().firstOrNull { it.id == id } ?: FEYNOS
    }
}

val LocalUiLayout = compositionLocalOf { UiLayout.FEYNOS }

data class LayoutTab(val route: String, val label: String, val icon: ImageVector)

fun tabsFor(layout: UiLayout): List<LayoutTab> = when (layout) {
    UiLayout.FEYNOS -> listOf(
        LayoutTab("home", "Home", Icons.Rounded.Home),
        LayoutTab("search", "Search", Icons.Rounded.Search),
        LayoutTab("foryou", "For You", Icons.Rounded.AutoAwesome),
        LayoutTab("library", "Library", Icons.Rounded.LibraryMusic),
    )
    UiLayout.SPOTIFY -> listOf(
        LayoutTab("home", "Home", Icons.Rounded.Home),
        LayoutTab("search", "Search", Icons.Rounded.Search),
        LayoutTab("library", "Your Library", Icons.Rounded.LibraryMusic),
    )
    UiLayout.APPLE -> listOf(
        LayoutTab("home", "Listen Now", Icons.Rounded.PlayCircle),
        LayoutTab("foryou", "Browse", Icons.Rounded.GridView),
        LayoutTab("library", "Library", Icons.Rounded.LibraryMusic),
        LayoutTab("search", "Search", Icons.Rounded.Search),
    )
    UiLayout.YOUTUBE -> listOf(
        LayoutTab("home", "Home", Icons.Rounded.Home),
        LayoutTab("foryou", "Explore", Icons.Rounded.Explore),
        LayoutTab("library", "Library", Icons.Rounded.LibraryMusic),
    )
}

/** Apple Music-style: a floating, rounded mini player. */
@Composable
fun FloatingMiniPlayer(ps: PlayerState, onOpen: () -> Unit) {
    val song = ps.song ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song.coverArt, Modifier.size(44.dp), size = 150, shape = RoundedCornerShape(8.dp), albumId = song.albumId)
        Spacer(Modifier.width(12.dp))
        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = { graph.player.toggle() }) {
            if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(30.dp))
        }
        IconButton(onClick = { graph.player.next() }) { Icon(Icons.Rounded.FastForward, "Next", modifier = Modifier.size(28.dp)) }
    }
}

/** YouTube Music-style: a flat, full-width mini player with the progress line on top. */
@Composable
fun FlatMiniPlayer(ps: PlayerState, onOpen: () -> Unit) {
    val song = ps.song ?: return
    val progress = if (ps.durationMs > 0) (ps.positionMs.toFloat() / ps.durationMs).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.15f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.coverArt, Modifier.size(42.dp), size = 150, shape = RoundedCornerShape(4.dp), albumId = song.albumId)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { graph.player.toggle() }) {
                if (ps.buffering && !ps.isPlaying) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { graph.player.next() }) { Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(28.dp)) }
        }
    }
}

/** Layout chooser for Settings. */
@Composable
fun LayoutPicker(current: String, onPick: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Layout", style = MaterialTheme.typography.bodyLarge)
        UiLayout.values().forEach { l ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(l.id) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = l.id == current, onClick = { onPick(l.id) })
                Column(Modifier.weight(1f)) {
                    Text(l.label, style = MaterialTheme.typography.bodyLarge)
                    Text(l.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
