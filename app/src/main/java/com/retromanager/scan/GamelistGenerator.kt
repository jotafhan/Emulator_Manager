package com.retromanager.scan

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.retromanager.data.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

data class GamelistProgress(val done: Int, val total: Int, val current: String, val running: Boolean)
data class GamelistResult(val files: Int, val games: Int, val failed: Int)

/**
 * Writes a brand-new EmulationStation gamelist.xml in the folder of each system, from the library
 * (name, cover, video, genre, year, favorite, rating). The current file is copied to gamelist_<date>.xml.bak first.
 */
class GamelistGenerator(private val ctx: Context) {
    private fun folderName(uri: String): String = Uri.decode(uri).substringAfterLast('/')

    private fun baseFolder(system: String, list: List<Rom>): String {
        val named = list.filter { Systems.fromFolder(folderName(it.parentUri!!)) == system }
        val pool = named.ifEmpty { list }
        return pool.groupingBy { it.parentUri!! }.eachCount().maxByOrNull { it.value }!!.key
    }

    /** "./sub/file" relative to the system folder (works with path-based document ids); null when outside of it */
    private fun rel(baseId: String?, uri: Uri): String? {
        if (baseId == null) return null
        val id = try { DocumentsContract.getDocumentId(uri) } catch (e: Exception) { return null }
        return if (id.startsWith("$baseId/")) "./" + id.removePrefix("$baseId/") else null
    }

    suspend fun run(roms: List<Rom>, onProgress: (GamelistProgress) -> Unit): GamelistResult = withContext(Dispatchers.IO) {
        val bySystem = roms.filter { it.parentUri != null && it.system != Systems.UNKNOWN }.groupBy { it.system }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var done = 0; var files = 0; var games = 0; var failed = 0

        for ((system, list) in bySystem) {
            ensureActive()
            onProgress(GamelistProgress(done, bySystem.size, system, true))
            val base = baseFolder(system, list)
            val baseDoc = DocumentFile.fromTreeUri(ctx, Uri.parse(base))
            if (baseDoc == null || !baseDoc.canWrite()) { failed++; done++; continue }
            val baseId = try { DocumentsContract.getDocumentId(Uri.parse(base)) } catch (e: Exception) { null }
            val videos = baseDoc.findFile("media")?.takeIf { it.isDirectory }?.findFile("videos")
                ?.takeIf { it.isDirectory }?.listFiles()?.mapNotNull { it.name }?.toSet() ?: emptySet()

            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
            val root = doc.createElement("gameList")
            doc.appendChild(root)
            fun add(parent: Element, tag: String, text: String) {
                parent.appendChild(doc.createElement(tag).also { it.textContent = text })
            }
            var count = 0
            for (r in list.sortedBy { it.name.lowercase() }) {
                val path = rel(baseId, Uri.parse(r.uri)) ?: continue
                val g = doc.createElement("game")
                root.appendChild(g)
                add(g, "path", path)
                add(g, "name", (r.datName ?: r.name).substringBeforeLast('.'))
                r.coverUri?.let { rel(baseId, Uri.parse(it)) }?.let { add(g, "image", it) }
                val romBase = r.name.substringBeforeLast('.')
                if ("$romBase.mp4" in videos) add(g, "video", "./media/videos/$romBase.mp4")
                r.genre?.let { add(g, "genre", it) }
                r.year?.let { add(g, "releasedate", "${it}0101T000000") }
                r.rating?.let { add(g, "rating", "%.1f".format(Locale.US, it / 5.0)) }
                if (r.favorite) add(g, "favorite", "true")
                if (r.playCount > 0) add(g, "playcount", r.playCount.toString())
                r.lastPlayed?.let { add(g, "lastplayed", SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).format(Date(it))) }
                count++
            }

            val existing = baseDoc.findFile("gamelist.xml")
            if (existing != null) {
                baseDoc.createFile("application/octet-stream", "gamelist_$stamp.xml.bak")?.let { bak ->
                    ctx.contentResolver.openInputStream(existing.uri)?.use { i ->
                        ctx.contentResolver.openOutputStream(bak.uri)?.use { o -> i.copyTo(o) }
                    }
                }
            }
            val file = existing ?: baseDoc.createFile("application/octet-stream", "gamelist.xml")
            var written = false
            if (file != null) {
                val t = TransformerFactory.newInstance().newTransformer().apply {
                    setOutputProperty(OutputKeys.INDENT, "yes")
                    setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                }
                val os = ctx.contentResolver.openOutputStream(file.uri, "wt")
                if (os != null) {
                    os.use { t.transform(DOMSource(doc), StreamResult(it)) }
                    written = true
                }
            }
            if (written) { files++; games += count } else failed++
            done++
        }
        onProgress(GamelistProgress(done, bySystem.size, "", false))
        GamelistResult(files, games, failed)
    }
}
