package com.retromanager.scan

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SaveSource(val label: String, val uri: String)
data class BackupInfo(val name: String, val uri: String, val size: Long, val modified: Long)
enum class RestoreMode { MISSING, NEWER, ALL }
data class RestorePlan(val backup: BackupInfo, val missing: Int, val newer: Int, val older: Int, val same: Int, val unmapped: Int)
/** kind: BACKUP | RESTORE | ANALYZE */
data class BackupProgress(val kind: String = "", val done: Int = 0, val total: Int = 0, val current: String = "", val running: Boolean = false)
/** code: OK | NO_SOURCES | NO_DEST | ERROR | BAD_BACKUP | SAFETY_FAILED */
data class OpResult(val kind: String, val code: String, val n1: Int = 0, val n2: Int = 0, val n3: Int = 0, val bytes: Long = 0)

/**
 * Zip-based backup/restore of emulator save folders (SAF).
 * Zip layout: manifest.json first, then "<folder label>/<relative path>" entries.
 */
class BackupManager(private val ctx: Context) {

    private class Local(val file: DocumentFile, val size: Long, val time: Long)
    private class LocalIndex {
        val files = HashMap<String, Local>()
        val dirs = HashMap<String, DocumentFile>()
        val roots = HashMap<String, DocumentFile>()
    }
    private class ManEntry(val path: String, val size: Long, val time: Long)
    private enum class Cmp { MISSING, NEWER, OLDER, SAME, UNMAPPED }

    private fun index(sources: List<SaveSource>): LocalIndex {
        val ix = LocalIndex()
        for (s in sources) {
            val root = DocumentFile.fromTreeUri(ctx, Uri.parse(s.uri)) ?: continue
            ix.roots[s.label] = root
            ix.dirs[s.label] = root
            walk(root, s.label, "", ix)
        }
        return ix
    }

    private fun walk(dir: DocumentFile, label: String, prefix: String, ix: LocalIndex) {
        for (c in dir.listFiles()) {
            val n = c.name ?: continue
            if (c.isDirectory) {
                ix.dirs["$label/$prefix$n"] = c
                walk(c, label, "$prefix$n/", ix)
            } else {
                ix.files["$label/$prefix$n"] = Local(c, c.length(), c.lastModified())
            }
        }
    }

