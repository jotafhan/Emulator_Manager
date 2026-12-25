package com.retromanager.scan

import com.retromanager.data.Rom

/** Region and language of a ROM, read from its name (No-Intro style: "Game (USA)", "Game (Europe) (En,Fr,De)"). */
object RegionLang {
    data class Info(val region: String?, val langs: List<String>)

    private val regionMap = mapOf(
        "usa" to "USA", "united states" to "USA", "canada" to "USA", "mexico" to "USA", "latin america" to "USA",
        "europe" to "Europe", "uk" to "Europe", "france" to "Europe", "germany" to "Europe", "italy" to "Europe",
        "spain" to "Europe", "netherlands" to "Europe", "sweden" to "Europe", "scandinavia" to "Europe",
        "russia" to "Europe", "denmark" to "Europe", "norway" to "Europe", "finland" to "Europe",
        "portugal" to "Europe", "poland" to "Europe",
        "japan" to "Japan", "brazil" to "Brazil", "world" to "World",
        "korea" to "Asia", "china" to "Asia", "taiwan" to "Asia", "hong kong" to "Asia", "asia" to "Asia",
        "australia" to "Other"
    )
    private val tagMap = mapOf(
        "br" to "Brazil", "jp" to "Japan", "us" to "USA", "eu" to "Europe", "pal" to "Europe",
        "ntsc-u" to "USA", "ntsc-j" to "Japan"
    )
    private val langNames = mapOf(
        "en" to "English", "ja" to "Japanese", "fr" to "French", "de" to "German", "es" to "Spanish",
        "it" to "Italian", "pt" to "Portuguese", "nl" to "Dutch", "sv" to "Swedish", "no" to "Norwegian",
        "da" to "Danish", "fi" to "Finnish", "ru" to "Russian", "zh" to "Chinese", "ko" to "Korean",
        "pl" to "Polish", "tr" to "Turkish", "cs" to "Czech", "el" to "Greek", "hu" to "Hungarian",
        "ar" to "Arabic", "ca" to "Catalan"
    )
    private val regionDefaultLang = mapOf(
        "USA" to "English", "Europe" to "English", "World" to "English", "Japan" to "Japanese", "Brazil" to "Portuguese"
    )
    private val group = Regex("""\(([^)]*)\)""")
    private val langGroup = Regex("""^[a-z]{2}(?:-[a-z]{2})?(?:[,+][a-z]{2}(?:-[a-z]{2})?)*$""")

    /** Names used for folders when organizing */
    val folderNames: Set<String> = (regionMap.values + langNames.values + listOf("Other")).toSet()

    fun of(fileName: String): Info {
        val base = fileName.substringBeforeLast('.')
        var region: String? = null
        val langs = LinkedHashSet<String>()
        for (m in group.findAll(base)) {
            val inner = m.groupValues[1].trim().lowercase()
            if (inner.isEmpty()) continue
            val found = inner.split(',').map { it.trim() }.mapNotNull { regionMap[it] ?: tagMap[it] }.toSet()
            if (found.isNotEmpty()) {
                // several regions in one tag (USA, Europe) = a world release
                if (region == null) region = if (found.size == 1) found.first() else "World"
                continue
            }
            val compact = inner.replace(" ", "")
            if (langGroup.matches(compact)) {
                compact.split(',', '+').forEach { code -> langNames[code.substringBefore('-')]?.let { langs.add(it) } }
            }
        }
        return Info(region, langs.toList())
    }

    /** Region plus the languages the game can be played in (explicit list, PT-BR translation, or the region default). */
    fun infoFor(r: Rom): Info {
        val i = of(r.name)
        val ptFan = RomTags.of(r, emptySet()).hasAny(RomTags.PT_FAN)
        val langs = LinkedHashSet(i.langs)
        if (ptFan) langs.add("Portuguese")
        if (langs.isEmpty()) regionDefaultLang[i.region]?.let { langs.add(it) }
        return Info(i.region, langs.toList())
    }

    fun regionFolder(i: Info): String = i.region ?: "Other"

    /** Portuguese first (if the game has it), then the only language, then English, then the first one. */
    fun languageFolder(i: Info): String = when {
        "Portuguese" in i.langs -> "Portuguese"
        i.langs.size == 1 -> i.langs[0]
        "English" in i.langs -> "English"
        i.langs.isNotEmpty() -> i.langs[0]
        else -> "Other"
    }
}
