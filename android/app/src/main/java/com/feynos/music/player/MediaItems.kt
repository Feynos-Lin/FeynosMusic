package com.feynos.music.player

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.feynos.music.Graph
import com.feynos.music.data.Song
import com.feynos.music.util.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File

fun Song.toMediaItem(graph: Graph): MediaItem {
    val uri = Uri.parse(graph.streamUri(this))
    val art = graph.artUrl(coverArt, albumId, 600)?.let { Uri.parse(it) }
    val extras = Bundle().apply { putString("song", AppJson.encodeToString(this@toMediaItem)) }
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(artist)
                .setArtworkUri(art)
                .setTrackNumber(track)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .build(),
        )
        .build()
}

fun MediaItem.toSong(): Song? {
    mediaMetadata.extras?.getString("song")?.let { json ->
        runCatching { AppJson.decodeFromString<Song>(json) }.getOrNull()?.let { return it }
    }
    if (mediaId.isEmpty()) return null
    return Song(
        id = mediaId,
        title = mediaMetadata.title?.toString() ?: "",
        artist = mediaMetadata.artist?.toString(),
        album = mediaMetadata.albumTitle?.toString(),
    )
}

@OptIn(UnstableApi::class)
object MediaCache {
    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context, maxMb: Int): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.cacheDir, "media"),
            LeastRecentlyUsedCacheEvictor(maxMb.toLong() * 1024L * 1024L),
            StandaloneDatabaseProvider(context),
        ).also { cache = it }
    }

    fun clear(context: Context) {
        val c = cache
        if (c != null) {
            for (key in c.keys.toList()) runCatching { c.removeResource(key) }
        } else {
            File(context.cacheDir, "media").deleteRecursively()
        }
    }
}
