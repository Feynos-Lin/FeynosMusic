package com.feynos.music.data

import com.feynos.music.util.AppJson
import com.feynos.music.util.decodeAs
import com.feynos.music.util.decodeListAs
import com.feynos.music.util.get
import com.feynos.music.util.list
import com.feynos.music.util.lng
import com.feynos.music.util.obj
import com.feynos.music.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class SubsonicException(message: String) : Exception(message)

/** Navidrome speaks the Subsonic / OpenSubsonic REST API. */
class SubsonicClient(private val http: OkHttpClient, private val settings: SettingsStore) {

    private fun auth(s: AppSettings) = listOf(
        "u" to s.username, "t" to s.token, "s" to s.salt,
        "v" to "1.16.1", "c" to "FeynosMusic", "f" to "json",
    )

    fun buildUrl(endpoint: String, params: List<Pair<String, String>>, s: AppSettings = settings.current): String {
        val base = "${s.serverUrl.trimEnd('/')}/rest/$endpoint".toHttpUrlOrNull()
            ?: throw SubsonicException("Invalid server address")
        val b = base.newBuilder()
        (auth(s) + params).forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build().toString()
    }

    private fun flatten(params: Array<out Pair<String, Any?>>): List<Pair<String, String>> =
        params.flatMap { (k, v) ->
            when (v) {
                null -> emptyList()
                is Collection<*> -> v.filterNotNull().map { k to it.toString() }
                else -> listOf(k to v.toString())
            }
        }

