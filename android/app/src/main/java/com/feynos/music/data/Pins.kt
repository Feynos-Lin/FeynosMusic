package com.feynos.music.data

import android.content.Context
import com.feynos.music.util.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File

/** An album or playlist pinned to the top of Home. */
@Serializable
data class Pin(
    val kind: String, // "album" or "playlist"
    val id: String,
    val name: String,
    val subtitle: String = "",
    val coverArt: String? = null,
)

/** Pinned albums and playlists, kept on this device in the order they were pinned. */
class Pins(context: Context) {
    private val file = File(context.filesDir, "pins.json")
    private val _list = MutableStateFlow(load())
    val list: StateFlow<List<Pin>> = _list.asStateFlow()

    private fun load(): List<Pin> =
        runCatching { AppJson.decodeFromString<List<Pin>>(file.readText()) }.getOrDefault(emptyList())

    private fun save(l: List<Pin>) {
        _list.value = l
        runCatching { file.writeText(AppJson.encodeToString(l)) }
    }

    fun isPinned(id: String) = _list.value.any { it.id == id }

    /** Pins or unpins; returns true when it is now pinned. */
    fun toggle(pin: Pin): Boolean {
        val l = _list.value
        return if (l.any { it.id == pin.id }) {
            save(l.filterNot { it.id == pin.id })
            false
        } else {
            save(listOf(pin) + l)
            true
        }
    }

    fun remove(id: String) = save(_list.value.filterNot { it.id == id })

    fun move(id: String, by: Int) {
        val l = _list.value.toMutableList()
        val i = l.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in l.indices) return
        l.add(j, l.removeAt(i))
        save(l)
    }
}
