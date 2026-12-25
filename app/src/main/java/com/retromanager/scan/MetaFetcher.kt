package com.retromanager.scan

import android.content.Context
import com.retromanager.data.Rom
import com.retromanager.data.RomDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class MetaProgress(
    val done: Int = 0, val total: Int = 0, val current: String = "",
    val updated: Int = 0, val failed: Int = 0, val running: Boolean = false
)

/**
 * Downloads genre and release year from libretro-database (free, no account) and matches them to the user's games
 * by CRC32 (the same hash used for the DAT check).
 */
class MetaFetcher(private val ctx: Context, private val dao: RomDao) {

    suspend fun run(roms: List<Rom>, onProgress: (MetaProgress) -> Unit) = withContext(Dispatchers.IO) {
        val systems = roms.filter { it.crc32 != null }.map { it.system }.distinct().filter { Systems.libretroDir(it) != null }
        var done = 0; var updated = 0; var failed = 0
        for (sys in systems) {
            ensureActive()
            onProgress(MetaProgress(done, systems.size, sys, updated, failed, true))
            val folder = Systems.libretroDir(sys)!!
            val genres = fetch(folder, "genre") { it }
            val years = fetch(folder, "releaseyear") { it }
            if (genres == null && years == null) failed++
            for (r in roms) {
                if (r.system != sys) continue
                val crc = r.crc32 ?: continue
                val g = genres?.get(crc)
                val y = years?.get(crc)?.toIntOrNull()
                if (g != null || y != null) { dao.setMeta(r.uri, g, y); updated++ }
            }
            done++
        }
        onProgress(MetaProgress(done, systems.size, "", updated, failed, false))
    }

    /** crc32 (lowercase) -> value, parsed from a clrmamepro metadat file; null when the file could not be downloaded. */
    private fun fetch(folder: String, kind: String, map: (String) -> String): Map<String, String>? {
        val name = URLEncoder.encode(folder, "UTF-8").replace("+", "%20")
        val url = "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/$kind/$name.dat"
        val conn = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return null }
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "RetroROMMaster/0.11")
            if (conn.responseCode != 200) return null
            val out = HashMap<String, String>()
            val genreRe = Regex("""^genre\s+"([^"]*)"""")
            val yearRe = Regex("""^releaseyear\s+(\d{4})""")
            val crcRe = Regex("""\bcrc\s+([0-9A-Fa-f]{8})\b""")
            var inGame = false
            var value: String? = null
            val crcs = ArrayList<String>()
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    when {
                        line.startsWith("game (") -> { inGame = true; value = null; crcs.clear() }
                        inGame && line == ")" -> {
                            val v = value
                            if (v != null) for (c in crcs) out[c] = map(v)
                            inGame = false
                        }
                        inGame && line.startsWith("genre ") -> genreRe.find(line)?.let { value = it.groupValues[1].trim().ifEmpty { null } }
                        inGame && line.startsWith("releaseyear ") -> yearRe.find(line)?.let { value = it.groupValues[1] }
                        inGame && line.startsWith("rom (") -> crcRe.find(line)?.let { crcs.add(it.groupValues[1].lowercase()) }
                    }
                }
            }
            out
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