    suspend fun callWith(s: AppSettings, endpoint: String, vararg params: Pair<String, Any?>): JsonObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(buildUrl(endpoint, flatten(params), s)).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw SubsonicException("Server returned HTTP ${resp.code}")
                val root = (try {
                    AppJson.parseToJsonElement(body)["subsonic-response"].obj
                } catch (e: Exception) {
                    null
                }) ?: throw SubsonicException("This doesn't look like a Navidrome server")
                if (root["status"].str != "ok") {
                    throw SubsonicException(root["error"]["message"].str ?: "Server error")
                }
                root
            }
        }

    suspend fun call(endpoint: String, vararg params: Pair<String, Any?>): JsonObject =
        callWith(settings.current, endpoint, *params)

    suspend fun pingWith(s: AppSettings) {
        callWith(s, "ping")
    }

    suspend fun albumList(type: String, size: Int = 30, offset: Int = 0, genre: String? = null): List<Album> =
        call("getAlbumList2", "type" to type, "size" to size, "offset" to offset, "genre" to genre)["albumList2"]["album"]
            .decodeListAs<Album>()

    suspend fun album(id: String): Album =
        call("getAlbum", "id" to id)["album"].decodeAs<Album>() ?: throw SubsonicException("Album not found")

    suspend fun artists(): List<Artist> =
        call("getArtists")["artists"]["index"].list().flatMap { it["artist"].decodeListAs<Artist>() }

    suspend fun artist(id: String): Artist =
        call("getArtist", "id" to id)["artist"].decodeAs<Artist>() ?: throw SubsonicException("Artist not found")

    suspend fun artistInfo(id: String): ArtistInfo? =
        call("getArtistInfo2", "id" to id, "count" to 20)["artistInfo2"].decodeAs<ArtistInfo>()

    suspend fun topSongs(artistName: String, count: Int = 20): List<Song> =
        call("getTopSongs", "artist" to artistName, "count" to count)["topSongs"]["song"].decodeListAs<Song>()

    /** Similar songs to a song (radio). */
    suspend fun similarSongs(id: String, count: Int = 50): List<Song> =
        call("getSimilarSongs", "id" to id, "count" to count)["similarSongs"]["song"].decodeListAs<Song>()

    /** Similar songs to an artist (artist radio). */
    suspend fun similarSongsForArtist(artistId: String, count: Int = 50): List<Song> =
        call("getSimilarSongs2", "id" to artistId, "count" to count)["similarSongs2"]["song"].decodeListAs<Song>()

    suspend fun randomSongs(size: Int = 50, genre: String? = null): List<Song> =
        call("getRandomSongs", "size" to size, "genre" to genre)["randomSongs"]["song"].decodeListAs<Song>()

    suspend fun search(query: String, artistCount: Int = 10, albumCount: Int = 20, songCount: Int = 40): SearchResult =
        call(
            "search3", "query" to query, "artistCount" to artistCount,
            "albumCount" to albumCount, "songCount" to songCount,
        )["searchResult3"].decodeAs<SearchResult>() ?: SearchResult()

    suspend fun playlists(): List<Playlist> =
        call("getPlaylists")["playlists"]["playlist"].decodeListAs<Playlist>()

    suspend fun playlist(id: String): Playlist =
        call("getPlaylist", "id" to id)["playlist"].decodeAs<Playlist>() ?: throw SubsonicException("Playlist not found")

    /** Creates a playlist, or replaces the songs of [playlistId] when given. */
    suspend fun createPlaylist(name: String?, songIds: List<String>, playlistId: String? = null) {
        call("createPlaylist", "name" to name, "playlistId" to playlistId, "songId" to songIds)
    }

    suspend fun addToPlaylist(playlistId: String, songIds: List<String>) {
        call("updatePlaylist", "playlistId" to playlistId, "songIdToAdd" to songIds)
    }

    suspend fun removeFromPlaylist(playlistId: String, indexes: List<Int>) {
        call("updatePlaylist", "playlistId" to playlistId, "songIndexToRemove" to indexes)
    }

    suspend fun deletePlaylist(id: String) {
        call("deletePlaylist", "id" to id)
    }

    suspend fun starred(): Starred = call("getStarred2")["starred2"].decodeAs<Starred>() ?: Starred()

    suspend fun star(id: String? = null, albumId: String? = null, artistId: String? = null) {
        call("star", "id" to id, "albumId" to albumId, "artistId" to artistId)
    }

    suspend fun unstar(id: String? = null, albumId: String? = null, artistId: String? = null) {
        call("unstar", "id" to id, "albumId" to albumId, "artistId" to artistId)
    }

    suspend fun scrobble(id: String, timeMs: Long, submission: Boolean) {
        call("scrobble", "id" to id, "time" to timeMs, "submission" to submission)
    }

    suspend fun genres(): List<Genre> = call("getGenres")["genres"]["genre"].decodeListAs<Genre>()

    suspend fun songsByGenre(genre: String, count: Int = 200, offset: Int = 0): List<Song> =
        call("getSongsByGenre", "genre" to genre, "count" to count, "offset" to offset)["songsByGenre"]["song"]
            .decodeListAs<Song>()

    suspend fun lyrics(song: Song): Lyrics? {
        // OpenSubsonic structured (often time-synced) lyrics first.
        try {
            val list = call("getLyricsBySongId", "id" to song.id)["lyricsList"]["structuredLyrics"].list()
            val pick = list.firstOrNull { it["synced"].str == "true" } ?: list.firstOrNull()
            if (pick != null) {
                val synced = pick["synced"].str == "true"
                val lines = pick["line"].list().map {
                    LyricLine(if (synced) it["start"].lng else null, it["value"].str ?: "")
                }
                if (lines.isNotEmpty()) return Lyrics(synced, lines)
            }
        } catch (e: Exception) {
            // Older server, fall through.
        }
        val artist = song.artist ?: return null
        return try {
            val text = call("getLyrics", "artist" to artist, "title" to song.title)["lyrics"]["value"].str
            if (text.isNullOrBlank()) null else parseLrc(text)
        } catch (e: Exception) {
            null
        }
    }

    private fun parseLrc(text: String): Lyrics {
        val re = Regex("""^\[(\d+):(\d+)(?:[.:](\d+))?](.*)$""")
        val raw = text.lines()
        val timed = raw.mapNotNull { line ->
            re.find(line.trim())?.let { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fracStr = m.groupValues[3]
                val frac = if (fracStr.isEmpty()) 0L else (fracStr.padEnd(3, '0').take(3)).toLong()
                LyricLine(min * 60_000 + sec * 1000 + frac, m.groupValues[4].trim())
            }
        }
        return if (timed.size >= raw.count { it.isNotBlank() } / 2 && timed.isNotEmpty()) Lyrics(true, timed)
        else Lyrics(false, raw.map { LyricLine(null, it) })
    }

    fun coverUrl(id: String, size: Int): String? =
        runCatching { buildUrl("getCoverArt", listOf("id" to id, "size" to size.toString())) }.getOrNull()

    fun streamUrl(id: String, maxBitRate: Int, format: String): String =
        buildUrl("stream", buildList {
            add("id" to id)
            if (maxBitRate > 0) add("maxBitRate" to maxBitRate.toString())
            if (format != "raw") add("format" to format)
        })

    fun downloadUrl(id: String): String = buildUrl("download", listOf("id" to id))
}
