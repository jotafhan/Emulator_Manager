package com.retromanager.ui

import android.app.Application
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.compose.runtime.Stable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.retromanager.data.AppDatabase
import com.retromanager.data.CollectionRom
import com.retromanager.data.DatInfo
import com.retromanager.data.PlaySession
import com.retromanager.data.Rom
import com.retromanager.data.RomCollection
import com.retromanager.data.Secrets
import com.retromanager.data.SystemStat
import com.retromanager.scan.ArchiveProgress
import com.retromanager.scan.ArchiveResult
import com.retromanager.scan.Archives
import com.retromanager.scan.AutoBackup
import com.retromanager.scan.BackupInfo
import com.retromanager.scan.BackupManager
import com.retromanager.scan.BackupProgress
import com.retromanager.scan.BiosFound
import com.retromanager.scan.BiosImportResult
import com.retromanager.scan.BiosItem
import com.retromanager.scan.BiosProgress
import com.retromanager.scan.BiosScanner
import com.retromanager.scan.GamelistGenerator
import com.retromanager.scan.GamelistProgress
import com.retromanager.scan.GamelistResult
import com.retromanager.scan.ImportProgress
import com.retromanager.scan.Launcher
import com.retromanager.scan.ImportResult
import com.retromanager.scan.MediaImporter
import com.retromanager.scan.MetaFetcher
import com.retromanager.scan.MetaProgress
import com.retromanager.scan.CoverStyle
import com.retromanager.scan.OpResult
import com.retromanager.scan.RestorePlan
import com.retromanager.scan.RomTags
import com.retromanager.scan.SsRegion
import com.retromanager.scan.DatRepository
import com.retromanager.scan.RestoreMode
import com.retromanager.scan.SaveSource
import com.retromanager.scan.MediaScraper
import com.retromanager.scan.ScrapeOptions
import com.retromanager.scan.ScrapeProgress
import com.retromanager.scan.ScrapeSource
import com.retromanager.scan.ScreenScraperClient
import com.retromanager.scan.SsCreds
import com.retromanager.scan.SsTest
import com.retromanager.scan.Phase
import com.retromanager.scan.Progress
import com.retromanager.scan.RomScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

/** Throttles progress updates so long operations do not trigger a recomposition per file. */
private class Throttle(private val ms: Long) {
    private var last = 0L
    fun ok(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return if (now - last >= ms) { last = now; true } else false
    }
}

