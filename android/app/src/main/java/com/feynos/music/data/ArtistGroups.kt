package com.feynos.music.data

/**
 * Tidies the artist list: entries like "Eminem & D12", "Eminem ft. CeeLo Green" or
 * "Eminem, Dr. Dre & 50 Cent" are folded under "Eminem", whose page then shows their albums too.
 * An entry is only folded when the first name is an artist of its own in the library, so band
 * names such as "Mumford & Sons" or "Earth, Wind & Fire" stay as they are.
 */
object ArtistGroups {
    private val splitter = Regex("""\s*(?:,|&|\+|/|;|\s(?:feat\.?|ft\.?|featuring|vs\.?|x|with|and)\s)\s*""", RegexOption.IGNORE_CASE)

    private fun key(name: String) = name.trim().lowercase().replace(Regex("""\s+"""), " ")

    /** The first artist named in a combined entry, or null if the name isn't a combination. */
    fun primaryName(name: String): String? {
        val m = splitter.find(name) ?: return null
        val first = name.substring(0, m.range.first).trim()
        return first.takeIf { it.isNotEmpty() && it.length < name.trim().length }
    }

    @Volatile private var members: Map<String, List<Artist>> = emptyMap()
    @Volatile private var mainOf: Map<String, Artist> = emptyMap()
    @Volatile private var all: List<Artist> = emptyList()

    /** Main artists only, each with the combined entries that belong to it remembered for its page. */
    fun group(all: List<Artist>): List<Artist> {
        val byName = all.associateBy { key(it.name) }
        val found = mutableMapOf<String, MutableList<Artist>>()
        val shown = all.filter { a ->
            val main = primaryName(a.name)?.let { byName[key(it)] }
            if (main != null && main.id != a.id) {
                found.getOrPut(main.id) { mutableListOf() }.add(a)
                false
            } else true
        }
        members = found
        val byId = all.associateBy { it.id }
        mainOf = found.flatMap { (mainId, list) -> list.mapNotNull { m -> byId[mainId]?.let { m.id to it } } }.toMap()
        this.all = all
        return shown.map { a ->
            val extra = found[a.id].orEmpty()
            if (extra.isEmpty()) a else a.copy(albumCount = a.albumCount + extra.sumOf { it.albumCount })
        }
    }

    /**
     * Cleans up artist search results: combined entries are swapped for their main artist, the
     * artist whose name matches the search best comes first, and duplicates are removed.
     */
    suspend fun tidySearch(found: List<Artist>, query: String, api: SubsonicClient, limit: Int): List<Artist> {
        if (all.isEmpty()) runCatching { group(api.artists()) }
        val q = key(query)
        val exact = all.filter { key(it.name) == q && mainOf[it.id] == null }
        val out = LinkedHashMap<String, Artist>()
        (exact + found.map { mainOf[it.id] ?: it }).forEach { out.putIfAbsent(it.id, it) }
        return out.values.sortedBy { a ->
            val k = key(a.name)
            when {
                k == q -> 0
                k.startsWith(q) -> 1
                k.contains(q) -> 2
                else -> 3
            }
        }.take(limit)
    }

    /** The combined entries filed under this artist (loads the artist list if needed). */
    suspend fun membersOf(artist: Artist, api: SubsonicClient): List<Artist> {
        if (members.isEmpty()) runCatching { group(api.artists()) }
        return members[artist.id].orEmpty()
    }
}
