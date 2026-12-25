package com.retromanager.scan

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.retromanager.R
import com.retromanager.data.Rom
import com.retromanager.data.RomDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

enum class ScrapeSource(val labelRes: Int) {
    AUTO(R.string.source_auto), LIBRETRO(R.string.source_libretro), SCREENSCRAPER(R.string.source_ss)
}

data class SsCreds(val user: String = "", val pass: String = "", val devId: String = "", val devPass: String = "") {
    val complete: Boolean get() = user.isNotBlank() && pass.isNotBlank() && devId.isNotBlank() && devPass.isNotBlank()
}

data class ScrapeOptions(
    val boxart: Boolean, val snap: Boolean, val video: Boolean,
    val source: ScrapeSource, val ss: SsCreds,
    val region: SsRegion = SsRegion.AUTO, val cover: CoverStyle = CoverStyle.BOX_2D,
    /** folder chosen in Settings for scraped media; null = next to the ROMs (media/images ...) */
    val mediaRoot: String? = null
)

data class ScrapeProgress(
    val done: Int = 0, val total: Int = 0, val current: String = "",
    val found: Int = 0, val missing: Int = 0, val errors: Int = 0, val running: Boolean = false,
    /** SS_AUTH | SS_QUOTA | null */
    val notice: String? = null
)

private class MediaFile(val uri: Uri, val name: String)
private class Got(val file: MediaFile?, val error: Boolean)
private class GameMedia(val rom: Rom, val imagePath: String?, val videoPath: String?, val title: String)

/**
 * Downloads box art / screenshots (and videos with ScreenScraper) and saves them under
 * <rom folder>/media/{images,screenshots,videos}, then adds entries to gamelist.xml.
 *
 * Sources: libretro-thumbnails (name from the DAT match, i.e. found by hash) and ScreenScraper (direct hash lookup).
 */
class MediaScraper(private val ctx: Context, private val dao: RomDao) {

    private val imgExt = listOf("png", "jpg", "jpeg")