// @Stable lets screens that take the ViewModel be skipped when their own state did not change
@OptIn(FlowPreview::class)
@Stable
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val scanThrottle = Throttle(120)
    private val backupThrottle = Throttle(120)
    private val scrapeThrottle = Throttle(120)

    private val dao = AppDatabase.get(app).romDao()
    private val scanner = RomScanner(app, dao)
    private val dats = DatRepository(app, dao)
    private val scraper = MediaScraper(app, dao)
    private var scrapeJob: Job? = null
    private val prefs = app.getSharedPreferences("prefs", 0)
    private var job: Job? = null

    val roms: StateFlow<List<Rom>> = dao.observeAll().debounce(150).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val stats: StateFlow<List<SystemStat>> = dao.observeStats().debounce(150).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val duplicates: StateFlow<List<Rom>> = dao.observeDuplicates().debounce(150).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** loaded DATs with their entry counts (the DAT name tells which system it belongs to) */
    val datList: StateFlow<List<DatInfo>> = dao.observeDats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** uri -> tag bits (PT-BR, hack, Definitive...), computed off the main thread */
    val romTags: StateFlow<Map<String, Int>> = roms.map { RomTags.compute(it) }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val datCount: StateFlow<Int> = dao.observeDatCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val collections: StateFlow<List<RomCollection>> = dao.observeCollections().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val memberships: StateFlow<Map<Long, Set<String>>> = dao.observeMemberships()
        .map { list -> list.groupBy({ it.collectionId }, { it.romUri }).mapValues { it.value.toSet() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val layoutGrid = MutableStateFlow(prefs.getBoolean("grid", false))
    val sort = MutableStateFlow(
        try { SortMode.valueOf(prefs.getString("sort", "NAME") ?: "NAME") } catch (e: Exception) { SortMode.NAME }
    )

    val progress = MutableStateFlow(Progress())
    val rootUri = MutableStateFlow(prefs.getString("root", null))

    /** null = idle, -1 = matching ROMs, >= 0 = DAT entries imported so far */
    val datBusy = MutableStateFlow<Int?>(null)

    /** null = no error, "EMPTY" = file had no ROM entries, otherwise the exception message */
    val datError = MutableStateFlow<String?>(null)

    fun setRoot(uri: Uri) {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        prefs.edit().putString("root", uri.toString()).apply()
        rootUri.value = uri.toString()
        refreshFolderNames()
        scan()
    }

    fun scan() {
        val root = rootUri.value ?: return
        job?.cancel()
        job = viewModelScope.launch {
            try {
                scanner.scan(Uri.parse(root)) { p -> if (scanThrottle.ok()) progress.value = p }
                if (scanner.lastChanges > 0) dats.verify() // nothing new = nothing to re-check
            } finally {
                progress.value = Progress(Phase.DONE)
            }
        }
    }

    fun importDat(uri: Uri) {
        viewModelScope.launch {
            try {
                datError.value = null
                datBusy.value = 0
                val n = dats.import(uri) { datBusy.value = it }
                if (n == 0) datError.value = "EMPTY"
                datBusy.value = -1
                dats.verify()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                datError.value = e.message ?: e.javaClass.simpleName
            } finally {
                datBusy.value = null
            }
        }
    }

    fun clearDat() {
        viewModelScope.launch { dao.clearDat(); dats.verify() }
    }

    fun deleteRoms(list: List<Rom>) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val deleted = list.filter {
                DocumentFile.fromSingleUri(ctx, Uri.parse(it.uri))?.delete() == true
            }
            dao.deleteByUris(deleted.map { it.uri })
            dao.deleteMemberships(deleted.map { it.uri })
        }
    }

    private val secrets by lazy { Secrets(app) }
    val ssCreds = MutableStateFlow(SsCreds())
    init { viewModelScope.launch(Dispatchers.IO) { ssCreds.value = secrets.load() } }
    val scrapeSource = MutableStateFlow(
        try { ScrapeSource.valueOf(prefs.getString("scrape_source", "AUTO") ?: "AUTO") } catch (e: Exception) { ScrapeSource.AUTO }
    )
    val ssTest = MutableStateFlow<SsTest?>(null)
    val ssTesting = MutableStateFlow(false)

    fun setScrapeSource(s: ScrapeSource) { scrapeSource.value = s; prefs.edit().putString("scrape_source", s.name).apply() }
    fun saveSs(c: SsCreds) {
        ssCreds.value = c
        ssTest.value = null
        viewModelScope.launch(Dispatchers.IO) { secrets.save(c) }
    }
    fun testSs(c: SsCreds) {
        viewModelScope.launch {
            ssTesting.value = true
            ssTest.value = withContext(Dispatchers.IO) { ScreenScraperClient(c).testLogin() }
            ssTesting.value = false
        }
    }

    // ---- appearance ----
    val appStyle = MutableStateFlow(
        try { AppStyle.valueOf(prefs.getString("app_style", "CLASSIC") ?: "CLASSIC") } catch (e: Exception) { AppStyle.CLASSIC }
    )
    fun setAppStyle(s: AppStyle) { appStyle.value = s; prefs.edit().putString("app_style", s.name).apply() }
    val iconSize = MutableStateFlow(
        try { IconSize.valueOf(prefs.getString("icon_size", "MEDIUM") ?: "MEDIUM") } catch (e: Exception) { IconSize.MEDIUM }
    )
    val coverFill = MutableStateFlow(prefs.getBoolean("cover_fill", false))
    fun setIconSize(s: IconSize) { iconSize.value = s; prefs.edit().putString("icon_size", s.name).apply() }
    fun setCoverFill(fill: Boolean) { coverFill.value = fill; prefs.edit().putBoolean("cover_fill", fill).apply() }

    // ---- save backup (BackupManager) ----
    private val backupMgr = BackupManager(app)
    private var backupJob: Job? = null

    private fun loadSources(): List<SaveSource> = try {
        val a = JSONArray(prefs.getString("backup_sources", "[]") ?: "[]")
        (0 until a.length()).map { val o = a.getJSONObject(it); SaveSource(o.getString("label"), o.getString("uri")) }
    } catch (e: Exception) { emptyList() }

    private fun persistSources(l: List<SaveSource>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("label", it.label).put("uri", it.uri)) }
        prefs.edit().putString("backup_sources", a.toString()).apply()
    }

    val saveSources = MutableStateFlow(loadSources())
    val backupDest = MutableStateFlow(prefs.getString("backup_dest", null))
    val backupKeep = MutableStateFlow(prefs.getInt("backup_keep", 10))
    val backupList = MutableStateFlow<List<BackupInfo>>(emptyList())
    val backupProgress = MutableStateFlow(BackupProgress())
    val opResult = MutableStateFlow<OpResult?>(null)
    val restorePlan = MutableStateFlow<RestorePlan?>(null)

    private fun takePermission(uri: Uri) {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    fun addSource(uri: Uri, label: String) {
        takePermission(uri)
        if (saveSources.value.any { it.uri == uri.toString() }) return
        // the label is the first path segment inside the zip, so it must be unique and slash-free
        val clean = label.trim().replace('/', '_').replace('\\', '_').ifBlank { "saves" }
        var unique = clean
        var n = 2
        while (saveSources.value.any { it.label == unique }) { unique = "${clean}_$n"; n++ }
        val l = saveSources.value + SaveSource(unique, uri.toString())
        saveSources.value = l
        persistSources(l)
    }

    fun removeSource(s: SaveSource) {
        val l = saveSources.value.filter { it.uri != s.uri }
        saveSources.value = l
        persistSources(l)
    }

    fun setBackupDest(uri: Uri) {
        takePermission(uri)
        prefs.edit().putString("backup_dest", uri.toString()).apply()
        backupDest.value = uri.toString()
        refreshBackups()
    }

    fun setBackupKeep(n: Int) { backupKeep.value = n; prefs.edit().putInt("backup_keep", n).apply() }

    fun refreshBackups() {
        viewModelScope.launch {
            backupList.value = try { backupMgr.list(backupDest.value) } catch (e: Exception) { emptyList() }
        }
    }

    private fun launchBackupOp(block: suspend () -> OpResult) {
        if (backupProgress.value.running) return
        opResult.value = null
        backupProgress.value = BackupProgress("ANALYZE", running = true)
        backupJob = viewModelScope.launch {
            try {
                opResult.value = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                opResult.value = OpResult("BACKUP", "ERROR")
            } finally {
                backupProgress.value = BackupProgress()
                refreshBackups()
            }
        }
    }

    fun runBackup() = launchBackupOp {
        backupMgr.backup(saveSources.value, backupDest.value, backupKeep.value, "saves") { p -> if (!p.running || backupThrottle.ok()) backupProgress.value = p }
    }

    fun cancelBackupOp() { backupJob?.cancel() }

    fun analyzeBackup(b: BackupInfo) {
        if (backupProgress.value.running) return
        opResult.value = null
        viewModelScope.launch {
            backupProgress.value = BackupProgress("ANALYZE", running = true)
            val plan = try { backupMgr.analyze(b, saveSources.value) } catch (e: Exception) { null }
            backupProgress.value = BackupProgress()
            if (plan == null) opResult.value = OpResult("RESTORE", "BAD_BACKUP") else restorePlan.value = plan
        }
    }

    fun dismissPlan() { restorePlan.value = null }

    fun restoreBackup(b: BackupInfo, mode: RestoreMode) {
        restorePlan.value = null
        launchBackupOp {
            // safety copy of the current saves first; never prune the backup being restored
            val safety = backupMgr.backup(
                saveSources.value, backupDest.value, backupKeep.value, "prerestore", protect = b.name
            ) { p -> if (!p.running || backupThrottle.ok()) backupProgress.value = p }
            if (safety.code != "OK") return@launchBackupOp OpResult("RESTORE", "SAFETY_FAILED")
            backupMgr.restore(b, saveSources.value, mode) { p -> if (!p.running || backupThrottle.ok()) backupProgress.value = p }
        }
    }

    fun deleteBackup(b: BackupInfo) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try { DocumentFile.fromSingleUri(getApplication<Application>(), Uri.parse(b.uri))?.delete() } catch (e: Exception) { }
            }
            refreshBackups()
        }
    }

    init { refreshBackups() }

    // ---- play history ----
    val sessions: StateFlow<List<PlaySession>> = dao.observeSessions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** system -> package of the app chosen to open its games (missing = ask every time) */
    val emulators = MutableStateFlow(loadEmulators())
    /** "NO_APP" when no app could open the game */
    val playMessage = MutableStateFlow<String?>(null)

    private fun loadEmulators(): Map<String, String> = try {
        val o = JSONObject(prefs.getString("emulators", "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }
    } catch (e: Exception) { emptyMap() }

    fun setEmulator(system: String, pkg: String?) {
        val m = emulators.value.toMutableMap()
        if (pkg == null) m.remove(system) else m[system] = pkg
        emulators.value = m
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("emulators", o.toString()).apply()
    }

    fun dismissPlayMessage() { playMessage.value = null }

    /** Opens the game in the emulator chosen for its system (or Android's chooser). The session is recorded when you come back. */
    fun play(ctx: Context, rom: Rom) {
        val pkg = emulators.value[rom.system]?.takeIf { Launcher.installed(ctx, it) }
        try {
            ctx.startActivity(Launcher.intentFor(rom, pkg))
            prefs.edit().putString("pending_uri", rom.uri).putLong("pending_at", System.currentTimeMillis()).apply()
        } catch (e: Exception) {
            playMessage.value = "NO_APP"
        }
    }

    /** Called every time the app comes back to the foreground: closes the session of the game that was opened. */
    fun onAppResumed() {
        val uri = prefs.getString("pending_uri", null) ?: return
        val at = prefs.getLong("pending_at", 0L)
        prefs.edit().remove("pending_uri").remove("pending_at").apply()
        val duration = (System.currentTimeMillis() - at).coerceAtMost(12L * 3600_000L)
        if (at <= 0L || duration < 10_000L) return // came back at once (chooser cancelled, launch failed)
        viewModelScope.launch {
            val r = dao.get(uri) ?: return@launch
            dao.insertSession(PlaySession(romUri = uri, romName = r.name, system = r.system, startedAt = at, durationMs = duration))
            dao.markPlayed(uri, at, duration)
        }
    }

    fun clearHistory() { viewModelScope.launch { dao.clearSessions(); dao.resetPlayStats() } }

    // ---- one folder per category ----
    val rootName = MutableStateFlow<String?>(null)
    val mediaDir = MutableStateFlow(prefs.getString("media_dir", null))
    val mediaDirName = MutableStateFlow<String?>(null)
    val datDir = MutableStateFlow(prefs.getString("dat_dir", null))
    val datDirName = MutableStateFlow<String?>(null)
    val onboardingSkipped = MutableStateFlow(prefs.getBoolean("onboarding_skipped", false))

    private fun labelOf(uri: String?): String? = try {
        uri?.let { DocumentFile.fromTreeUri(getApplication<Application>(), Uri.parse(it))?.name }
    } catch (e: Exception) { null }

    fun refreshFolderNames() {
        viewModelScope.launch(Dispatchers.IO) {
            rootName.value = labelOf(rootUri.value)
            mediaDirName.value = labelOf(mediaDir.value)
            datDirName.value = labelOf(datDir.value)
        }
    }
    init { refreshFolderNames() }

    fun setMediaDir(uri: Uri) {
        takePermission(uri)
        prefs.edit().putString("media_dir", uri.toString()).apply()
        mediaDir.value = uri.toString()
        refreshFolderNames()
    }
    fun clearMediaDir() { prefs.edit().remove("media_dir").apply(); mediaDir.value = null; mediaDirName.value = null }

    fun setDatDir(uri: Uri) {
        takePermission(uri)
        prefs.edit().putString("dat_dir", uri.toString()).apply()
        datDir.value = uri.toString()
        refreshFolderNames()
    }
    fun clearDatDir() { prefs.edit().remove("dat_dir").apply(); datDir.value = null; datDirName.value = null }

    fun skipOnboarding() { onboardingSkipped.value = true; prefs.edit().putBoolean("onboarding_skipped", true).apply() }

    // ---- DATs: remove one / import every DAT of the DAT folder ----
    fun removeDat(dat: String) { viewModelScope.launch { dao.deleteDat(dat); dats.verify() } }

    fun importDatFolder() {
        val dir = datDir.value ?: return
        if (datBusy.value != null) return
        viewModelScope.launch {
            try {
                datError.value = null
                datBusy.value = 0
                val files = withContext(Dispatchers.IO) {
                    DocumentFile.fromTreeUri(getApplication<Application>(), Uri.parse(dir))?.listFiles()
                        ?.filter { f -> val n = f.name?.lowercase() ?: ""; f.isFile && (n.endsWith(".dat") || n.endsWith(".xml")) }
                        ?: emptyList()
                }
                var total = 0
                for (f in files) total += dats.import(f.uri) { datBusy.value = it }
                if (total == 0) datError.value = "EMPTY"
                datBusy.value = -1
                dats.verify()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                datError.value = e.message ?: e.javaClass.simpleName
            } finally {
                datBusy.value = null
            }
        }
    }

    // ---- generate a new gamelist.xml ----
    private val gamelistGen = GamelistGenerator(app)
    val gamelistProgress = MutableStateFlow<GamelistProgress?>(null)
    val gamelistResult = MutableStateFlow<GamelistResult?>(null)

    fun generateGamelists() {
        if (gamelistProgress.value?.running == true) return
        gamelistResult.value = null
        gamelistProgress.value = GamelistProgress(0, 0, "", true)
        viewModelScope.launch {
            try {
                gamelistResult.value = gamelistGen.run(dao.all()) { p -> gamelistProgress.value = p }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                gamelistResult.value = GamelistResult(0, 0, 1)
            } finally {
                gamelistProgress.value = null
            }
        }
    }

    // ---- ZIP / 7z: extract and compress ROMs ----
    val archiveProgress = MutableStateFlow<ArchiveProgress?>(null)
    val archiveResult = MutableStateFlow<ArchiveResult?>(null)
    private var archiveJob: Job? = null
    fun cancelArchives() { archiveJob?.cancel() }

    fun runArchives(extract: List<Rom>, compress: List<Rom>, deleteArchive: Boolean, deleteOriginal: Boolean) {
        if (archiveProgress.value?.running == true) return
        archiveResult.value = null
        val total = extract.size + compress.size
        archiveProgress.value = ArchiveProgress(0, total, "", true)
        val t = Throttle(100)
        archiveJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            var done = 0; var ex = 0; var co = 0; var failed = 0; var saved = 0L
            fun step(label: String) { done++; if (t.ok()) archiveProgress.value = ArchiveProgress(done, total, label, true) }
            try {
                for (r in extract) {
                    ensureActive()
                    val parent = r.parentUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) }
                    val res = if (parent == null) null else try {
                        Archives.extract(ctx, Uri.parse(r.uri), r.name, parent, true) { !isActive }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    if (res == null || res.files.isEmpty()) {
                        failed++
                    } else {
                        ex++
                        if (res.files.size == 1) {
                            // one game inside: keep favorite, rating, cover... (a zip keeps the same hash)
                            val f = res.files[0]
                            val sameHash = r.name.lowercase().endsWith(".zip")
                            dao.upsert(
                                r.copy(
                                    uri = f.uri.toString(), name = f.name ?: r.name, size = f.length(), lastModified = f.lastModified(),
                                    md5 = if (sameHash) r.md5 else null, crc32 = if (sameHash) r.crc32 else null
                                )
                            )
                            dao.moveMembership(r.uri, f.uri.toString())
                        }
                        if (deleteArchive) {
                            val ok = try { DocumentFile.fromSingleUri(ctx, Uri.parse(r.uri))?.delete() == true } catch (e: Exception) { false }
                            if (ok) { dao.deleteByUris(listOf(r.uri)); dao.deleteMemberships(listOf(r.uri)) }
                        }
                    }
                    step(r.name)
                }
                for (r in compress) {
                    ensureActive()
                    val parent = r.parentUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) }
                    val z = if (parent == null) null else try {
                        Archives.zipRom(ctx, parent, Uri.parse(r.uri), r.name, r.crc32) { !isActive }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    if (z == null) {
                        failed++
                    } else {
                        co++
                        val newRow = r.copy(uri = z.uri.toString(), name = z.name ?: r.name, size = z.length(), lastModified = z.lastModified())
                        dao.moveMembership(r.uri, z.uri.toString())
                        dao.upsert(newRow)
                        if (deleteOriginal) {
                            val ok = try { DocumentFile.fromSingleUri(ctx, Uri.parse(r.uri))?.delete() == true } catch (e: Exception) { false }
                            if (ok) {
                                dao.deleteByUris(listOf(r.uri)); dao.deleteMemberships(listOf(r.uri))
                                saved += (r.size - newRow.size).coerceAtLeast(0L)
                            }
                        }
                    }
                    step(r.name)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            } finally {
                archiveProgress.value = archiveProgress.value?.copy(running = false)
                archiveResult.value = ArchiveResult(ex, co, failed, saved)
                if (ex > 0 && rootUri.value != null) scan() // pick up files from multi-file archives
            }
        }
    }

    // ---- BIOS: import a compressed pack (.zip / .7z) into a new folder inside the BIOS folder ----
    val biosImportResult = MutableStateFlow<BiosImportResult?>(null)

    private fun displayName(uri: Uri): String? = try {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) { null }

    fun importBiosArchive(uri: Uri) {
        val dirStr = biosDir.value ?: return
        biosImportResult.value = null
        biosBusy.value = true
        biosProgress.value = BiosProgress(true, 0, 0, "")
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            try {
                val name = displayName(uri) ?: "bios.zip"
                val bios = DocumentFile.fromTreeUri(ctx, Uri.parse(dirStr)) ?: throw IllegalStateException("no folder")
                if (!Archives.isArchive(name)) throw IllegalArgumentException("format")
                val base = name.substringBeforeLast('.')
                var folder = base
                var n = 2
                while (bios.findFile(folder) != null) { folder = "${base}_$n"; n++ }
                val dest = bios.createDirectory(folder) ?: throw IllegalStateException("cannot create folder")
                val res = Archives.extract(ctx, uri, name, dest, false) { !isActive }
                biosImportResult.value = BiosImportResult(res.files.size, folder, res.files.isNotEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                biosImportResult.value = BiosImportResult(0, "", false)
            } finally {
                biosBusy.value = false
                biosProgress.value = null
            }
            scanBios()
        }
    }

    // ---- automatic scan / backup ----
    val autoScan = MutableStateFlow(prefs.getBoolean("auto_scan", true))
    val autoBackup = MutableStateFlow(prefs.getString("auto_backup", "OFF") ?: "OFF")
    /** time of the last automatic backup and its result code ("OK" or an error) */
    val autoBackupInfo = MutableStateFlow<Pair<Long, String>?>(null)
    private var started = false

    private fun readAutoBackupInfo() {
        val at = prefs.getLong("auto_backup_at", 0L)
        autoBackupInfo.value = if (at > 0L) at to (prefs.getString("auto_backup_code", "OK") ?: "OK") else null
    }

    fun setAutoScan(on: Boolean) { autoScan.value = on; prefs.edit().putBoolean("auto_scan", on).apply() }

    fun setAutoBackup(mode: String) {
        autoBackup.value = mode
        prefs.edit().putString("auto_backup", mode).apply()
        AutoBackup.schedule(getApplication<Application>(), mode)
    }

    /** Called once per app start: optional scan, and refreshes the info about the last automatic backup. */
    fun onAppStart() {
        if (started) return
        started = true
        readAutoBackupInfo()
        if (autoScan.value && rootUri.value != null) scan()
    }

    // ---- import existing media (e.g. scraped on an R36S) ----
    private val mediaImporter = MediaImporter(app, dao)
    val importProgress = MutableStateFlow<ImportProgress?>(null)
    val importResult = MutableStateFlow<ImportResult?>(null)
    private var importJob: Job? = null

    /** [source] = folder to read; null = the ROMs folder. Nothing is copied or changed: covers just point to the files. */
    fun importMedia(source: Uri?) {
        if (importProgress.value?.running == true) return
        val src = source?.toString() ?: mediaDir.value ?: rootUri.value ?: return
        if (source != null) takePermission(source)
        importResult.value = null
        importProgress.value = ImportProgress(0, 0, 0, true)
        val t = Throttle(100)
        importJob = viewModelScope.launch {
            try {
                importResult.value = mediaImporter.run(dao.all(), src) { p -> if (!p.running || t.ok()) importProgress.value = p }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                importResult.value = ImportResult(0, 0, 0)
            } finally {
                importProgress.value = null
            }
        }
    }
    fun stopImport() { importJob?.cancel() }

    // ---- genre / year (libretro-database) ----
    private val metaFetcher = MetaFetcher(app, dao)
    val metaProgress = MutableStateFlow<MetaProgress?>(null)
    private var metaJob: Job? = null

    fun fetchMeta() {
        if (metaProgress.value?.running == true) return
        metaProgress.value = MetaProgress(running = true)
        metaJob = viewModelScope.launch {
            try {
                metaFetcher.run(dao.all()) { metaProgress.value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                metaProgress.value = MetaProgress(failed = 1)
            } finally {
                metaProgress.value = metaProgress.value?.copy(running = false)
            }
        }
    }
    fun stopMeta() { metaJob?.cancel() }

    // ---- BIOS check ----
    val biosProgress = MutableStateFlow<BiosProgress?>(null)
    private val biosScanner = BiosScanner(app)
    private var biosJob: Job? = null
    val biosDir = MutableStateFlow(prefs.getString("bios_dir", null))
    val biosDirName = MutableStateFlow<String?>(null)
    val biosFound = MutableStateFlow<List<BiosFound>?>(null)
    val biosBusy = MutableStateFlow(false)

    private fun refreshBiosName() {
        viewModelScope.launch(Dispatchers.IO) {
            biosDirName.value = try {
                biosDir.value?.let { DocumentFile.fromTreeUri(getApplication<Application>(), Uri.parse(it))?.name }
            } catch (e: Exception) { null }
        }
    }
    init { refreshBiosName() }

    fun setBiosDir(uri: Uri) {
        takePermission(uri)
        prefs.edit().putString("bios_dir", uri.toString()).apply()
        biosDir.value = uri.toString()
        biosFound.value = null
        refreshBiosName()
        scanBios()
    }

    fun scanBios() {
        val d = biosDir.value ?: return
        biosJob?.cancel()
        // visible feedback right away (before the first file is read)
        biosBusy.value = true
        biosProgress.value = BiosProgress(true, 0, 0, "")
        val t = Throttle(100)
        biosJob = viewModelScope.launch {
            try {
                biosFound.value = biosScanner.scan(d) { p -> if (t.ok()) biosProgress.value = p }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                biosFound.value = emptyList()
            } finally {
                biosBusy.value = false
                biosProgress.value = null
            }
        }
    }

    /** Renames files whose checksum matches a known BIOS but whose name is different. */
    fun fixBiosNames(items: List<BiosItem>) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val taken = biosFound.value?.map { it.name.lowercase() }?.toSet() ?: emptySet()
            for (item in items) {
                val uri = item.foundUri ?: continue
                if (item.spec.file.lowercase() in taken) continue // never overwrite another file
                try { DocumentsContract.renameDocument(ctx.contentResolver, Uri.parse(uri), item.spec.file) } catch (e: Exception) { }
            }
            scanBios()
        }
    }

    // ---- ScreenScraper options ----
    val ssRegion = MutableStateFlow(
        try { SsRegion.valueOf(prefs.getString("ss_region", "AUTO") ?: "AUTO") } catch (e: Exception) { SsRegion.AUTO }
    )
    val ssCover = MutableStateFlow(
        try { CoverStyle.valueOf(prefs.getString("ss_cover", "BOX_2D") ?: "BOX_2D") } catch (e: Exception) { CoverStyle.BOX_2D }
    )
    fun setSsRegion(r: SsRegion) { ssRegion.value = r; prefs.edit().putString("ss_region", r.name).apply() }
    fun setSsCover(c: CoverStyle) { ssCover.value = c; prefs.edit().putString("ss_cover", c.name).apply() }

    val scrapeProgress = MutableStateFlow<ScrapeProgress?>(null)

    // media types chosen on the scraper screen (remembered)
    val scrapeBox = MutableStateFlow(prefs.getBoolean("scrape_box", true))
    val scrapeSnap = MutableStateFlow(prefs.getBoolean("scrape_snap", false))
    val scrapeVideo = MutableStateFlow(prefs.getBoolean("scrape_video", false))
    fun setScrapeMedia(box: Boolean, snap: Boolean, video: Boolean) {
        scrapeBox.value = box; scrapeSnap.value = snap; scrapeVideo.value = video
        prefs.edit().putBoolean("scrape_box", box).putBoolean("scrape_snap", snap).putBoolean("scrape_video", video).apply()
    }

    fun startScrape() {
        scrapeJob?.cancel()
        // videos only come from ScreenScraper
        val video = scrapeVideo.value && ssCreds.value.complete && scrapeSource.value != ScrapeSource.LIBRETRO
        scrapeJob = viewModelScope.launch {
            try {
                val opts = ScrapeOptions(
                    scrapeBox.value, scrapeSnap.value, video, scrapeSource.value, ssCreds.value, ssRegion.value, ssCover.value, mediaDir.value
                )
                scraper.run(dao.all(), opts) { p -> if (!p.running || scrapeThrottle.ok()) scrapeProgress.value = p }
            } finally {
                scrapeProgress.value = scrapeProgress.value?.copy(running = false)
            }
        }
    }
    fun stopScrape() { scrapeJob?.cancel() }

    fun setGrid(grid: Boolean) { layoutGrid.value = grid; prefs.edit().putBoolean("grid", grid).apply() }
    fun setSort(mode: SortMode) { sort.value = mode; prefs.edit().putString("sort", mode.name).apply() }

    fun setRating(uri: String, rating: Int?) { viewModelScope.launch { dao.setRating(uri, rating) } }

    fun toggleFavorite(rom: Rom) { viewModelScope.launch { dao.setFavorite(rom.uri, !rom.favorite) } }

    fun createCollection(name: String, addRom: Rom?) {
        viewModelScope.launch {
            val id = dao.insertCollection(RomCollection(name = name))
            if (addRom != null) dao.addToCollection(CollectionRom(id, addRom.uri))
        }
    }
    fun renameCollection(id: Long, name: String) { viewModelScope.launch { dao.renameCollection(id, name) } }
    fun deleteCollection(id: Long) { viewModelScope.launch { dao.clearCollection(id); dao.deleteCollection(id) } }
    fun setMembership(collectionId: Long, uri: String, member: Boolean) {
        viewModelScope.launch {
            if (member) dao.addToCollection(CollectionRom(collectionId, uri)) else dao.removeFromCollection(collectionId, uri)
        }
    }

    private suspend fun renameOne(r: Rom): Rom? {
        val ctx = getApplication<Application>()
        val target = suggestedName(r)
        // never rename onto an existing file (the system would silently append "(1)", "(2)"...)
        val parent = r.parentUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it)) }
        if (parent?.findFile(target) != null) return null
        val newUri = try {
            DocumentsContract.renameDocument(ctx.contentResolver, Uri.parse(r.uri), target)
        } catch (e: Exception) { null } ?: return null
        val actual = DocumentFile.fromSingleUri(ctx, newUri)?.name ?: target
        val same = actual.substringBeforeLast('.').equals((r.datName ?: "").substringBeforeLast('.'), true)
        val updated = r.copy(uri = newUri.toString(), name = actual, datStatus = if (same) "OK" else "RENAME")
        dao.moveMembership(r.uri, newUri.toString())
        dao.deleteByUris(listOf(r.uri))
        dao.upsert(updated)
        return updated
    }

    private suspend fun moveOne(r: Rom, t: MoveTarget): Rom? {
        val ctx = getApplication<Application>()
        val src = r.parentUri ?: return null
        val dstDir = DocumentFile.fromTreeUri(ctx, Uri.parse(t.parentUri)) ?: return null
        if (dstDir.findFile(r.name) != null) return null // never overwrite
        val newUri = try {
            DocumentsContract.moveDocument(ctx.contentResolver, Uri.parse(r.uri), Uri.parse(src), Uri.parse(t.parentUri))
        } catch (e: Exception) { null } ?: return null
        val moved = r.copy(uri = newUri.toString(), parentUri = t.parentUri, system = t.system)
        dao.moveMembership(r.uri, newUri.toString())
        dao.deleteByUris(listOf(r.uri))
        dao.upsert(moved)
        return moved
    }

    private suspend fun organizeOne(r: Rom, op: OrganizeOp): Rom? {
        val ctx = getApplication<Application>()
        val src = r.parentUri ?: return null
        val base = DocumentFile.fromTreeUri(ctx, Uri.parse(op.baseUri)) ?: return null
        val sub = base.findFile(op.sub)?.takeIf { it.isDirectory } ?: base.createDirectory(op.sub) ?: return null
        if (sub.findFile(r.name) != null) return null // never overwrite
        val newUri = try {
            DocumentsContract.moveDocument(ctx.contentResolver, Uri.parse(r.uri), Uri.parse(src), sub.uri)
        } catch (e: Exception) { null } ?: return null
        val moved = r.copy(uri = newUri.toString(), parentUri = sub.uri.toString())
        dao.moveMembership(r.uri, newUri.toString())
        dao.deleteByUris(listOf(r.uri))
        dao.upsert(moved)
        return moved
    }

    fun renameRoms(list: List<Rom>) {
        viewModelScope.launch(Dispatchers.IO) { for (r in list) renameOne(r) }
    }

    // ---- ROM Doctor ----
    val doctorProgress = MutableStateFlow<DoctorProgress?>(null)
    val doctorResult = MutableStateFlow<DoctorResult?>(null)
    private var doctorJob: Job? = null

    fun cancelDoctor() { doctorJob?.cancel() }

    fun runDoctor(plan: DoctorPlan, doInvalid: Boolean, doDup: Boolean, doMove: Boolean, doRename: Boolean, doOrganize: Boolean) {
        if (doctorProgress.value?.running == true) return
        doctorResult.value = null
        val del = (if (doInvalid) plan.invalid else emptyList()) + (if (doDup) plan.dupDelete else emptyList())
        val moves = if (doMove) plan.moves else emptyList()
        val renames = if (doRename) plan.renames else emptyList()
        val orgs = if (doOrganize) plan.organize else emptyList()
        val total = del.size + moves.size + renames.size + orgs.size
        doctorProgress.value = DoctorProgress(0, total, "", true)
        doctorJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            var done = 0; var deleted = 0; var moved = 0; var renamed = 0; var organized = 0; var failed = 0
            fun step(label: String) { done++; doctorProgress.value = DoctorProgress(done, total, label, true) }
            try {
                for (r in del) {
                    ensureActive()
                    val ok = try { DocumentFile.fromSingleUri(ctx, Uri.parse(r.uri))?.delete() == true } catch (e: Exception) { false }
                    if (ok) { dao.deleteByUris(listOf(r.uri)); dao.deleteMemberships(listOf(r.uri)); deleted++ } else failed++
                    step(r.name)
                }
                val latest = HashMap<String, Rom>()
                for ((r, t) in moves) {
                    ensureActive()
                    val m = moveOne(r, t)
                    if (m != null) { latest[r.uri] = m; moved++ } else failed++
                    step(r.name)
                }
                for (orig in renames) {
                    ensureActive()
                    val r = latest[orig.uri] ?: orig
                    val nr = renameOne(r)
                    if (nr != null) { latest[orig.uri] = nr; renamed++ } else failed++
                    step(orig.name)
                }
                for (op in orgs) {
                    ensureActive()
                    val r = latest[op.rom.uri] ?: op.rom
                    if (organizeOne(r, op) != null) organized++ else failed++
                    step(op.rom.name)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            } finally {
                doctorProgress.value = doctorProgress.value?.copy(running = false)
                doctorResult.value = DoctorResult(deleted, moved, renamed, organized, failed)
            }
        }
    }
}
