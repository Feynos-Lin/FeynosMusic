package com.feynos.music.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.feynos.music.util.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** On-device store: listen history, offline ListenBrainz queue, downloads, generated mixes. */
class LocalDb(context: Context) : SQLiteOpenHelper(context, "feynos.db", null, 2) {

    val changes = MutableStateFlow(0)
    private fun changed() = changes.update { it + 1 }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE plays (id INTEGER PRIMARY KEY AUTOINCREMENT, song_id TEXT NOT NULL, artist TEXT, artist_id TEXT, album_id TEXT, duration INTEGER NOT NULL DEFAULT 0, played_at INTEGER NOT NULL, song_json TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_plays_time ON plays(played_at)")
        db.execSQL("CREATE INDEX idx_plays_song ON plays(song_id)")
        db.execSQL("CREATE TABLE lb_queue (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE downloads (song_id TEXT PRIMARY KEY, path TEXT NOT NULL, size INTEGER NOT NULL, created_at INTEGER NOT NULL, song_json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE mixes (id TEXT PRIMARY KEY, title TEXT NOT NULL, description TEXT, created_at INTEGER NOT NULL, cover_art TEXT, position INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE mix_tracks (mix_id TEXT NOT NULL, position INTEGER NOT NULL, song_json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE lb_match (k TEXT PRIMARY KEY, song_json TEXT, checked_at INTEGER NOT NULL)")
        createCoverTable(db)
    }

    private fun createCoverTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS cover_art (album_id TEXT PRIMARY KEY, name TEXT, artist TEXT, cover_art TEXT, hash TEXT, missing INTEGER NOT NULL DEFAULT 0, url TEXT, source TEXT, checked_at INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createCoverTable(db)
    }

    private fun songOf(json: String?): Song? =
        json?.let { runCatching { AppJson.decodeFromString<Song>(it) }.getOrNull() }

    private fun json(song: Song): String = AppJson.encodeToString(song)