    suspend fun backup(
        sources: List<SaveSource>, destUri: String?, keep: Int, prefix: String,
        protect: String? = null, onProgress: (BackupProgress) -> Unit
    ): OpResult = withContext(Dispatchers.IO) {
        if (sources.isEmpty()) return@withContext OpResult("BACKUP", "NO_SOURCES")
        val dest = destUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) }
        if (dest == null || !dest.canWrite()) return@withContext OpResult("BACKUP", "NO_DEST")

        onProgress(BackupProgress("ANALYZE", running = true))
        val items = index(sources).files.entries.sortedBy { it.key }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val zipFile = dest.createFile("application/zip", "${prefix}_$stamp.zip")
            ?: return@withContext OpResult("BACKUP", "ERROR")

        var errors = 0; var written = 0; var bytes = 0L
        try {
            val raw = ctx.contentResolver.openOutputStream(zipFile.uri) ?: throw IllegalStateException("no stream")
            ZipOutputStream(BufferedOutputStream(raw)).use { zos ->
                zos.setLevel(6)
                val manifest = JSONObject()
                manifest.put("version", 1)
                manifest.put("created", System.currentTimeMillis())
                manifest.put("sources", JSONArray(sources.map { it.label }))
                val arr = JSONArray()
                for (e in items) arr.put(JSONObject().put("p", e.key).put("s", e.value.size).put("t", e.value.time))
                manifest.put("files", arr)
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                for ((i, e) in items.withIndex()) {
                    ensureActive()
                    onProgress(BackupProgress("BACKUP", i + 1, items.size, e.key, true))
                    val input = try { ctx.contentResolver.openInputStream(e.value.file.uri) } catch (ex: Exception) { null }
                    if (input == null) { errors++; continue }
                    try {
                        input.use {
                            val z = ZipEntry(e.key)
                            z.time = e.value.time
                            zos.putNextEntry(z)
                            bytes += it.copyTo(zos)
                            zos.closeEntry()
                            written++
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        errors++
                    }
                }
            }
        } catch (e: Exception) {
            zipFile.delete() // never leave a half-written backup behind
            if (e is CancellationException) throw e
            return@withContext OpResult("BACKUP", "ERROR")
        }

        if (keep > 0) {
            dest.listFiles()
                .filter { f -> f.name?.let { it.startsWith("${prefix}_") && it.endsWith(".zip") && it != protect } == true }
                .sortedByDescending { it.name }
                .drop(keep)
                .forEach { it.delete() }
        }
        OpResult("BACKUP", "OK", written, 0, errors, bytes)
    }

    suspend fun list(destUri: String?): List<BackupInfo> = withContext(Dispatchers.IO) {
        val dest = destUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) } ?: return@withContext emptyList()
        dest.listFiles().mapNotNull { f ->
            val n = f.name ?: return@mapNotNull null
            if (n.endsWith(".zip") && (n.startsWith("saves_") || n.startsWith("prerestore_"))) {
                BackupInfo(n, f.uri.toString(), f.length(), f.lastModified())
            } else null
        }.sortedWith(compareByDescending<BackupInfo> { it.modified }.thenByDescending { it.name })
    }

    private fun readManifest(info: BackupInfo): List<ManEntry>? = try {
        ctx.contentResolver.openInputStream(Uri.parse(info.uri))?.use { raw ->
            val zis = ZipInputStream(raw.buffered())
            var e = zis.nextEntry
            while (e != null && e.name != "manifest.json") e = zis.nextEntry
            if (e == null) null else {
                val arr = JSONObject(String(zis.readBytes(), Charsets.UTF_8)).getJSONArray("files")
                (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    ManEntry(o.getString("p"), o.getLong("s"), o.getLong("t"))
                }
            }
        }
    } catch (ex: Exception) {
        null
    }

    private fun compare(e: ManEntry, ix: LocalIndex): Cmp {
        val label = e.path.substringBefore('/')
        if (label !in ix.roots) return Cmp.UNMAPPED
        val l = ix.files[e.path] ?: return Cmp.MISSING
        val dt = e.time - l.time
        return when {
            dt > 2000 -> Cmp.NEWER
            dt < -2000 -> Cmp.OLDER
            l.size != e.size -> Cmp.NEWER
            else -> Cmp.SAME
        }
    }

    suspend fun analyze(info: BackupInfo, sources: List<SaveSource>): RestorePlan? = withContext(Dispatchers.IO) {
        val man = readManifest(info) ?: return@withContext null
        val ix = index(sources)
        var m = 0; var n = 0; var o = 0; var s = 0; var u = 0
        for (e in man) when (compare(e, ix)) {
            Cmp.MISSING -> m++
            Cmp.NEWER -> n++
            Cmp.OLDER -> o++
            Cmp.SAME -> s++
            Cmp.UNMAPPED -> u++
        }
        RestorePlan(info, m, n, o, s, u)
    }

    private fun ensureDir(ix: LocalIndex, label: String, segs: List<String>): DocumentFile? {
        var cur = ix.dirs[label] ?: return null
        var key = label
        for (seg in segs) {
            key = "$key/$seg"
            val cached = ix.dirs[key]
            cur = cached ?: (cur.findFile(seg)?.takeIf { it.isDirectory } ?: cur.createDirectory(seg))
                ?.also { ix.dirs[key] = it } ?: return null
        }
        return cur
    }

    suspend fun restore(
        info: BackupInfo, sources: List<SaveSource>, mode: RestoreMode, onProgress: (BackupProgress) -> Unit
    ): OpResult = withContext(Dispatchers.IO) {
        val man = readManifest(info) ?: return@withContext OpResult("RESTORE", "BAD_BACKUP")
        val ix = index(sources)
        val wanted = HashSet<String>()
        for (e in man) {
            val c = compare(e, ix)
            val take = when (mode) {
                RestoreMode.MISSING -> c == Cmp.MISSING
                RestoreMode.NEWER -> c == Cmp.MISSING || c == Cmp.NEWER
                RestoreMode.ALL -> c == Cmp.MISSING || c == Cmp.NEWER || c == Cmp.OLDER
            }
            if (take) wanted.add(e.path)
        }
        val skipped = man.size - wanted.size
        var restored = 0; var errors = 0; var done = 0

        if (wanted.isNotEmpty()) {
            val raw = ctx.contentResolver.openInputStream(Uri.parse(info.uri))
                ?: return@withContext OpResult("RESTORE", "BAD_BACKUP")
            raw.use { r ->
                val zis = ZipInputStream(r.buffered())
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory || entry.name !in wanted) continue
                    ensureActive()
                    done++
                    onProgress(BackupProgress("RESTORE", done, wanted.size, entry.name, true))
                    val parts = entry.name.split('/')
                    // refuse odd paths (zip-slip) and malformed entries
                    if (parts.size < 2 || parts.any { it.isEmpty() || it == ".." || it == "." }) { errors++; continue }
                    try {
                        val parent = ensureDir(ix, parts[0], parts.subList(1, parts.size - 1))
                            ?: throw IllegalStateException("no dir")
                        val target = ix.files[entry.name]?.file
                            ?: parent.createFile("application/octet-stream", parts.last())
                            ?: throw IllegalStateException("no file")
                        val out = ctx.contentResolver.openOutputStream(target.uri, "wt")
                            ?: throw IllegalStateException("no stream")
                        out.use { zis.copyTo(it) }
                        restored++
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        errors++
                    }
                }
            }
        }
        OpResult("RESTORE", "OK", restored, skipped, errors)
    }
}
