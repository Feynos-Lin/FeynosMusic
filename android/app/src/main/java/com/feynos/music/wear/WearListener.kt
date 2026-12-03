package com.feynos.music.wear

import com.feynos.music.App
import com.feynos.music.data.Song
import com.feynos.music.util.AppJson
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.intOrNull

/** Carries out commands sent from the Feynos Music watch app. Runs even if the phone app is closed. */
class WearListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearBridge.PATH_CMD) return
        val g = App.graph
        val m = runCatching { AppJson.parseToJsonElement(String(event.data)).jsonObject }.getOrNull() ?: return
        fun s(k: String) = m[k]?.jsonPrimitive?.content.orEmpty()
        fun i(k: String) = m[k]?.jsonPrimitive?.intOrNull ?: 0
        g.player.connect()
        when (s("op")) {
            "hello" -> g.wear.publish()
            "toggle" -> g.player.toggle()
            "next" -> g.player.next()
            "previous" -> g.player.previous()
            "seek" -> g.player.seekTo(m["ms"]?.jsonPrimitive?.longOrNull ?: 0)
            "skipTo" -> g.player.skipTo(i("i"))
            "shuffle" -> g.player.toggleShuffle()
            "repeat" -> g.player.cycleRepeat()
            "like" -> g.player.state.value.song?.let { g.toggleStar(it) }
            "vol" -> g.wear.adjustVolume(i("dir"))
            "setVol" -> g.wear.setVolume(i("v"))
            "browse" -> g.scope.launch(Dispatchers.IO) { reply(event.sourceNodeId, s("section"), browse(s("section"))) }
            "play" -> g.scope.launch(Dispatchers.IO) {
                val songs = songsFor(s("kind"), s("id"))
                if (songs.isNotEmpty()) g.player.play(songs, shuffle = s("shuffle") == "1" || s("kind") == "shuffle")
            }
        }
    }

    private data class Item(val kind: String, val id: String, val title: String, val sub: String)

    /** Lists for the watch's library screens. */
    private suspend fun browse(section: String): List<Item> {
        val g = App.graph
        return runCatching {
            when (section) {
                "pinned" -> g.pins.list.value.map { Item(it.kind, it.id, it.name, it.subtitle) }
                "mixes" -> g.db.mixes().map { Item("mix", it.id, it.title, it.description) }
                "playlists" -> g.api.playlists().map { Item("playlist", it.id, it.name, "${it.songCount} songs") }
                "recent" -> g.api.albumList("recent", 40).map { Item("album", it.id, it.name, it.artist.orEmpty()) }
                "newest" -> g.api.albumList("newest", 40).map { Item("album", it.id, it.name, it.artist.orEmpty()) }
                "albums" -> g.api.albumList("starred", 60).map { Item("album", it.id, it.name, it.artist.orEmpty()) }
                else -> emptyList()
            }
        }.getOrDefault(emptyList()).take(80)
    }

    private suspend fun songsFor(kind: String, id: String): List<Song> {
        val g = App.graph
        return runCatching {
            when (kind) {
                "album" -> g.api.album(id).song
                "playlist" -> g.api.playlist(id).entry
                "mix" -> g.db.mixSongs(id)
                "liked" -> g.api.starred().song
                "shuffle" -> g.api.randomSongs(100)
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun reply(node: String, section: String, items: List<Item>) {
        val body = JsonObject(mapOf(
            "section" to JsonPrimitive(section),
            "items" to JsonArray(items.map {
                JsonObject(mapOf("k" to JsonPrimitive(it.kind), "id" to JsonPrimitive(it.id), "t" to JsonPrimitive(it.title), "s" to JsonPrimitive(it.sub)))
            }),
        )).toString()
        runCatching { Wearable.getMessageClient(this).sendMessage(node, WearBridge.PATH_LIST, body.toByteArray()).await() }
    }
}
