package com.retromanager.scan

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.retromanager.data.Rom
import com.retromanager.data.RomDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

enum class Phase { IDLE, SCANNING, HASHING, DONE }
data class Progress(val phase: Phase = Phase.IDLE, val done: Int = 0, val total: Int = 0, val current: String = "")

class RomScanner(private val ctx: Context, private val dao: RomDao) {

    /** number of files added, changed, removed or hashed by the last scan (0 = nothing new) */
    var lastChanges: Int = 0
        private set

    private class Ctl(val size: Long, val onPct: (Int) -> Unit, val cancelled: () -> Boolean)

    suspend fun scan(root: Uri, onProgress: (Progress) -> Unit) = withContext(Dispatchers.IO) {
        lastChanges = 0
        val rootDoc = DocumentFile.fromTreeUri(ctx, root) ?: return@withContext
        val found = HashSet<String>()
        walk(rootDoc, Systems.fromFolder(rootDoc.name), found, onProgress)

        // Drop entries whose files no longer exist (chunked: SQLite variable limit).
        val gone = dao.allUris().filter { it !in found }
        lastChanges += gone.size
        gone.chunked(500).forEach { dao.deleteByUris(it); dao.deleteMemberships(it) }

        val pending = dao.unhashed()
        pending.forEachIndexed { i, rom ->
            ensureActive()
            onProgress(Progress(Phase.HASHING, i + 1, pending.size, rom.name))
            val big = rom.size > 32L * 1024 * 1024
            val ctl = Ctl(
                rom.size,
                { pct -> if (big) onProgress(Progress(Phase.HASHING, i + 1, pending.size, "${rom.name} ($pct%)")) },
                { !isActive }
            )
            // targeted update: never overwrite favorites/covers changed while a long hash was running
            hashFile(Uri.parse(rom.uri), rom.name, ctl)?.let { (md5, crc) -> dao.setHash(rom.uri, md5, crc); lastChanges++ }
        }
        onProgress(Progress(Phase.DONE))
    }

    private suspend fun walk(dir: DocumentFile, system: String?, found: MutableSet<String>, onProgress: (Progress) -> Unit) {
        for (child in dir.listFiles()) {
            currentCoroutineContext().ensureActive()
            val name = child.name ?: continue
            if (child.isDirectory) {
                walk(child, Systems.fromFolder(name) ?: system, found, onProgress)
            } else if (Systems.isRom(name)) {
                val uri = child.uri.toString()
                found.add(uri)
                onProgress(Progress(Phase.SCANNING, found.size, 0, name))
                val old = dao.get(uri)
                if (old == null || old.size != child.length() || old.lastModified != child.lastModified()) {
                    lastChanges++
                    val sys = system ?: Systems.fromExtension(name.substringAfterLast('.')) ?: Systems.UNKNOWN
                    dao.upsert(
                        Rom(uri, name, sys, child.length(), child.lastModified(),
                            addedAt = old?.addedAt ?: System.currentTimeMillis(),
                            favorite = old?.favorite ?: false,
                            parentUri = dir.uri.toString(), coverUri = old?.coverUri,
                            genre = old?.genre, year = old?.year, rating = old?.rating,
                            lastPlayed = old?.lastPlayed, playCount = old?.playCount ?: 0, playTime = old?.playTime ?: 0L)
                    )
                } else if (old.parentUri != dir.uri.toString()) {
                    dao.upsert(old.copy(parentUri = dir.uri.toString()))
                }
            }
        }
    }

    /** Single-entry ZIPs are hashed by their content (what DATs list); everything else by the whole file. */
    private fun hashFile(uri: Uri, name: String, ctl: Ctl): Pair<String, String>? = try {
        val inner = if (name.endsWith(".zip", ignoreCase = true)) {
            try { hashSingleEntryZip(uri, ctl) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        } else null
        inner ?: ctx.contentResolver.openInputStream(uri)?.use { digest(it, ctl) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun hashSingleEntryZip(uri: Uri, ctl: Ctl): Pair<String, String>? =
        ctx.contentResolver.openInputStream(uri)?.use { raw ->
            val zis = ZipInputStream(BufferedInputStream(raw))
            val first = zis.nextEntry ?: return@use null
            if (first.isDirectory) return@use null
            val h = digest(zis, Ctl(first.size.takeIf { it > 0 } ?: 0L, ctl.onPct, ctl.cancelled))
            if (zis.nextEntry != null) null else h
        }

    private fun digest(s: InputStream, ctl: Ctl): Pair<String, String> {
        val md5 = MessageDigest.getInstance("MD5")
        val crc = CRC32()
        val buf = ByteArray(256 * 1024)
        var read = 0L
        var lastPct = -5
        while (true) {
            // a multi-GB file must not keep running after the scan was cancelled
            if (ctl.cancelled()) throw CancellationException("scan cancelled")
            val r = s.read(buf)
            if (r < 0) break
            md5.update(buf, 0, r)
            crc.update(buf, 0, r)
            read += r
            if (ctl.size > 0) {
                val pct = (read * 100 / ctl.size).toInt().coerceIn(0, 100)
                if (pct >= lastPct + 5) { lastPct = pct; ctl.onPct(pct) }
            }
        }
        return md5.digest().joinToString("") { "%02x".format(it) } to "%08x".format(crc.value)
    }
}
