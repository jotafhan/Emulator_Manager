package com.retromanager.scan

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.retromanager.data.Rom
import com.retromanager.data.RomDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.text.Normalizer
import javax.xml.parsers.DocumentBuilderFactory

/** phase 0 = looking for images (done = entries seen), phase 1 = matching games (done/total) */
data class ImportProgress(val phase: Int, val done: Int, val total: Int, val running: Boolean)
data class ImportResult(val linked: Int, val gamelists: Int, val images: Int)

/**
 * Links covers that already exist (for example scraped on an R36S / EmulationStation) to the games, WITHOUT copying
 * or changing anything: the cover simply points to the existing image file.
 * Sources: gamelist.xml (<image>/<thumbnail>, relative paths such as ./Imgs/x.png) and image file names such as
 * "Game-image.png" / "Game.png" in folders like Imgs, images, media/images.
 */
class MediaImporter(private val ctx: Context, private val dao: RomDao) {
    private class F(val id: String, val name: String, val path: String, val system: String?, val score: Int)
    private class Child(val id: String, val name: String, val isDir: Boolean)

    private val imgExt = setOf("png", "jpg", "jpeg", "webp")
    private val suffixes = listOf(
        "-image", "-thumbnail", "-thumb", "-boxart", "-box", "-cover", "-screenshot", "-snap", "-title", "-fanart",
        "_image", "_thumb", "_boxart", "_box", "_cover", "_screenshot", "_snap", "_title"
    )
    private val skipSuffixes = listOf("-marquee", "-wheel", "-logo", "-map", "_marquee", "_wheel", "_logo")
    private val diacritics = Regex("\\p{Mn}+")
    private val nonAlnum = Regex("[^a-z0-9]+")
    private val tags = Regex("""\s*[(\[][^)\]]*[)\]]""")

    private fun norm(fileName: String): String {
        var b = fileName.substringBeforeLast('.').lowercase()
        for (s in suffixes) if (b.endsWith(s)) { b = b.removeSuffix(s); break }
        b = Normalizer.normalize(b, Normalizer.Form.NFD).replace(diacritics, "")
        return b.replace(nonAlnum, " ").trim()
    }

    /** same as norm() but ignoring (USA), [!], (Rev 1)... so "Game (Europe)" can use the cover of "Game (USA)" */
    private fun loose(fileName: String): String = norm(tags.replace(fileName.substringBeforeLast('.'), "") + ".x")

    private fun score(name: String, dir: String): Int {
        val n = name.substringBeforeLast('.').lowercase()
        val d = dir.lowercase()
        return when {
            skipSuffixes.any { n.endsWith(it) } || d.contains("marquee") || d.contains("wheel") || d.contains("logo") || d.contains("video") -> 0
            n.endsWith("-thumb") || n.endsWith("_thumb") || n.endsWith("-thumbnail") ||
                d.contains("screenshot") || d.contains("snap") || d.contains("thumb") -> 2
            else -> 3
        }
    }

    private fun systemOf(dir: String): String? = dir.split('/').firstNotNullOfOrNull { Systems.fromFolder(it) }

