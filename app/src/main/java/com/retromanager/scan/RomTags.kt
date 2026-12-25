package com.retromanager.scan

import com.retromanager.data.Rom
import java.text.Normalizer

fun Int.hasAny(mask: Int): Boolean = (this and mask) != 0

/**
 * Classifies ROMs from their file name (and DAT status): Portuguese translations, hacks, Definitive/Redux editions.
 * Tags are bit flags so they can be passed around as a plain Int.
 */
object RomTags {
    const val PT_FAN = 1        // fan translation to Portuguese (PT-BR, (BR), [T+Port], "traduzido"...)
    const val PT_OFFICIAL = 2   // official Portuguese in the language list, e.g. (En,Fr,Pt)
    const val HACK = 4          // explicit hack tag or a well-known hack
    const val MODIFIED = 8      // not in the DAT of a system that has a DAT: possible hack / homebrew
    const val REMASTER = 16     // Definitive / Redux / Remaster
    const val PT_ANY = PT_FAN or PT_OFFICIAL
    const val HACK_ANY = HACK or MODIFIED

    private val ptFan = listOf(
        Regex("""\bpt[- ]?br\b"""),
        Regex("""\(br\)"""),
        Regex("""\[t[+-]\s*(?:port|pt)[^\]]*\]"""),
        Regex("""\btradu"""),
        Regex("""\bportugues\b""")
    )
    private val singlePt = Regex("""\(pt(?:-br)?\)""")
    private val langGroup = Regex("""\(([a-z]{2}(?:-[a-z]{2})?(?:[,+][a-z]{2}(?:-[a-z]{2})?)+)\)""")
    private val hack = listOf(Regex("""\bhack\b"""), Regex("""\[h\d*[a-z]*\]"""), Regex("""\(hack"""))
    private val remaster = listOf(Regex("""\bdefinitive\b"""), Regex("""\bredux\b"""), Regex("""\bremaster(?:ed)?\b"""))
    private val famousHacks = listOf(
        "kaizo", "pokemon radical red", "pokemon unbound", "pokemon ash gray", "pokemon fire red omega",
        "pokemon firered omega", "pokemon clover", "pokemon dark rising", "pokemon light platinum",
        "pokemon glazed", "pokemon sacred gold", "pokemon storm silver", "pokemon blaze black",
        "pokemon volt white", "pokemon prism", "star road", "parallel worlds", "last impression"
    )
    private val diacritics = Regex("\\p{Mn}+")

    private fun officialPt(n: String): Boolean =
        singlePt.containsMatchIn(n) ||
            langGroup.findAll(n).any { m -> m.groupValues[1].split(',', '+').any { it == "pt" || it == "pt-br" } }

    fun of(r: Rom, datSystems: Set<String>): Int {
        val n = Normalizer.normalize(r.name.substringBeforeLast('.'), Normalizer.Form.NFD)
            .replace(diacritics, "").lowercase()
        val plain = n.replace('_', ' ').replace('.', ' ')
        var t = 0
        if (ptFan.any { it.containsMatchIn(n) }) t = t or PT_FAN
        if (officialPt(n)) t = t or PT_OFFICIAL
        if (hack.any { it.containsMatchIn(n) } || famousHacks.any { plain.contains(it) }) t = t or HACK
        if (remaster.any { it.containsMatchIn(n) }) t = t or REMASTER
        if ((t and (PT_FAN or HACK)) == 0 && r.datStatus == "UNKNOWN" && r.system in datSystems) t = t or MODIFIED
        return t
    }

    /** uri -> tag bits (only ROMs with at least one tag). */
    fun compute(roms: List<Rom>): Map<String, Int> {
        // systems that have a DAT loaded = systems with at least one DAT-matched ROM
        val datSystems = roms.mapNotNull { r -> r.datSystem?.let { Systems.fromDatName(it) } }.toSet()
        val out = HashMap<String, Int>()
        for (r in roms) {
            val t = of(r, datSystems)
            if (t != 0) out[r.uri] = t
        }
        return out
    }
}
