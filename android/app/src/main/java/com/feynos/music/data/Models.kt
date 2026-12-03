package com.feynos.music.data

import kotlinx.serialization.Serializable

@Serializable
data class Song(
    val id: String,
    val title: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val duration: Int = 0,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val suffix: String? = null,
    val bitRate: Int? = null,
    val starred: String? = null,
    val musicBrainzId: String? = null,
    val playCount: Long? = null,
)

@Serializable
data class Album(
    val id: String,
    val name: String = "",
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int? = null,
    val genre: String? = null,
    val starred: String? = null,
    val song: List<Song> = emptyList(),
)

@Serializable
data class Artist(
    val id: String = "",
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int = 0,
    val starred: String? = null,
    val artistImageUrl: String? = null,
    val album: List<Album> = emptyList(),
)

@Serializable
data class ArtistInfo(
    val biography: String? = null,
    val largeImageUrl: String? = null,
    val mediumImageUrl: String? = null,
    val similarArtist: List<Artist> = emptyList(),
)

@Serializable
data class Playlist(
    val id: String,
    val name: String = "",
    val comment: String? = null,
    val owner: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val coverArt: String? = null,
    val entry: List<Song> = emptyList(),
)

@Serializable
data class Genre(val value: String = "", val songCount: Int = 0, val albumCount: Int = 0)

@Serializable
data class SearchResult(
    val artist: List<Artist> = emptyList(),
    val album: List<Album> = emptyList(),
    val song: List<Song> = emptyList(),
)

@Serializable
data class Starred(
    val artist: List<Artist> = emptyList(),
    val album: List<Album> = emptyList(),
    val song: List<Song> = emptyList(),
)

data class LyricLine(val timeMs: Long?, val text: String)
data class Lyrics(val synced: Boolean, val lines: List<LyricLine>)

data class Mix(
    val id: String,
    val title: String,
    val description: String,
    val createdAt: Long,
    val coverArt: String?,
    val position: Int,
)

/** A track as ListenBrainz knows it (title/artist text plus optional MusicBrainz recording id). */
data class LbTrack(
    val title: String,
    val artist: String,
    val album: String? = null,
    val mbid: String? = null,
    val listenedAt: Long? = null,
    val count: Int = 0,
)

data class LbPlaylistRef(val mbid: String, val title: String, val date: String?)
