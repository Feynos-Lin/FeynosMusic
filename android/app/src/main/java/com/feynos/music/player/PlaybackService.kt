package com.feynos.music.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.feynos.music.App
import com.feynos.music.MainActivity
import com.feynos.music.R
import com.feynos.music.data.Song
import com.feynos.music.util.AppJson
import com.feynos.music.util.decodeListAs
import com.feynos.music.util.get
import com.feynos.music.util.lng
import com.feynos.music.util.str
import com.feynos.music.widget.Widgets
import com.feynos.music.work.Workers
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.io.File

/** Background playback: ExoPlayer + MediaSession (notification, lock screen, Bluetooth, Android Auto controls). */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var scrobbler: Scrobbler

    override fun onCreate() {
        super.onCreate()
        val graph = App.graph
        val cache = MediaCache.get(this, graph.settings.current.cacheMb)
        val upstream = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(graph.http))
        val dataSourceFactory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        // Lets the visualizer read the audio on its way to the speaker.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(VisualizerTap)))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val resolved = mediaItems.map { item ->
                        val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                        if (uri != null) item.buildUpon().setUri(uri).build() else item
                    }.toMutableList()
                    return Futures.immediateFuture(resolved)
                }
            })
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) },
        )

        scrobbler = Scrobbler(player)
        player.addListener(scrobbler)
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    ) || (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && !p.isPlaying)
                ) saveQueue(async = true)
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                    )
                ) Widgets.update(this@PlaybackService, p.currentMediaItem?.toSong(), p.isPlaying)
            }
        })
        restoreQueue()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        saveQueue(async = false)
        Widgets.update(this, player.currentMediaItem?.toSong(), false)
        scrobbler.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    private fun queueFile() = File(filesDir, "queue.json")

    private fun saveQueue(async: Boolean) {
        val songs = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toSong() }
        val json = buildJsonObject {
            put("index", player.currentMediaItemIndex)
            put("position", player.currentPosition)
            put("shuffle", player.shuffleModeEnabled)
            put("repeat", player.repeatMode)
            put("songs", AppJson.encodeToJsonElement(songs))
        }.toString()
        if (async) scope.launch(Dispatchers.IO) { runCatching { queueFile().writeText(json) } }
        else runCatching { queueFile().writeText(json) }
    }

    private fun restoreQueue() {
        val f = queueFile()
        if (!f.exists() || player.mediaItemCount > 0 || !App.graph.settings.current.loggedIn) return
        runCatching {
            val o = AppJson.parseToJsonElement(f.readText())
            val songs = o["songs"].decodeListAs<Song>()
            if (songs.isEmpty()) return
            val g = App.graph
            val index = (o["index"].lng ?: 0L).toInt().coerceIn(0, songs.size - 1)
            player.setMediaItems(songs.map { it.toMediaItem(g) }, index, o["position"].lng ?: 0L)
            player.shuffleModeEnabled = o["shuffle"].str == "true"
            player.repeatMode = (o["repeat"].lng ?: 0L).toInt()
            player.prepare()
        }
    }

    /** Scrobbles to Navidrome + ListenBrainz and records local history. */
    private inner class Scrobbler(private val p: Player) : Player.Listener {
        private var song: Song? = null
        private var startedAt = 0L
        private var playedMs = 0L
        private var submitted = false
        private var nowPlayingSent = false
        private val ticker: Job = scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }

        private fun tick() {
            if (!p.isPlaying) return
            playedMs += 1000
            val s = song ?: return
            val durMs = if (s.duration > 0) s.duration * 1000L else p.duration.takeIf { it > 0 } ?: 0L
            val threshold = if (durMs > 0) minOf(durMs / 2, 240_000L) else 240_000L
            if (!submitted && playedMs >= threshold && playedMs >= 10_000L) {
                submitted = true
                submit(s, startedAt)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            song = mediaItem?.toSong()
            startedAt = System.currentTimeMillis()
            playedMs = 0
            submitted = false
            nowPlayingSent = false
            if (p.isPlaying) sendNowPlaying()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (song == null) {
                song = p.currentMediaItem?.toSong()
                startedAt = System.currentTimeMillis()
            }
            if (isPlaying && !nowPlayingSent) sendNowPlaying()
        }

        private fun sendNowPlaying() {
            val s = song ?: return
            nowPlayingSent = true
            val g = App.graph
            // In a jam, songs a guest added count for that guest's account instead.
            val guest = g.jam.creditFor(s.id)
            if (guest != null) g.jam.sendNowPlaying(guest, s) else g.sendNowPlaying(s)
        }

        private fun submit(s: Song, at: Long) {
            val g = App.graph
            val guest = g.jam.creditFor(s.id)
            if (guest != null) g.jam.sendListen(guest, s, at) else g.recordListen(s, at)
        }

        fun release() {
            ticker.cancel()
        }
    }
}
