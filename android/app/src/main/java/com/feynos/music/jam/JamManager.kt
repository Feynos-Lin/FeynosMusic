package com.feynos.music.jam

import android.os.Build
import com.feynos.music.Graph
import com.feynos.music.data.Song
import com.feynos.music.player.PlayerState
import com.feynos.music.util.AppJson
import com.feynos.music.util.decodeAs
import com.feynos.music.util.decodeListAs
import com.feynos.music.util.get
import com.feynos.music.util.list
import com.feynos.music.util.lng
import com.feynos.music.util.obj
import com.feynos.music.util.str
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class JamRole { NONE, HOST, GUEST }

data class JamEndpoint(val id: String, val name: String)

data class JamState(
    val role: JamRole = JamRole.NONE,
    val searching: Boolean = false,
    val connectingTo: String? = null,
    val hostName: String = "",
    val members: List<String> = emptyList(),
    val found: List<JamEndpoint> = emptyList(),
    /** songId -> name of the person who added it */
    val addedBy: Map<String, String> = emptyMap(),
    val error: String? = null,
)

/**
 * A "jam": one phone (the host, connected to the stereo) plays; nearby phones join over
 * Bluetooth / Wi-Fi Direct and get full control of the shared queue. Everyone uses the same
 * Navidrome server, so a song id means the same song on every phone.
 */
