package com.retromanager.scan

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ArchiveProgress(val done: Int, val total: Int, val current: String, val running: Boolean)
data class ArchiveResult(val extracted: Int, val compressed: Int, val failed: Int, val savedBytes: Long)

/** Extracts .zip / .7z and zips ROMs. Nothing is ever overwritten; paths inside archives are sanitized. */
object Archives {
    /** ROM extensions worth zipping (cartridge-like). Disc images / CHD / PSP formats are already compressed or multi-file. */
    val compressExt: Set<String> = Systems.romExtensions - setOf("iso", "cue", "bin", "chd", "zip", "7z", "pbp", "cso", "rvz", "gcm")

    fun isArchive(name: String): Boolean = name.substringAfterLast('.', "").lowercase().let { it == "zip" || it == "7z" }
    fun isCompressible(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in compressExt

    class Extracted(val files: List<DocumentFile>, val skipped: Int)

    /**
     * Extracts [archive] into [dest]. [flatten] puts every file directly in [dest] (ROM archives);
     * otherwise the folder structure of the archive is kept (BIOS packs).
     */
    fun extract(
        ctx: Context, archive: Uri, name: String, dest: DocumentFile, flatten: Boolean, cancelled: () -> Boolean
    ): Extracted {
        val files = ArrayList<DocumentFile>()
        var skipped = 0
        val dirs = HashMap<String, DocumentFile>()

        fun sink(entryName: String, input: InputStream) {
            val segs = entryName.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (segs.isEmpty() || segs.any { it == ".." }) { skipped++; return } // zip-slip protection
            val parts = if (flatten) listOf(segs.last()) else segs
            var dir = dest
            for (i in 0 until parts.size - 1) {
                val key = parts.subList(0, i + 1).joinToString("/")
                val next = dirs[key] ?: (dir.findFile(parts[i])?.takeIf { it.isDirectory } ?: dir.createDirectory(parts[i]))
                if (next == null) { skipped++; return }
                dirs[key] = next
                dir = next
            }
            val fileName = parts.last()
            if (dir.findFile(fileName) != null) { skipped++; return } // never overwrite
            val f = dir.createFile("application/octet-stream", fileName)
            if (f == null) { skipped++; return }
            try {
                val out = ctx.contentResolver.openOutputStream(f.uri) ?: throw IllegalStateException("no output")
                out.use { input.copyTo(it) }
            } catch (e: Exception) {
                f.delete()
                throw e
            }
            files.add(f)
        }

        if (name.lowercase().endsWith(".7z")) {
            // SevenZFile needs a seekable file, so the archive is copied to the cache first
            val tmp = File.createTempFile("arch", ".7z", ctx.cacheDir)
            try {
                val input = ctx.contentResolver.openInputStream(archive) ?: throw IllegalStateException("cannot open archive")
                input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                SevenZFile(tmp).use { z ->
                    var e = z.nextEntry
                    while (e != null) {
                        if (cancelled()) throw CancellationException("cancelled")
                        val entry = e
                        if (!entry.isDirectory) z.getInputStream(entry).use { ins -> sink(entry.name, ins) }
                        e = z.nextEntry
                    }
                }
            } finally {
                tmp.delete()
            }
        } else {
            val raw = ctx.contentResolver.openInputStream(archive) ?: throw IllegalStateException("cannot open archive")
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                while (true) {
                    if (cancelled()) throw CancellationException("cancelled")
                    val e = zis.nextEntry ?: break
                    if (e.isDirectory) continue
                    sink(e.name, zis)
                }
            }
        }
        return Extracted(files, skipped)
    }

    /**
     * Zips a ROM into "<name>.zip" next to it and re-reads the zip to check it (CRC32 against [expectedCrc] when known).
     * Returns the new zip, or null when it could not be created or did not pass the check (the partial zip is deleted).
     */
    fun zipRom(
        ctx: Context, parent: DocumentFile, romUri: Uri, romName: String, expectedCrc: String?, cancelled: () -> Boolean
    ): DocumentFile? {
        val zipName = romName.substringBeforeLast('.') + ".zip"
        if (parent.findFile(zipName) != null) return null
        val out = parent.createFile("application/zip", zipName) ?: return null
        try {
            val os = ctx.contentResolver.openOutputStream(out.uri) ?: throw IllegalStateException("no output")
            ZipOutputStream(BufferedOutputStream(os)).use { zos ->
                zos.setLevel(6)
                zos.putNextEntry(ZipEntry(romName))
                val ins = ctx.contentResolver.openInputStream(romUri) ?: throw IllegalStateException("cannot read ROM")
                ins.use { i ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        if (cancelled()) throw CancellationException("cancelled")
                        val r = i.read(buf)
                        if (r < 0) break
                        zos.write(buf, 0, r)
                    }
                }
                zos.closeEntry()
            }
            // verify by reading the zip back
            val crc = CRC32()
            var readable = false
            ctx.contentResolver.openInputStream(out.uri)?.use { ins ->
                ZipInputStream(BufferedInputStream(ins)).use { z ->
                    if (z.nextEntry != null) {
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val r = z.read(buf)
                            if (r < 0) break
                            crc.update(buf, 0, r)
                        }
                        readable = true
                    }
                }
            }
            if (!readable) throw IllegalStateException("empty zip")
            if (expectedCrc != null && "%08x".format(crc.value) != expectedCrc.lowercase()) throw IllegalStateException("crc mismatch")
            return out
        } catch (e: CancellationException) {
            out.delete()
            throw e
        } catch (e: Exception) {
            out.delete()
            return null
        }
    }
}
