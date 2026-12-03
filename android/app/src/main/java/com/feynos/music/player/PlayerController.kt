package com.feynos.music.player

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.feynos.music.Graph
import com.feynos.music.data.Song
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

data class PlayerState(
    val song: Song? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    val upNext: List<Pair<Int, Song>> = emptyList(),
    val sleepAt: Long? = null,
    val sleepEndOfTrack: Boolean = false,
)

/** UI-side handle to the playback service. All calls are safe from any thread. */
class PlayerController(private val context: Context, private val graph: Graph) {
    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()
    private var songs: List<Song> = emptyList()

    // Jam guest mode: state comes from the host phone instead of the local player.
    @Volatile private var remote = false
    private var remoteAt = 0L
    private var remotePos = 0L

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(
                events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                ),
            )
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && _state.value.sleepEndOfTrack) {
                controller?.pause()
                _state.update { it.copy(sleepEndOfTrack = false) }
                graph.toast("Sleep timer: paused")
            }
        }
    }

    init {
        graph.scope.launch(Dispatchers.Main) {
            while (true) {
                delay(500)
                if (remote) {
                    val s = _state.value
                    if (s.isPlaying) {
                        val pos = remotePos + (System.currentTimeMillis() - remoteAt)
                        _state.update { it.copy(positionMs = if (s.durationMs > 0) pos.coerceAtMost(s.durationMs) else pos) }
                    }
                    continue
                }
                val c = controller ?: continue
                val sleepAt = _state.value.sleepAt
                if (sleepAt != null && System.currentTimeMillis() >= sleepAt) {
                    c.pause()
                    _state.update { it.copy(sleepAt = null) }
                    graph.toast("Sleep timer: paused")
                }
                val pos = c.currentPosition.coerceAtLeast(0)
                if (pos != _state.value.positionMs) {
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = c.duration.takeIf { d -> d > 0 } ?: ((it.song?.duration ?: 0) * 1000L),
                        )
                    }
                }
            }
        }
    }

    fun connect() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { connect() }
            return
        }
        if (future != null) return
        val f = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
            .buildAsync()
        future = f
        f.addListener({
            val c = try {
                f.get()
            } catch (e: Exception) {
                null
            }
            if (c == null) {
                future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            refresh(true)
            while (pending.isNotEmpty()) pending.removeFirst().invoke(c)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(block: (MediaController) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { withController(block) }
            return
        }
        val c = controller
        if (c != null) block(c) else {
            pending.addLast(block)
            connect()
        }
    }

    private fun refresh(full: Boolean) {
        if (remote) return
        val c = controller ?: return
        if (full || songs.size != c.mediaItemCount) {
            songs = (0 until c.mediaItemCount).map { i ->
                val item = c.getMediaItemAt(i)
                item.toSong() ?: Song(id = item.mediaId)
            }
        }
        val idx = c.currentMediaItemIndex
        val upNext = if (full || _state.value.index != idx) computeUpNext(c) else _state.value.upNext
        val song = songs.getOrNull(idx)
        _state.update {
            it.copy(
                song = song,
                isPlaying = c.isPlaying,
                buffering = c.playbackState == Player.STATE_BUFFERING,
                shuffle = c.shuffleModeEnabled,
                repeat = c.repeatMode,
                queue = songs,
                index = idx,
                upNext = upNext,
                positionMs = c.currentPosition.coerceAtLeast(0),
                durationMs = c.duration.takeIf { d -> d > 0 } ?: ((song?.duration ?: 0) * 1000L),
            )
        }
    }

    private fun computeUpNext(c: MediaController): List<Pair<Int, Song>> {
        val tl = c.currentTimeline
        if (tl.isEmpty || c.currentMediaItemIndex == C.INDEX_UNSET) return emptyList()
        val out = ArrayList<Pair<Int, Song>>()
        var i = c.currentMediaItemIndex
        while (out.size < 500) {
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == C.INDEX_UNSET) break
            songs.getOrNull(i)?.let { out.add(i to it) }
        }
        return out
    }

    private fun items(list: List<Song>): List<MediaItem>? = try {
        list.map { it.toMediaItem(graph) }
    } catch (e: Exception) {
        graph.toast("Can't play: ${e.message}")
        null
    }

    private val guest get() = graph.jam.isGuest
    private val host get() = graph.jam.isHost

    fun play(list: List<Song>, start: Int = 0, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        if (guest || host) {
            // In a jam, playing something slots it in right now without wiping everyone's queue.
            val picked = if (shuffle) list.shuffled() else list.drop(start.coerceIn(0, list.size - 1))
            if (guest) graph.jam.command("play", picked) else {
                graph.jam.noteAdded(picked)
                insertSongs(picked, null, jump = true)
            }
            return
        }
        val mediaItems = items(list) ?: return
        withController { c ->
            c.shuffleModeEnabled = shuffle
            val startIndex = if (shuffle) Random.nextInt(mediaItems.size) else start.coerceIn(0, mediaItems.size - 1)
            c.setMediaItems(mediaItems, startIndex, 0L)
            c.prepare()
            c.play()
        }
    }

    /**
     * Inserts songs at [at] (null = right after the current song, past the end = append),
     * optionally jumping to the first one. [done] gets the index just after the inserted block.
     */
    fun insertSongs(list: List<Song>, at: Int?, jump: Boolean, done: (Int) -> Unit = {}) {
        if (list.isEmpty()) return
        val mediaItems = items(list) ?: return
        withController { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItems(mediaItems)
                c.prepare()
                c.play()
                done(mediaItems.size)
                return@withController
            }
            val pos = (at ?: (c.currentMediaItemIndex + 1)).coerceIn(0, c.mediaItemCount)
            c.addMediaItems(pos, mediaItems)
            if (jump) {
                c.seekToDefaultPosition(pos)
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            }
            done(pos + mediaItems.size)
        }
    }

    fun playNext(list: List<Song>) {
        if (guest) return graph.jam.command("playNext", list)
        graph.jam.noteAdded(list)
        insertSongs(list, null, jump = false)
    }

    fun addToQueue(list: List<Song>) {
        if (guest) return graph.jam.command("add", list)
        graph.jam.noteAdded(list)
        insertSongs(list, Int.MAX_VALUE, jump = false)
    }

    fun toggle() {
        if (guest) {
            _state.update { it.copy(isPlaying = !it.isPlaying) }
            remotePos = _state.value.positionMs
            remoteAt = System.currentTimeMillis()
            return graph.jam.command("toggle")
        }
        withController { c ->
            if (c.isPlaying) c.pause() else {
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
                c.play()
            }
        }
    }

    fun next() {
        if (guest) return graph.jam.command("next")
        withController { it.seekToNext() }
    }

    fun previous() {
        if (guest) return graph.jam.command("previous")
        withController { it.seekToPrevious() }
    }

    fun seekTo(ms: Long) {
        if (guest) {
            remotePos = ms
            remoteAt = System.currentTimeMillis()
            _state.update { it.copy(positionMs = ms) }
            return graph.jam.command("seek", ms = ms)
        }
        withController { it.seekTo(ms) }
    }

    fun skipTo(index: Int) {
        if (guest) return graph.jam.command("skipTo", a = index)
        withController { c ->
            if (index in 0 until c.mediaItemCount) {
                c.seekToDefaultPosition(index)
                c.play()
            }
        }
    }

    fun removeAt(index: Int) {
        if (guest) return graph.jam.command("remove", a = index)
        withController { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }
    }

    fun move(from: Int, to: Int) {
        if (guest) return graph.jam.command("move", a = from, b = to)
        withController { c ->
            if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
        }
    }

    fun clearUpNext() {
        if (guest) return graph.jam.command("clear")
        withController { c ->
            val cur = c.currentMediaItemIndex
            if (cur < 0) return@withController
            if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
            if (cur > 0) c.removeMediaItems(0, cur)
        }
    }

    fun toggleShuffle() {
        if (guest) return graph.jam.command("shuffle")
        withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        if (guest) return graph.jam.command("repeat")
        withController { c ->
            c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    /** Pauses this phone's own player (used when joining someone else's jam). */
    fun pauseLocal() = withController { it.pause() }

    /** Guest: show the host's playback instead of our own. */
    fun setRemoteState(ps: PlayerState) {
        remote = true
        remotePos = ps.positionMs
        remoteAt = System.currentTimeMillis()
        _state.value = ps
    }

    fun clearRemote() {
        remote = false
        _state.value = PlayerState()
        withController { refresh(true) }
    }

    fun setSleepMinutes(minutes: Int?) {
        _state.update { it.copy(sleepAt = minutes?.let { m -> System.currentTimeMillis() + m * 60_000L }, sleepEndOfTrack = false) }
        graph.toast(if (minutes == null) "Sleep timer off" else "Sleep timer: $minutes min")
    }

    fun setSleepEndOfTrack() {
        _state.update { it.copy(sleepAt = null, sleepEndOfTrack = true) }
        graph.toast("Sleep timer: end of track")
    }

    fun stopAndClear() = withController { c ->
        c.stop()
        c.clearMediaItems()
    }
}