    suspend fun run(roms: List<Rom>, opt: ScrapeOptions, onProgress: (ScrapeProgress) -> Unit) =
        withContext(Dispatchers.IO) {
            val useLibretro = opt.source != ScrapeSource.SCREENSCRAPER
            val client = if (opt.source != ScrapeSource.LIBRETRO && opt.ss.complete) ScreenScraperClient(opt.ss, opt.region, opt.cover) else null
            var ssBlocked = false
            var notice: String? = null

            val todo = roms.filter {
                it.parentUri != null &&
                    ((useLibretro && Systems.libretroDir(it.system) != null) ||
                        (client != null && Systems.ssSystemId(it.system) != null))
            }
            var done = 0; var found = 0; var missing = 0; var errors = 0
            fun report(cur: String, running: Boolean = true) =
                onProgress(ScrapeProgress(done, todo.size, cur, found, missing, errors, running, notice))
            report("")

            val mediaRootDoc = opt.mediaRoot?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) }?.takeIf { it.canWrite() }
            for ((parent, list) in todo.groupBy { it.parentUri!! }) {
                ensureActive()
                val dir = DocumentFile.fromTreeUri(ctx, Uri.parse(parent))
                if (dir == null || !dir.canWrite()) { missing += list.size; done += list.size; report(""); continue }
                val outRoot = mediaRootDoc?.let { childDir(it, Uri.decode(parent).substringAfterLast('/')) }
                fun mediaSub(kind: String): DocumentFile? =
                    if (mediaRootDoc != null) outRoot?.let { childDir(it, kind) } else subDir(dir, "media", kind)
                val imgDir = if (opt.boxart) mediaSub("images") else null
                val snapDir = if (opt.snap) mediaSub("screenshots") else null
                val vidDir = if (opt.video && client != null) mediaSub("videos") else null
                val imgFiles = imgDir?.let { listing(it) } ?: emptyMap()
                val snapFiles = snapDir?.let { listing(it) } ?: emptyMap()
                val vidFiles = vidDir?.let { listing(it) } ?: emptyMap()
                val results = ArrayList<GameMedia>()

                for (rom in list) {
                    ensureActive()
                    report(rom.name)
                    val base = rom.name.substringBeforeLast('.')
                    var box = existing(imgFiles, base, imgExt)
                    var shot = existing(snapFiles, base, imgExt)
                    var vid = existing(vidFiles, base, listOf("mp4"))
                    var title: String? = null
                    var failed = false

                    // 1) libretro-thumbnails: name comes from the DAT match (hash) when available
                    val lrDir = Systems.libretroDir(rom.system)
                    if (useLibretro && lrDir != null) {
                        val game = (rom.datName ?: rom.name).substringBeforeLast('.')
                        if (imgDir != null && box == null) {
                            val g = fetchUrl(libretroUrl(lrDir, "Named_Boxarts", game), imgDir, "$base.png", "image/png")
                            box = g.file; if (g.error) failed = true; if (g.file != null) title = game
                        }
                        if (snapDir != null && shot == null) {
                            val g = fetchUrl(libretroUrl(lrDir, "Named_Snaps", game), snapDir, "$base.png", "image/png")
                            shot = g.file; if (g.error) failed = true; if (g.file != null) title = game
                        }
                    }

                    // 2) ScreenScraper: direct lookup by hash for whatever is still missing
                    val ssId = Systems.ssSystemId(rom.system)
                    if (client != null && !ssBlocked && ssId != null && rom.md5 != null &&
                        ((imgDir != null && box == null) || (snapDir != null && shot == null) || (vidDir != null && vid == null))
                    ) {
                        val r = client.lookup(rom, ssId)
                        when (r.status) {
                            ScreenScraperClient.Status.OK -> {
                                if (r.title != null) title = r.title
                                val b = r.box; val s = r.shot; val v = r.video
                                if (imgDir != null && box == null && b != null) {
                                    val g = fetchUrl(b.url, imgDir, "$base.${b.ext}", mimeFor(b.ext))
                                    box = g.file; if (g.error) failed = true
                                }
                                if (snapDir != null && shot == null && s != null) {
                                    val g = fetchUrl(s.url, snapDir, "$base.${s.ext}", mimeFor(s.ext))
                                    shot = g.file; if (g.error) failed = true
                                }
                                if (vidDir != null && vid == null && v != null) {
                                    val g = fetchUrl(v.url, vidDir, "$base.${v.ext}", mimeFor(v.ext))
                                    vid = g.file; if (g.error) failed = true
                                }
                            }
                            ScreenScraperClient.Status.AUTH -> { ssBlocked = true; notice = "SS_AUTH" }
                            ScreenScraperClient.Status.QUOTA -> { ssBlocked = true; notice = "SS_QUOTA" }
                            ScreenScraperClient.Status.ERROR -> failed = true
                            ScreenScraperClient.Status.NOT_FOUND -> {}
                        }
                        delay(1000) // ScreenScraper asks for one request at a time
                    }

                    if (failed) errors++
                    val cover = box ?: shot
                    if (cover != null) {
                        if (rom.coverUri != cover.uri.toString()) dao.setCover(rom.uri, cover.uri.toString())
                        found++
                    } else missing++
                    if (cover != null || vid != null) {
                        results.add(
                            GameMedia(
                                rom,
                                imagePath = box?.let { "./media/images/${it.name}" } ?: shot?.let { "./media/screenshots/${it.name}" },
                                videoPath = vid?.let { "./media/videos/${it.name}" },
                                title = title ?: base
                            )
                        )
                    }
                    done++
                }
                if (results.isNotEmpty() && mediaRootDoc == null) try { updateGamelist(dir, results) } catch (e: Exception) { /* keep media, skip XML */ }
            }
            report("", running = false)
        }

    private fun listing(d: DocumentFile): Map<String, DocumentFile> =
        d.listFiles().mapNotNull { f -> f.name?.let { it to f } }.toMap()

    private fun existing(files: Map<String, DocumentFile>, base: String, exts: List<String>): MediaFile? {
        for (e in exts) {
            val n = "$base.$e"
            files[n]?.let { return MediaFile(it.uri, n) }
        }
        return null
    }

    private fun childDir(d: DocumentFile, n: String): DocumentFile? =
        d.findFile(n)?.takeIf { it.isDirectory } ?: d.createDirectory(n)

    private fun subDir(dir: DocumentFile, a: String, b: String): DocumentFile? =
        childDir(dir, a)?.let { childDir(it, b) }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun sanitize(s: String) = s.replace(Regex("[&*/:`<>?\\\\|]"), "_")
    private fun libretroUrl(system: String, kind: String, game: String) =
        "https://thumbnails.libretro.com/${enc(system)}/$kind/${enc(sanitize(game))}.png"

    private fun mimeFor(ext: String) = when (ext.lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }

    private fun fetchUrl(url: String, dir: DocumentFile, fileName: String, mime: String): Got {
        var created: DocumentFile? = null
        val conn = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return Got(null, true) }
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "RetroROMMaster/0.5")
            when (conn.responseCode) {
                200 -> {
                    val file = dir.createFile(mime, fileName) ?: return Got(null, true)
                    created = file
                    val ok = ctx.contentResolver.openOutputStream(file.uri)?.use { out ->
                        conn.inputStream.use { it.copyTo(out) }
                        true
                    } ?: false
                    if (!ok) { file.delete(); Got(null, true) } else Got(MediaFile(file.uri, file.name ?: fileName), false)
                }
                404 -> Got(null, false)
                else -> Got(null, true)
            }
        } catch (e: Exception) {
            created?.delete() // do not leave a partial file behind
            Got(null, true)
        } finally {
            conn.disconnect()
        }
    }

    private fun stripWhitespace(n: Node) {
        var c = n.firstChild
        while (c != null) {
            val next = c.nextSibling
            if (c.nodeType == Node.TEXT_NODE && c.textContent.isNullOrBlank()) n.removeChild(c) else stripWhitespace(c)
            c = next
        }
    }

    /** Adds <image>/<video> to each game in gamelist.xml (creates entries/file if missing). Never overwrites existing tags. */
    private fun updateGamelist(dir: DocumentFile, items: List<GameMedia>) {
        val resolver = ctx.contentResolver
        val existingFile = dir.findFile("gamelist.xml")
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val doc: Document = if (existingFile != null) {
            // If the current file cannot be parsed we leave it untouched.
            (try { resolver.openInputStream(existingFile.uri)?.use { builder.parse(it) } } catch (e: Exception) { null }) ?: return
        } else {
            builder.newDocument().also { it.appendChild(it.createElement("gameList")) }
        }
        stripWhitespace(doc.documentElement)

        val root = doc.documentElement
        var changed = existingFile == null
        fun textEl(tag: String, text: String): Element = doc.createElement(tag).also { it.textContent = text }
        fun ensure(g: Element, tag: String, value: String) {
            val el = g.getElementsByTagName(tag).item(0)
            if (el == null) { g.appendChild(textEl(tag, value)); changed = true }
            else if (el.textContent.isNullOrBlank()) { el.textContent = value; changed = true }
        }

        val byPath = HashMap<String, Element>()
        val games = root.getElementsByTagName("game")
        for (i in 0 until games.length) {
            val g = games.item(i) as Element
            g.getElementsByTagName("path").item(0)?.textContent?.trim()?.let { byPath[it] = g }
        }
        for (m in items) {
            val path = "./${m.rom.name}"
            val g = byPath[path] ?: byPath[m.rom.name] ?: doc.createElement("game").also { e ->
                root.appendChild(e)
                e.appendChild(textEl("path", path))
                e.appendChild(textEl("name", m.title))
                changed = true
            }
            m.imagePath?.let { ensure(g, "image", it) }
            m.videoPath?.let { ensure(g, "video", it) }
        }
        if (!changed) return

        // One-time backup of the user's original file
        if (existingFile != null && dir.findFile("gamelist.xml.bak") == null) {
            dir.createFile("application/octet-stream", "gamelist.xml.bak")?.let { bak ->
                resolver.openInputStream(existingFile.uri)?.use { i ->
                    resolver.openOutputStream(bak.uri)?.use { o -> i.copyTo(o) }
                }
            }
        }

        val file = existingFile ?: dir.createFile("application/octet-stream", "gamelist.xml") ?: return
        val t = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }
        resolver.openOutputStream(file.uri, "wt")?.use { t.transform(DOMSource(doc), StreamResult(it)) }
    }
}
