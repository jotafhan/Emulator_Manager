package com.retromanager.scan

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.retromanager.data.DatEntry
import com.retromanager.data.RomDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream

/**
 * Imports DAT files and matches ROMs against them. Supports both formats found in the wild:
 *  - Logiqx XML (No-Intro / Redump / MAME downloads)
 *  - ClrMamePro text ("clrmamepro ( ... ) game ( ... rom ( ... ) )", e.g. libretro-database)
 */
class DatRepository(private val ctx: Context, private val dao: RomDao) {

    private inner class Sink(val onCount: (Int) -> Unit) {
        private val batch = ArrayList<DatEntry>(2000)
        var total = 0
        suspend fun add(e: DatEntry) { batch.add(e); if (batch.size >= 2000) flush() }
        suspend fun flush() {
            if (batch.isEmpty()) return
            dao.insertDat(batch.toList()); total += batch.size; batch.clear(); onCount(total)
        }
    }

    /** Returns how many ROM entries were imported. */
    suspend fun import(uri: Uri, onCount: (Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val raw = ctx.contentResolver.openInputStream(uri) ?: return@withContext 0
        raw.use { r ->
            val s = BufferedInputStream(r)
            s.mark(4096)
            val head = ByteArray(4096)
            val n = s.read(head).coerceAtLeast(0)
            s.reset()
            var i = 0
            if (n >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) i = 3
            while (i < n && head[i].toInt().toChar().isWhitespace()) i++
            if (i < n && head[i] == '<'.code.toByte()) importXml(s, onCount) else importText(s, onCount)
        }
    }

    private suspend fun importXml(stream: InputStream, onCount: (Int) -> Unit): Int {
        val sink = Sink(onCount)
        val parser = Xml.newPullParser()
        parser.setInput(stream, null)
        var datName = "DAT"
        var game = ""
        var inHeader = false
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "header" -> inHeader = true
                    "name" -> if (inHeader) {
                        datName = parser.nextText().trim().ifEmpty { "DAT" }
                        dao.deleteDat(datName) // re-importing the same DAT replaces it
                    }
                    "game", "machine" -> game = parser.getAttributeValue(null, "name") ?: ""
                    "rom" -> {
                        val n = parser.getAttributeValue(null, "name")
                        val size = parser.getAttributeValue(null, "size")?.toLongOrNull()
                        if (n != null && size != null) {
                            sink.add(
                                DatEntry(
                                    dat = datName, game = game, romName = n, size = size,
                                    crc32 = parser.getAttributeValue(null, "crc")?.lowercase()?.padStart(8, '0'),
                                    md5 = parser.getAttributeValue(null, "md5")?.lowercase()
                                )
                            )
                        }
                    }
                }
            } else if (ev == XmlPullParser.END_TAG && parser.name == "header") {
                inHeader = false
            }
            ev = parser.next()
        }
        sink.flush()
        return sink.total
    }

    private suspend fun importText(stream: InputStream, onCount: (Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val sink = Sink(onCount)
        val nameRe = Regex("""\bname\s+(?:"([^"]*)"|(\S+))""")
        val sizeRe = Regex("""\bsize\s+(\d+)""")
        val crcRe = Regex("""\bcrc\s+([0-9A-Fa-f]{1,8})\b""")
        val md5Re = Regex("""\bmd5\s+([0-9A-Fa-f]{32})\b""")
        fun nameOf(s: String): String? = nameRe.find(s)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

        var datName = "DAT"
        var game = ""
        var section = ""
        val reader = stream.bufferedReader(Charsets.UTF_8)
        var lines = 0
        while (true) {
            val line = (reader.readLine() ?: break).trim()
            if (++lines % 5000 == 0) ensureActive()
            when {
                line.startsWith("clrmamepro") -> section = "header"
                line.startsWith("game (") || line.startsWith("machine (") || line.startsWith("resource (") -> {
                    section = "game"; game = ""
                }
                line == ")" -> section = ""
                section == "header" && line.startsWith("name ") -> {
                    datName = nameOf(line) ?: "DAT"
                    dao.deleteDat(datName)
                }
                section == "game" && line.startsWith("name ") -> game = nameOf(line) ?: ""
                section == "game" && line.startsWith("rom (") -> {
                    val rest = line.removePrefix("rom (")
                    val n = nameOf(rest)
                    val size = sizeRe.find(rest)?.groupValues?.get(1)?.toLongOrNull()
                    if (n != null && size != null) {
                        sink.add(
                            DatEntry(
                                dat = datName, game = game, romName = n, size = size,
                                crc32 = crcRe.find(rest)?.groupValues?.get(1)?.lowercase()?.padStart(8, '0'),
                                md5 = md5Re.find(rest)?.groupValues?.get(1)?.lowercase()
                            )
                        )
                    }
                }
            }
        }
        sink.flush()
        sink.total
    }

    suspend fun verify() = withContext(Dispatchers.IO) {
        dao.resetDat()
        if (dao.datCount() == 0) return@withContext
        dao.matchMd5()
        dao.matchCrc()
        dao.markUnknown()
        val updated = dao.matched().map { r ->
            val a = r.name.substringBeforeLast('.').lowercase()
            val b = (r.datName ?: "").substringBeforeLast('.').lowercase()
            r.copy(datStatus = if (a == b) "OK" else "RENAME")
        }
        updated.chunked(500).forEach { dao.upsertAll(it) }
    }
}
