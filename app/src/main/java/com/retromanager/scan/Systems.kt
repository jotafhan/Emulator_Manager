package com.retromanager.scan

object Systems {
    // EmulationStation-style folder names -> display name
    private val folders = mapOf(
        "nes" to "NES", "fds" to "Famicom Disk", "snes" to "SNES", "sfc" to "SNES",
        "gb" to "Game Boy", "gbc" to "Game Boy Color", "gba" to "Game Boy Advance",
        "n64" to "Nintendo 64", "nds" to "Nintendo DS", "gc" to "GameCube", "gamecube" to "GameCube",
        "megadrive" to "Mega Drive", "genesis" to "Mega Drive", "md" to "Mega Drive",
        "mastersystem" to "Master System", "sms" to "Master System",
        "gamegear" to "Game Gear", "gg" to "Game Gear", "segacd" to "Sega CD",
        "saturn" to "Saturn", "dreamcast" to "Dreamcast",
        "psx" to "PlayStation", "ps1" to "PlayStation", "psp" to "PSP",
        "pcengine" to "PC Engine", "tg16" to "PC Engine",
        "atari2600" to "Atari 2600", "neogeo" to "Neo Geo",
        "arcade" to "Arcade", "fbneo" to "Arcade", "mame" to "Arcade"
    )

    // Only unambiguous extensions map to a system; the rest rely on the folder name.
    private val byExt = mapOf(
        "nes" to "NES", "sfc" to "SNES", "smc" to "SNES", "gb" to "Game Boy",
        "gbc" to "Game Boy Color", "gba" to "Game Boy Advance",
        "z64" to "Nintendo 64", "n64" to "Nintendo 64", "v64" to "Nintendo 64",
        "nds" to "Nintendo DS", "md" to "Mega Drive", "gen" to "Mega Drive", "smd" to "Mega Drive",
        "sms" to "Master System", "gg" to "Game Gear", "a26" to "Atari 2600", "pce" to "PC Engine",
        "pbp" to "PlayStation", "cso" to "PSP", "rvz" to "GameCube", "gcm" to "GameCube"
    )

    val romExtensions = byExt.keys + setOf("iso", "cue", "bin", "chd", "zip", "7z")

    fun fromFolder(name: String?): String? = name?.lowercase()?.let { folders[it] }
    fun fromExtension(ext: String): String? = byExt[ext.lowercase()]
    fun isRom(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase() in romExtensions

    // App system name -> folder name in thumbnails.libretro.com (null = not supported by the scraper)
    private val libretro = mapOf(
        "NES" to "Nintendo - Nintendo Entertainment System",
        "Famicom Disk" to "Nintendo - Family Computer Disk System",
        "SNES" to "Nintendo - Super Nintendo Entertainment System",
        "Game Boy" to "Nintendo - Game Boy",
        "Game Boy Color" to "Nintendo - Game Boy Color",
        "Game Boy Advance" to "Nintendo - Game Boy Advance",
        "Nintendo 64" to "Nintendo - Nintendo 64",
        "Nintendo DS" to "Nintendo - Nintendo DS",
        "GameCube" to "Nintendo - GameCube",
        "Mega Drive" to "Sega - Mega Drive - Genesis",
        "Master System" to "Sega - Master System - Mark III",
        "Game Gear" to "Sega - Game Gear",
        "Sega CD" to "Sega - Mega-CD - Sega CD",
        "Saturn" to "Sega - Saturn",
        "Dreamcast" to "Sega - Dreamcast",
        "PlayStation" to "Sony - PlayStation",
        "PSP" to "Sony - PlayStation Portable",
        "PC Engine" to "NEC - PC Engine - TurboGrafx 16",
        "Atari 2600" to "Atari - 2600"
    )
    fun libretroDir(system: String): String? = libretro[system]

    /** App system for a DAT header name (No-Intro / Redump names match the libretro folder names). */
    fun fromDatName(dat: String): String? {
        val d = dat.trim().lowercase()
        return libretro.entries
            .filter { val k = it.value.lowercase(); d == k || d.startsWith("$k ") || d.startsWith("$k(") }
            .maxByOrNull { it.value.length }?.key
    }

    // App system name -> ScreenScraper systemeid
    private val ssIds = mapOf(
        "Mega Drive" to 1, "Master System" to 2, "NES" to 3, "SNES" to 4, "Game Boy" to 9,
        "Game Boy Color" to 10, "Game Boy Advance" to 12, "GameCube" to 13, "Nintendo 64" to 14,
        "Nintendo DS" to 15, "Sega CD" to 20, "Game Gear" to 21, "Saturn" to 22, "Dreamcast" to 23,
        "Atari 2600" to 26, "PC Engine" to 31, "PlayStation" to 57, "PSP" to 61,
        "Famicom Disk" to 106, "Neo Geo" to 142
    )
    fun ssSystemId(system: String): Int? = ssIds[system]

    private val abbreviations = mapOf(
        "Game Boy Advance" to "GBA", "Game Boy Color" to "GBC", "Game Boy" to "GB", "Nintendo 64" to "N64",
        "Nintendo DS" to "NDS", "GameCube" to "GC", "Famicom Disk" to "FDS", "Mega Drive" to "MD",
        "Master System" to "SMS", "Game Gear" to "GG", "Sega CD" to "SCD", "Saturn" to "SAT", "Dreamcast" to "DC",
        "PlayStation" to "PS1", "PSP" to "PSP", "PC Engine" to "PCE", "Atari 2600" to "2600", "Neo Geo" to "NEO",
        "Arcade" to "ARC", "NES" to "NES", "SNES" to "SNES"
    )
    fun abbr(system: String): String = abbreviations[system] ?: system.take(3).uppercase()
    const val UNKNOWN = "Unknown"
}
