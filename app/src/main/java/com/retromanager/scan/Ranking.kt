package com.retromanager.scan

import com.retromanager.data.Rom

/** Top 10 per system and "to discover" suggestions, built only from the user's own data. */
object Ranking {
    /** Ratings dominate; favorites and clean (DAT verified) dumps break ties; hacks sink a little. */
    fun score(r: Rom): Int {
        var s = (r.rating ?: 0) * 100
        if (r.favorite) s += 30
        if (r.datStatus == "OK") s += 8
        if (r.coverUri != null) s += 3
        if (r.genre != null) s += 1
        s += r.playCount.coerceAtMost(20) * 3 + (r.playTime / 1_800_000L).toInt().coerceAtMost(20)
        val t = RomTags.of(r, emptySet())
        if (t.hasAny(RomTags.HACK)) s -= 6
        if (t.hasAny(RomTags.PT_ANY)) s += 4
        return s
    }

    fun topBySystem(roms: List<Rom>, n: Int = 10): List<Pair<String, List<Rom>>> =
        roms.filter { it.system != Systems.UNKNOWN }
            .groupBy { it.system }
            .toSortedMap()
            .map { (sys, list) ->
                sys to list.sortedWith(compareByDescending<Rom> { score(it) }.thenBy { it.name.lowercase() }).take(n)
            }

    /** Unrated, non-favorite games; genres the user rated >= 4 (or favorited) come first. The seed makes the list changeable. */
    fun recommend(roms: List<Rom>, seed: Int, n: Int = 10): List<Rom> {
        val liked = roms.filter { (it.rating ?: 0) >= 4 || it.favorite }.mapNotNull { it.genre }.toSet()
        val rnd = java.util.Random(seed.toLong() * 7919L + 13L)
        return roms
            .filter { it.rating == null && !it.favorite && it.system != Systems.UNKNOWN }
            .map { r -> r to ((if (r.genre != null && r.genre in liked) 2.0 else 0.0) + rnd.nextDouble()) }
            .sortedByDescending { it.second }
            .take(n)
            .map { it.first }
    }
}