    private inline fun <T> query(sql: String, args: Array<String> = emptyArray(), map: (Cursor) -> T?): List<T> {
        val out = ArrayList<T>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) map(c)?.let { out.add(it) }
        }
        return out
    }

    // ---- Listen history ----

    fun addPlay(song: Song, at: Long) {
        writableDatabase.insert("plays", null, ContentValues().apply {
            put("song_id", song.id)
            put("artist", song.artist)
            put("artist_id", song.artistId)
            put("album_id", song.albumId)
            put("duration", song.duration)
            put("played_at", at)
            put("song_json", json(song))
        })
        changed()
    }

    fun recentSongs(limit: Int): List<Song> =
        query("SELECT song_json, MAX(played_at) m FROM plays GROUP BY song_id ORDER BY m DESC LIMIT $limit") {
            songOf(it.getString(0))
        }

    fun history(limit: Int, offset: Int): List<Pair<Song, Long>> =
        query("SELECT song_json, played_at FROM plays ORDER BY played_at DESC LIMIT $limit OFFSET $offset") { c ->
            songOf(c.getString(0))?.let { it to c.getLong(1) }
        }

    fun topSongs(since: Long, limit: Int): List<Pair<Song, Int>> =
        query(
            "SELECT song_json, COUNT(*) c FROM plays WHERE played_at >= ? GROUP BY song_id ORDER BY c DESC LIMIT $limit",
            arrayOf(since.toString()),
        ) { c -> songOf(c.getString(0))?.let { it to c.getInt(1) } }

    data class ArtistCount(val name: String, val id: String?, val count: Int)

    fun topArtists(since: Long, limit: Int): List<ArtistCount> =
        query(
            "SELECT artist, MAX(artist_id), COUNT(*) c FROM plays WHERE played_at >= ? AND artist IS NOT NULL GROUP BY artist ORDER BY c DESC LIMIT $limit",
            arrayOf(since.toString()),
        ) { c -> ArtistCount(c.getString(0), c.getString(1), c.getInt(2)) }

    fun playedIds(): Set<String> = query("SELECT DISTINCT song_id FROM plays") { it.getString(0) }.toSet()

    fun forgotten(before: Long, minPlays: Int, limit: Int): List<Song> =
        query("SELECT song_json, COUNT(*) c, MAX(played_at) m FROM plays GROUP BY song_id HAVING c >= $minPlays AND m < $before ORDER BY c DESC LIMIT $limit") {
            songOf(it.getString(0))
        }

    data class Stats(val plays: Int, val seconds: Long, val songs: Int, val artists: Int)

    fun stats(since: Long): Stats =
        query(
            "SELECT COUNT(*), COALESCE(SUM(duration), 0), COUNT(DISTINCT song_id), COUNT(DISTINCT artist) FROM plays WHERE played_at >= ?",
            arrayOf(since.toString()),
        ) { Stats(it.getInt(0), it.getLong(1), it.getInt(2), it.getInt(3)) }.firstOrNull() ?: Stats(0, 0, 0, 0)

    fun playTimes(since: Long): List<Long> =
        query("SELECT played_at FROM plays WHERE played_at >= ?", arrayOf(since.toString())) { it.getLong(0) }

    // ---- ListenBrainz offline queue ----

    fun queueLb(body: String) {
        writableDatabase.insert("lb_queue", null, ContentValues().apply {
            put("body", body)
            put("created_at", System.currentTimeMillis())
        })
    }

    fun pendingLb(limit: Int): List<Pair<Long, String>> =
        query("SELECT id, body FROM lb_queue ORDER BY id LIMIT $limit") { it.getLong(0) to it.getString(1) }

    fun deleteLb(id: Long) {
        writableDatabase.delete("lb_queue", "id = ?", arrayOf(id.toString()))
    }

    fun pendingLbCount(): Int = query("SELECT COUNT(*) FROM lb_queue") { it.getInt(0) }.firstOrNull() ?: 0

    // ---- Downloads ----

    fun addDownload(song: Song, path: String, size: Long) {
        writableDatabase.insertWithOnConflict("downloads", null, ContentValues().apply {
            put("song_id", song.id)
            put("path", path)
            put("size", size)
            put("created_at", System.currentTimeMillis())
            put("song_json", json(song))
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun removeDownload(id: String): String? {
        val p = query("SELECT path FROM downloads WHERE song_id = ?", arrayOf(id)) { it.getString(0) }.firstOrNull()
        writableDatabase.delete("downloads", "song_id = ?", arrayOf(id))
        changed()
        return p
    }

    fun downloadMap(): Map<String, String> =
        query("SELECT song_id, path FROM downloads") { it.getString(0) to it.getString(1) }.toMap()

    fun downloadedSongs(): List<Song> =
        query("SELECT song_json FROM downloads ORDER BY created_at DESC") { songOf(it.getString(0)) }

    fun downloadsSize(): Long = query("SELECT COALESCE(SUM(size), 0) FROM downloads") { it.getLong(0) }.firstOrNull() ?: 0L

    // ---- Generated mixes ----

    fun replaceMixes(mixes: List<Pair<Mix, List<Song>>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("mixes", null, null)
            db.delete("mix_tracks", null, null)
            for ((mix, songs) in mixes) {
                db.insert("mixes", null, ContentValues().apply {
                    put("id", mix.id)
                    put("title", mix.title)
                    put("description", mix.description)
                    put("created_at", mix.createdAt)
                    put("cover_art", mix.coverArt)
                    put("position", mix.position)
                })
                songs.forEachIndexed { i, s ->
                    db.insert("mix_tracks", null, ContentValues().apply {
                        put("mix_id", mix.id)
                        put("position", i)
                        put("song_json", json(s))
                    })
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    private fun mixOf(c: Cursor) = Mix(c.getString(0), c.getString(1), c.getString(2) ?: "", c.getLong(3), c.getString(4), c.getInt(5))

    fun mixes(): List<Mix> =
        query("SELECT id, title, description, created_at, cover_art, position FROM mixes ORDER BY position") { mixOf(it) }

    fun mix(id: String): Mix? =
        query("SELECT id, title, description, created_at, cover_art, position FROM mixes WHERE id = ?", arrayOf(id)) { mixOf(it) }
            .firstOrNull()

    fun mixSongs(id: String): List<Song> =
        query("SELECT song_json FROM mix_tracks WHERE mix_id = ? ORDER BY position", arrayOf(id)) { songOf(it.getString(0)) }

    // ---- ListenBrainz -> library match cache ----

    fun getMatch(key: String): Pair<Long, Song?>? =
        query("SELECT checked_at, song_json FROM lb_match WHERE k = ?", arrayOf(key)) { c ->
            c.getLong(0) to songOf(c.getString(1))
        }.firstOrNull()

    fun putMatch(key: String, song: Song?) {
        writableDatabase.insertWithOnConflict("lb_match", null, ContentValues().apply {
            put("k", key)
            put("song_json", song?.let { json(it) })
            put("checked_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearMatches() {
        writableDatabase.delete("lb_match", null, null)
    }

    // ---- Cover art finder ----

    fun coverRows(): List<CoverRow> =
        query("SELECT album_id, name, artist, cover_art, hash, missing, url, source, checked_at FROM cover_art") { c ->
            CoverRow(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3), c.getString(4), c.getInt(5) != 0, c.getString(6), c.getString(7), c.getLong(8))
        }

    fun upsertCover(r: CoverRow) {
        writableDatabase.insertWithOnConflict("cover_art", null, ContentValues().apply {
            put("album_id", r.albumId)
            put("name", r.name)
            put("artist", r.artist)
            put("cover_art", r.coverArt)
            put("hash", r.hash)
            put("missing", if (r.missing) 1 else 0)
            put("url", r.url)
            put("source", r.source)
            put("checked_at", r.checkedAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun coverOverrides(): Map<String, String> =
        query("SELECT album_id, url FROM cover_art WHERE url IS NOT NULL") { it.getString(0) to it.getString(1) }.toMap()
}