class JamManager(private val g: Graph) {
    companion object {
        const val SERVICE_ID = "com.feynos.music.jam"
        private const val MAX_BYTES = 30_000
        private const val CHUNK = 40
    }

    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(g.app) }
    private val _state = MutableStateFlow(JamState())
    val state: StateFlow<JamState> = _state.asStateFlow()

    val isHost: Boolean get() = _state.value.role == JamRole.HOST
    val isGuest: Boolean get() = _state.value.role == JamRole.GUEST

    private val members = LinkedHashMap<String, String>() // endpointId -> name (host side)
    private val pendingNames = HashMap<String, String>()
    private val found = LinkedHashMap<String, String>() // endpointId -> name (guest side)
    private val addedBy = LinkedHashMap<String, Pair<String?, String>>() // songId -> (guest endpoint or null, name)
    private val cursors = HashMap<String, Int>()
    private var hostEndpoint: String? = null
    private var broadcastJob: Job? = null
    private var lastSig = ""
    private var lastSent = 0L

    /** Jam over local Wi-Fi (works with the Apple TV). Runs alongside Bluetooth/Nearby. */
    private val wifi: WifiJam by lazy {
        WifiJam(
            g.app,
            onConnected = { id ->
                // Host: a guest connected over Wi-Fi; its name arrives in its "hello".
                if (isHost) pendingNames[id] = "Guest"
            },
            onMessage = { id, line ->
                val msg = runCatching { AppJson.parseToJsonElement(line) }.getOrNull()
                if (msg != null) {
                    when {
                        isHost -> onHostMessage(id, msg)
                        isGuest && id == hostEndpoint -> onGuestMessage(msg)
                    }
                }
            },
            onDisconnected = { id ->
                // A Wi-Fi blip shouldn't kick a guest out: try to get back in first.
                if (isGuest && id == hostEndpoint && wifi.isWifi(id)) reconnect(id, 1) else lifecycle.onDisconnected(id)
            },
        )
    }

    init {
        // Keep the connection alive in the background for as long as we're in a jam.
        g.scope.launch(Dispatchers.Main) {
            var wasActive = false
            state.collect { st ->
                val active = st.role != JamRole.NONE
                if (active && !wasActive) JamService.start(g.app)
                if (!active && wasActive) JamService.stop(g.app)
                wasActive = active
            }
        }
    }

    private fun reconnect(id: String, attempt: Int) {
        if (!isGuest || hostEndpoint != id) return
        _state.update { it.copy(error = "Connection dropped. Reconnecting… (try $attempt of 6)") }
        wifi.connect(id) { ok, _ ->
            if (!isGuest || hostEndpoint != id) return@connect
            if (ok) {
                send(listOf(id), buildJsonObject {
                    put("t", "hello")
                    put("name", myName())
                })
                _state.update { it.copy(error = null) }
            } else if (attempt < 6) {
                g.scope.launch(Dispatchers.Main) {
                    delay(3000)
                    reconnect(id, attempt + 1)
                }
            } else {
                endLocal()
                g.toast("Lost connection to the jam")
            }
        }
    }

    private fun myName(): String = g.settings.current.username.ifBlank { Build.MODEL ?: "Phone" }

    // ---------------- Nearby callbacks (all delivered on the main thread) ----------------

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val msg = runCatching { AppJson.parseToJsonElement(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
            when {
                isHost -> onHostMessage(endpointId, msg)
                isGuest -> onGuestMessage(msg)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            pendingNames[endpointId] = info.endpointName
            client.acceptConnection(endpointId, payloads)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val ok = result.status.statusCode == ConnectionsStatusCodes.STATUS_OK
            if (isHost) {
                if (ok) {
                    val name = pendingNames[endpointId] ?: "Guest"
                    members[endpointId] = name
                    publish()
                    g.toast("$name joined the jam")
                    broadcast(force = true)
                }
            } else if (_state.value.connectingTo == endpointId) {
                if (ok) {
                    hostEndpoint = endpointId
                    runCatching { client.stopDiscovery() }
                    g.player.pauseLocal()
                    _state.update {
                        it.copy(
                            role = JamRole.GUEST, searching = false, connectingTo = null, error = null,
                            hostName = (found[endpointId] ?: "").removeSuffix("'s jam"),
                        )
                    }
                    g.toast("Joined the jam")
                } else {
                    _state.update { it.copy(connectingTo = null, error = "Couldn't join (code ${result.status.statusCode}). Try again.") }
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            if (isHost) {
                val name = members.remove(endpointId)
                cursors.remove(endpointId)
                publish()
                if (name != null) g.toast("$name left the jam")
            } else if (isGuest && endpointId == hostEndpoint) {
                endLocal()
                g.toast("The jam has ended")
            }
        }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            found[endpointId] = info.endpointName
            publishFound()
        }

        override fun onEndpointLost(endpointId: String) {
            found.remove(endpointId)
            publishFound()
        }
    }

    private fun publishFound() {
        _state.update { s -> s.copy(found = found.map { (id, name) -> JamEndpoint(id, name) }) }
    }

    private fun publish() {
        _state.update {
            it.copy(members = listOf(myName()) + members.values, addedBy = addedBy.mapValues { e -> e.value.second })
        }
    }

    // ---------------- Starting / joining / leaving ----------------

    fun startHosting() {
        if (_state.value.role != JamRole.NONE) return
        members.clear(); addedBy.clear(); cursors.clear(); pendingNames.clear()
        _state.value = JamState(role = JamRole.HOST, hostName = myName(), members = listOf(myName()))
        client.startAdvertising(
            "${myName()}'s jam", SERVICE_ID, lifecycle,
            AdvertisingOptions.Builder().setStrategy(Strategy.P2P_STAR).build(),
        ).addOnFailureListener { e ->
            // Wi-Fi guests (and the Apple TV) can still join.
            _state.update { it.copy(error = "Bluetooth jam unavailable (${e.message}). Phones on the same Wi-Fi can still join.") }
        }
        wifi.host("${myName()}'s jam") { err -> _state.update { it.copy(error = err) } }
        startBroadcasting()
    }

    fun startSearching() {
        if (_state.value.role != JamRole.NONE) return
        found.clear()
        _state.value = JamState(searching = true)
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(Strategy.P2P_STAR).build())
            .addOnFailureListener { e ->
                _state.update { it.copy(error = "Bluetooth search unavailable (${e.message}). Still looking on Wi-Fi…") }
            }
        wifi.discover(
            onFound = { id, name ->
                found[id] = "$name (Wi-Fi)"
                publishFound()
            },
            onLost = { id ->
                found.remove(id)
                publishFound()
            },
        )
    }

    fun stopSearching() {
        runCatching { client.stopDiscovery() }
        wifi.stopDiscovery()
        _state.update { it.copy(searching = false, found = emptyList()) }
    }

    fun join(endpoint: JamEndpoint) {
        _state.update { it.copy(connectingTo = endpoint.id, error = null) }
        if (wifi.isWifi(endpoint.id)) {
            wifi.connect(endpoint.id) { ok, err ->
                if (ok) {
                    hostEndpoint = endpoint.id
                    runCatching { client.stopDiscovery() }
                    wifi.stopDiscovery()
                    g.player.pauseLocal()
                    _state.update {
                        it.copy(
                            role = JamRole.GUEST, searching = false, connectingTo = null, error = null,
                            hostName = endpoint.name.removeSuffix(" (Wi-Fi)").removeSuffix("'s jam"),
                        )
                    }
                    send(listOf(endpoint.id), buildJsonObject {
                        put("t", "hello")
                        put("name", myName())
                    })
                    g.toast("Joined the jam")
                } else {
                    _state.update { it.copy(connectingTo = null, error = err ?: "Couldn't join") }
                }
            }
            return
        }
        client.requestConnection(myName(), endpoint.id, lifecycle).addOnFailureListener { e ->
            _state.update { it.copy(connectingTo = null, error = "Couldn't join: ${e.message}") }
        }
    }

    /** Host: ends the jam for everyone. Guest: leaves it. */
    fun leave() {
        if (isHost) members.keys.toList().takeIf { it.isNotEmpty() }?.let { send(it, buildJsonObject { put("t", "end") }) }
        val wasHost = isHost
        g.scope.launch(Dispatchers.Main) {
            if (wasHost) delay(300) // let the "ended" message go out
            endLocal()
        }
    }

    private fun endLocal() {
        val wasGuest = isGuest
        stopBroadcasting()
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        runCatching { client.stopAllEndpoints() }
        wifi.stopAll()
        members.clear(); found.clear(); addedBy.clear(); cursors.clear(); pendingNames.clear()
        hostEndpoint = null
        _state.value = JamState()
        if (wasGuest) g.player.clearRemote()
    }

    // ---------------- Messages ----------------

    private fun send(to: List<String>, msg: JsonObject) {
        if (to.isEmpty()) return
        val text = msg.toString()
        val (overWifi, overNearby) = to.partition { wifi.isWifi(it) }
        overWifi.forEach { wifi.send(it, text) }
        if (overNearby.isNotEmpty()) {
            runCatching { client.sendPayload(overNearby, Payload.fromBytes(text.toByteArray(Charsets.UTF_8))) }
        }
    }

    private fun compact(s: Song) = s.copy(starred = null, playCount = null, musicBrainzId = null, bitRate = null)

    // ---- host side ----

    /** Records who added songs, so the queue can show it. Host's own adds pass null. */
    fun noteAdded(songs: List<Song>, endpoint: String? = null, name: String = myName()) {
        if (!isHost) return
        songs.forEach { addedBy[it.id] = endpoint to name }
        while (addedBy.size > 3000) addedBy.remove(addedBy.keys.first())
        publish()
    }

    /** Endpoint of the guest who added this song, if they're still in the jam. */
    fun creditFor(songId: String): String? = if (!isHost) null else addedBy[songId]?.first?.takeIf { it in members }

    fun sendListen(endpoint: String, song: Song, at: Long) = send(listOf(endpoint), buildJsonObject {
        put("t", "listen")
        put("song", AppJson.encodeToJsonElement(compact(song)))
        put("at", at)
    })

    fun sendNowPlaying(endpoint: String, song: Song) = send(listOf(endpoint), buildJsonObject {
        put("t", "nowPlaying")
        put("song", AppJson.encodeToJsonElement(compact(song)))
    })

    private fun onHostMessage(endpoint: String, m: JsonElement) {
        if (m["t"].str == "hello") {
            val name = m["name"].str?.takeIf { it.isNotBlank() } ?: "Guest"
            val isNew = endpoint !in members
            members[endpoint] = name
            publish()
            if (isNew) g.toast("$name joined the jam")
            broadcast(force = true)
            return
        }
        if (m["t"].str != "cmd") return
        val p = g.player
        val name = members[endpoint] ?: "Guest"
        val songs = m["songs"].decodeListAs<Song>()
        val a = (m["a"].lng ?: 0L).toInt()
        val b = (m["b"].lng ?: 0L).toInt()
        when (m["op"].str) {
            "toggle" -> p.toggle()
            "next" -> p.next()
            "previous" -> p.previous()
            "seek" -> p.seekTo(m["ms"].lng ?: 0L)
            "skipTo" -> p.skipTo(a)
            "remove" -> p.removeAt(a)
            "move" -> p.move(a, b)
            "shuffle" -> p.toggleShuffle()
            "repeat" -> p.cycleRepeat()
            "clear" -> p.clearUpNext()
            "play" -> {
                noteAdded(songs, endpoint, name)
                p.insertSongs(songs, null, jump = true) { cursors[endpoint] = it }
            }
            "playNext" -> {
                noteAdded(songs, endpoint, name)
                p.insertSongs(songs, null, jump = false) { cursors[endpoint] = it }
            }
            "more" -> {
                noteAdded(songs, endpoint, name)
                p.insertSongs(songs, cursors[endpoint], jump = false) { cursors[endpoint] = it }
            }
            "add" -> {
                noteAdded(songs, endpoint, name)
                p.insertSongs(songs, Int.MAX_VALUE, jump = false)
            }
        }
        g.scope.launch(Dispatchers.Main) {
            delay(400)
            broadcast(force = true)
        }
    }

    private fun startBroadcasting() {
        stopBroadcasting()
        broadcastJob = g.scope.launch(Dispatchers.Main) {
            launch { g.player.state.collect { broadcast(force = false) } }
            while (isActive) {
                delay(4000)
                if (System.currentTimeMillis() - lastSent > 3500) broadcast(force = true)
            }
        }
    }

    private fun stopBroadcasting() {
        broadcastJob?.cancel()
        broadcastJob = null
        lastSig = ""
    }

    private fun broadcast(force: Boolean) {
        if (!isHost || members.isEmpty()) return
        val s = g.player.state.value
        val sig = buildString {
            append(s.song?.id).append('|').append(s.isPlaying).append('|').append(s.shuffle).append('|').append(s.repeat)
            append('|').append(members.size).append('|').append(addedBy.size)
            s.upNext.take(40).forEach { append('|').append(it.first).append(it.second.id) }
        }
        if (!force && sig == lastSig) return
        lastSig = sig
        lastSent = System.currentTimeMillis()
        var max = 40
        var msg = stateJson(s, max)
        while (msg.toString().toByteArray().size > MAX_BYTES && max > 0) {
            max /= 2
            msg = stateJson(s, max)
        }
        send(members.keys.toList(), msg)
    }

    private fun stateJson(s: PlayerState, maxNext: Int): JsonObject = buildJsonObject {
        put("t", "state")
        put("host", myName())
        put("playing", s.isPlaying)
        put("pos", s.positionMs)
        put("dur", s.durationMs)
        put("shuffle", s.shuffle)
        put("repeat", s.repeat)
        s.song?.let { put("song", AppJson.encodeToJsonElement(compact(it))) }
        val next = s.upNext.take(maxNext)
        putJsonArray("next") {
            next.forEach { (i, song) ->
                addJsonObject {
                    put("i", i)
                    put("s", AppJson.encodeToJsonElement(compact(song)))
                }
            }
        }
        putJsonArray("members") {
            add(myName())
            members.values.forEach { add(it) }
        }
        val ids = (listOfNotNull(s.song?.id) + next.map { it.second.id }).toSet()
        putJsonObject("by") { addedBy.filterKeys { it in ids }.forEach { (k, v) -> put(k, v.second) } }
    }

    // ---- guest side ----

    private fun onGuestMessage(m: JsonElement) {
        when (m["t"].str) {
            "state" -> {
                val song = m["song"].decodeAs<Song>()
                val next = m["next"].list().mapNotNull { e ->
                    val s = e["s"].decodeAs<Song>() ?: return@mapNotNull null
                    (e["i"].lng ?: 0L).toInt() to s
                }
                g.player.setRemoteState(
                    PlayerState(
                        song = song,
                        isPlaying = m["playing"].str == "true",
                        positionMs = m["pos"].lng ?: 0L,
                        durationMs = m["dur"].lng ?: 0L,
                        shuffle = m["shuffle"].str == "true",
                        repeat = (m["repeat"].lng ?: 0L).toInt(),
                        queue = listOfNotNull(song) + next.map { it.second },
                        upNext = next,
                    ),
                )
                val by = m["by"].obj?.mapValues { it.value.str.orEmpty() } ?: emptyMap()
                val people = m["members"].list().mapNotNull { it.str }
                _state.update { it.copy(members = people, addedBy = by, hostName = m["host"].str ?: it.hostName) }
            }
            "listen" -> m["song"].decodeAs<Song>()?.let { g.recordListen(it, m["at"].lng ?: System.currentTimeMillis()) }
            "nowPlaying" -> m["song"].decodeAs<Song>()?.let { g.sendNowPlaying(it) }
            "end" -> {
                endLocal()
                g.toast("The jam has ended")
            }
        }
    }

    /** Guest: send a playback command to the host. */
    fun command(op: String, songs: List<Song> = emptyList(), a: Int = 0, b: Int = 0, ms: Long = 0L) {
        val host = hostEndpoint ?: return
        fun msg(o: String, list: List<Song>) = buildJsonObject {
            put("t", "cmd")
            put("op", o)
            put("a", a)
            put("b", b)
            put("ms", ms)
            if (list.isNotEmpty()) put("songs", AppJson.encodeToJsonElement(list.map { compact(it) }))
        }
        if (songs.isEmpty()) {
            send(listOf(host), msg(op, emptyList()))
            return
        }
        songs.chunked(CHUNK).forEachIndexed { i, chunk ->
            val o = if (i == 0 || op == "add") op else "more"
            send(listOf(host), msg(o, chunk))
        }
    }
}
