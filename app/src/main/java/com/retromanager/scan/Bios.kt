package com.retromanager.scan

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Known BIOS files per system (checksums from public emulator documentation). The app only CHECKS what is in the
 * user's BIOS folder; it never downloads or distributes BIOS files (they are copyrighted).
 * [group]: files with the same group are alternatives (e.g. one per region) - one of them is enough.
 */
data class BiosSpec(
    val system: String, val file: String, val md5: String?, val required: Boolean,
    val note: String = "", val group: String? = null
)

object BiosDb {
    val all: List<BiosSpec> = listOf(
        BiosSpec("Game Boy Advance", "gba_bios.bin", "a860e8c0b6d573d191e4ec7db1b1e4f6", false),
        BiosSpec("Game Boy", "gb_bios.bin", "32fbbd84168d3482956eb3c5051637f5", false),
        BiosSpec("Game Boy Color", "gbc_bios.bin", "dbfce9db9deaa2567f6a84fde55f9680", false),
        BiosSpec("PlayStation", "scph5501.bin", "490f666e1afb15b7362b406ed1cea246", true, "USA", "region"),
        BiosSpec("PlayStation", "scph5500.bin", "8dd7d5296a650fac7319bce665a6a53c", true, "Japan", "region"),
        BiosSpec("PlayStation", "scph5502.bin", "32736f17079d0b2b7024407c39bd3b50", true, "Europe", "region"),
        BiosSpec("Sega CD", "bios_CD_U.bin", "2efd74e3232ff260e371b99f84024f7f", true, "USA", "region"),
        BiosSpec("Sega CD", "bios_CD_E.bin", "e66fa1dc5820d254611fdcdba0662372", true, "Europe", "region"),
        BiosSpec("Sega CD", "bios_CD_J.bin", "278a9397d192149e84e820ac621a8edd", true, "Japan", "region"),
        BiosSpec("Saturn", "mpr-17933.bin", "3240872c70984b6cbfda1586cab68dbe", true, "USA / Europe", "region"),
        BiosSpec("Saturn", "sega_101.bin", "85ec9ca47d8f6807718151cbcca8b964", true, "Japan", "region"),
        BiosSpec("Dreamcast", "dc_boot.bin", "e10c53c2f8b90bab96ead2d368858623", true),
        BiosSpec("Dreamcast", "dc_flash.bin", "0a93f7940c455905bea6e392dfde92a4", true),
        BiosSpec("Famicom Disk", "disksys.rom", "ca30b50f880eb660a320674ed365ef7a", true),
        BiosSpec("PC Engine", "syscard3.pce", "38179df8f4ac870017db21ebcbf53114", false, "CD games"),
        BiosSpec("Nintendo DS", "bios7.bin", "df692a80a5b1bc90728bc3dfc76cd948", false),
        BiosSpec("Nintendo DS", "bios9.bin", "a392174eb3e572fed6447e956bde4b25", false),
        BiosSpec("Nintendo DS", "firmware.bin", null, false),
        BiosSpec("Neo Geo", "neogeo.zip", null, true)
    )

    /** sizes of the known BIOS files: other files are skipped without hashing */
    val sizes: Set<Long> = setOf(256L, 2304L, 4096L, 8192L, 16384L, 131072L, 262144L, 524288L, 2097152L)
    val names: Set<String> = all.map { it.file.lowercase() }.toSet()
}

data class BiosFound(val name: String, val uri: String, val md5: String)

data class BiosImportResult(val files: Int, val folder: String, val ok: Boolean)

enum class BiosStatus { OK, RENAME, WRONG, MISSING, OPTIONAL }

data class BiosItem(val spec: BiosSpec, val status: BiosStatus, val foundName: String? = null, val foundUri: String? = null)

/** [systems] = only these systems, or null for all known systems. */
fun evaluateBios(found: List<BiosFound>, systems: Set<String>?): List<BiosItem> {
    val specs = BiosDb.all.filter { systems == null || it.system in systems }
    val byMd5 = found.associateBy { it.md5 }
    val byName = found.groupBy { it.name.lowercase() }
    val base = specs.map { s ->
        val byHash = s.md5?.let { byMd5[it] }
        val sameName = byName[s.file.lowercase()]?.firstOrNull()
        when {
            byHash != null ->
                BiosItem(s, if (byHash.name.equals(s.file, true)) BiosStatus.OK else BiosStatus.RENAME, byHash.name, byHash.uri)
            s.md5 == null && sameName != null -> BiosItem(s, BiosStatus.OK, sameName.name, sameName.uri) // no checksum known
            sameName != null -> BiosItem(s, BiosStatus.WRONG, sameName.name, sameName.uri)
            else -> BiosItem(s, if (s.required) BiosStatus.MISSING else BiosStatus.OPTIONAL)
        }
    }
    val satisfied = base
        .filter { it.spec.group != null && (it.status == BiosStatus.OK || it.status == BiosStatus.RENAME) }
        .map { it.spec.system to it.spec.group }.toSet()
    return base.map {
        if (it.status == BiosStatus.MISSING && it.spec.group != null && (it.spec.system to it.spec.group) in satisfied)
            it.copy(status = BiosStatus.OPTIONAL) else it
    }
}

data class BiosProgress(val listing: Boolean, val done: Int, val total: Int, val current: String)

class BiosScanner(private val ctx: Context) {
    private class Child(val id: String, val name: String, val isDir: Boolean, val size: Long)

    /** One cursor query per folder (much faster than asking DocumentFile for every property of every file). */
    private fun children(tree: Uri, parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE
        )
        val out = ArrayList<Child>()
        try {
            ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        Child(
                            c.getString(0), c.getString(1) ?: "",
                            c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                            if (c.isNull(3)) 0L else c.getLong(3)
                        )
                    )
                }
            }
        } catch (e: Exception) { /* unreadable folder: skip */ }
        return out
    }

    /**
     * Lists the BIOS folder (up to 3 levels) and hashes only files that can be a known BIOS:
     * same size as a known BIOS, or same name as one.
     */
    suspend fun scan(dirUri: String, onProgress: (BiosProgress) -> Unit): List<BiosFound> = withContext(Dispatchers.IO) {
        val tree = Uri.parse(dirUri)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val candidates = ArrayList<Child>()
        var seen = 0
        val stack = ArrayDeque<Pair<String, Int>>()
        stack.add(rootId to 0)
        while (stack.isNotEmpty() && seen < 20000) {
            ensureActive()
            val (id, depth) = stack.removeLast()
            for (ch in children(tree, id)) {
                if (ch.isDir) {
                    if (depth < 3) stack.add(ch.id to depth + 1)
                } else {
                    seen++
                    if (ch.size in BiosDb.sizes || ch.name.lowercase() in BiosDb.names) candidates.add(ch)
                }
            }
            onProgress(BiosProgress(true, seen, 0, ""))
        }

        val out = ArrayList<BiosFound>()
        for ((i, ch) in candidates.withIndex()) {
            ensureActive()
            onProgress(BiosProgress(false, i + 1, candidates.size, ch.name))
            val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, ch.id)
            val md5 = if (ch.size > 8L * 1024 * 1024) "" else try {
                val md = MessageDigest.getInstance("MD5")
                ctx.contentResolver.openInputStream(docUri)?.use { s ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val r = s.read(buf); if (r < 0) break; md.update(buf, 0, r) }
                }
                md.digest().joinToString("") { "%02x".format(it) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { continue }
            out.add(BiosFound(ch.name, docUri.toString(), md5))
        }
        out
    }
}