    private fun children(tree: Uri, parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val out = ArrayList<Child>()
        try {
            ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    out.add(Child(c.getString(0), c.getString(1) ?: "", c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR))
                }
            }
        } catch (e: Exception) { /* unreadable folder */ }
        return out
    }

    private fun tail(path: String): String = path.split('/').takeLast(2).joinToString("/")

    private fun resolve(dir: String, rel: String, byPath: Map<String, F>, byTail: Map<String, F>): F? {
        val segs = ArrayList<String>()
        val r = rel.replace('\\', '/')
        if (!r.startsWith("/")) dir.split('/').filter { it.isNotEmpty() }.forEach { segs.add(it) }
        for (s in r.split('/')) {
            when (s) {
                "", "." -> {}
                ".." -> if (segs.isNotEmpty()) segs.removeAt(segs.size - 1)
                else -> segs.add(s)
            }
        }
        byPath[segs.joinToString("/").lowercase()]?.let { return it }
        // absolute path written on another device (/roms/gba/Imgs/x.png): match by the last two segments
        return if (segs.size >= 2) byTail[tail(segs.joinToString("/").lowercase())] else null
    }

    private fun pick(list: List<F>?, system: String): F? =
        list?.filter { it.system == null || it.system == system }
            ?.sortedWith(compareByDescending<F> { it.system == system }.thenByDescending { it.score })
            ?.firstOrNull()

    suspend fun run(roms: List<Rom>, sourceUri: String, onProgress: (ImportProgress) -> Unit): ImportResult =
        withContext(Dispatchers.IO) {
            val tree = Uri.parse(sourceUri)
            val rootId = DocumentsContract.getTreeDocumentId(tree)

            // 1) list the folder (a few levels deep)
            val images = ArrayList<F>()
            val gamelists = ArrayList<Pair<String, String>>() // dir path, document id
            val byPath = HashMap<String, F>()
            val byTail = HashMap<String, F>()
            val stack = ArrayDeque<Triple<String, String, Int>>()
            stack.add(Triple(rootId, "", 0))
            var seen = 0
            while (stack.isNotEmpty() && seen < 80000) {
                ensureActive()
                val (id, dir, depth) = stack.removeLast()
                for (ch in children(tree, id)) {
                    seen++
                    val path = if (dir.isEmpty()) ch.name else "$dir/${ch.name}"
                    if (ch.isDir) {
                        if (depth < 6) stack.add(Triple(ch.id, path, depth + 1))
                    } else if (ch.name.equals("gamelist.xml", true)) {
                        gamelists.add(dir to ch.id)
                    } else if (ch.name.substringAfterLast('.', "").lowercase() in imgExt) {
                        val sc = score(ch.name, dir)
                        if (sc > 0) {
                            val f = F(ch.id, ch.name, path.lowercase(), systemOf(dir), sc)
                            images.add(f); byPath[f.path] = f; byTail[tail(f.path)] = f
                        }
                    }
                }
                onProgress(ImportProgress(0, seen, 0, true))
            }
            val byName = HashMap<String, MutableList<F>>()
            val byLoose = HashMap<String, MutableList<F>>()
            for (f in images) {
                byName.getOrPut(norm(f.name)) { ArrayList() }.add(f)
                byLoose.getOrPut(loose(f.name)) { ArrayList() }.add(f)
            }

            // 2) gamelist.xml entries (they say exactly which image belongs to which game)
            val gl = HashMap<String, F>() // "<system>|<normalized rom name>" and "|<normalized rom name>"
            val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            for ((dir, id) in gamelists) {
                ensureActive()
                val doc = try {
                    ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))
                        ?.use { builder.parse(it) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: continue
                val sys = systemOf(dir)
                val games = doc.getElementsByTagName("game")
                for (i in 0 until games.length) {
                    val g = games.item(i) as Element
                    val p = g.getElementsByTagName("path").item(0)?.textContent?.trim() ?: continue
                    val img = (g.getElementsByTagName("image").item(0)?.textContent
                        ?: g.getElementsByTagName("thumbnail").item(0)?.textContent)?.trim()
                    if (img.isNullOrEmpty()) continue
                    val f = resolve(dir, img, byPath, byTail) ?: continue
                    val key = norm(p.substringAfterLast('/'))
                    gl.putIfAbsent("${sys ?: ""}|$key", f)
                    gl.putIfAbsent("|$key", f)
                }
            }

            // 3) match the games that still have no cover
            val todo = roms.filter { it.coverUri == null }
            var linked = 0
            for ((i, r) in todo.withIndex()) {
                ensureActive()
                val names = listOfNotNull(r.name, r.datName)
                var found: F? = null
                for (nm in names) {
                    val k = norm(nm)
                    found = gl["${r.system}|$k"] ?: gl["|$k"] ?: pick(byName[k], r.system)
                    if (found != null) break
                }
                if (found == null) {
                    for (nm in names) {
                        found = pick(byLoose[loose(nm)], r.system)
                        if (found != null) break
                    }
                }
                if (found != null) {
                    dao.setCover(r.uri, DocumentsContract.buildDocumentUriUsingTree(tree, found.id).toString())
                    linked++
                }
                if (i % 20 == 0) onProgress(ImportProgress(1, i, todo.size, true))
            }
            onProgress(ImportProgress(1, todo.size, todo.size, false))
            ImportResult(linked, gamelists.size, images.size)
        }
}
