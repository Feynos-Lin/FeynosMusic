package com.feynos.music.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import com.feynos.music.Graph
import com.feynos.music.data.Song
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Request
import java.io.ByteArrayOutputStream

/**
 * Keeps the Feynos Music watch app up to date: what's playing, play/pause, shuffle, repeat, like,
 * volume, up next and the album art, shared over the Wear OS Data Layer. Commands from the watch
 * arrive in [WearListener]. Does nothing on phones without Wear OS.
 */
class WearBridge(private val ctx: Context, private val graph: Graph) {
    private val data by lazy { Wearable.getDataClient(ctx) }
    private val audio by lazy { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var lastSig = ""
    private var lastPos = 0L
    private var lastAt = 0L
    private var lastPlaying = false
    private var coverFor: String? = null
    private var coverBytes: ByteArray? = null
    @Volatile var available = true

    fun start() {
        graph.scope.launch {
            combine(graph.player.state, graph.starOverrides) { ps, _ -> ps }.collect { ps ->
                val song = ps.song
                val liked = song != null && graph.isStarred(song)
                val sig = listOf(
                    song?.id, ps.isPlaying, ps.buffering, ps.shuffle, ps.repeat, liked, ps.durationMs / 1000,
                    ps.upNext.take(20).joinToString(",") { "${it.first}:${it.second.id}" },
                ).joinToString("|")
                // Also send when the position jumps (a seek on the phone).
                val now = System.currentTimeMillis()
                val expected = if (lastPlaying) lastPos + (now - lastAt) else lastPos
                val jumped = kotlin.math.abs(expected - ps.positionMs) > 3000
                if (sig != lastSig || jumped) {
                    lastSig = sig
                    publish(force = false)
                }
            }
        }
    }

    /** Sends the current state to the watch now. */
    fun publish(force: Boolean = true) {
        if (!available) return
        graph.scope.launch(Dispatchers.IO) {
            try {
                val ps = graph.player.state.value
                val song = ps.song
                lastPos = ps.positionMs
                lastAt = System.currentTimeMillis()
                lastPlaying = ps.isPlaying
                val req = PutDataMapRequest.create(PATH_NOW).apply {
                    val m = dataMap
                    m.putLong("at", lastAt)
                    m.putBoolean("has", song != null)
                    m.putString("id", song?.id ?: "")
                    m.putString("title", song?.title ?: "")
                    m.putString("artist", song?.artist ?: "")
                    m.putString("album", song?.album ?: "")
                    m.putBoolean("playing", ps.isPlaying)
                    m.putBoolean("buffering", ps.buffering)
                    m.putLong("pos", ps.positionMs)
                    m.putLong("dur", ps.durationMs)
                    m.putBoolean("shuffle", ps.shuffle)
                    m.putInt("repeat", ps.repeat)
                    m.putBoolean("liked", song != null && graph.isStarred(song))
                    m.putInt("vol", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                    m.putInt("volMax", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                    m.putBoolean("guest", graph.jam.state.value.role == com.feynos.music.jam.JamRole.GUEST)
                    m.putString("next", JsonArray(ps.upNext.take(40).map { (i, s) ->
                        JsonObject(mapOf("i" to JsonPrimitive(i), "t" to JsonPrimitive(s.title), "a" to JsonPrimitive(s.artist ?: "")))
                    }).toString())
                    val cover = song?.let { coverFor(it) }
                    if (cover != null) m.putAsset("cover", Asset.createFromBytes(cover))
                    if (force) m.putLong("nonce", System.nanoTime())
                }
                data.putDataItem(req.asPutDataRequest().setUrgent()).await()
            } catch (e: Exception) {
                // Wear OS isn't available on this phone: stop trying.
                if (e is com.google.android.gms.common.api.ApiException && e.statusCode == 17) available = false
            }
        }
    }

    /** Small JPEG of the song's cover for the watch (kept for the current album). */
    private suspend fun coverFor(song: Song): ByteArray? = withContext(Dispatchers.IO) {
        val key = song.albumId ?: song.coverArt ?: return@withContext null
        if (key == coverFor) return@withContext coverBytes
        val url = graph.covers.urlFor(song.albumId) ?: song.coverArt?.let { graph.api.coverUrl(it, 300) } ?: return@withContext null
        val bytes = runCatching {
            graph.http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        }.getOrNull() ?: return@withContext null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        val scaled = Bitmap.createScaledBitmap(bmp, 280, 280, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        coverFor = key
        coverBytes = out.toByteArray()
        coverBytes
    }

    fun adjustVolume(dir: Int) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        publish()
    }

    fun setVolume(v: Int) {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
        publish()
    }

    companion object {
        const val PATH_NOW = "/feynos/now"
        const val PATH_CMD = "/feynos/cmd"
        const val PATH_LIST = "/feynos/list"
    }
}
