package com.retromanager.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.retromanager.R
import com.retromanager.data.Rom
import com.retromanager.scan.Archives
import com.retromanager.scan.BiosStatus
import com.retromanager.scan.evaluateBios
import com.retromanager.data.SystemStat
import com.retromanager.scan.Phase

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble(); var i = -1
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return "%.1f %s".format(v, units[i])
}

@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalStyle.current
    Card(
        modifier.fillMaxWidth(),
        shape = s.cardShape,
        colors = CardDefaults.cardColors(containerColor = s.card),
        elevation = CardDefaults.cardElevation(defaultElevation = s.cardElevation),
        border = s.cardBorder?.let { androidx.compose.foundation.BorderStroke(1.dp, it) }
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
private fun AppNav(selected: Int, onSelect: (Int) -> Unit, container: Color, insets: WindowInsets) {
    NavigationBar(containerColor = container, windowInsets = insets) {
        NavigationBarItem(selected == 0, { onSelect(0) }, { Icon(Icons.Default.Home, null) }, label = { Text(stringResource(R.string.tab_home)) })
        NavigationBarItem(selected == 1, { onSelect(1) }, { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text(stringResource(R.string.tab_library)) })
        NavigationBarItem(selected == 2, { onSelect(2) }, { Icon(Icons.Default.Warning, null) }, label = { Text(stringResource(R.string.tab_duplicates)) })
        NavigationBarItem(selected == 3, { onSelect(3) }, { Icon(Icons.Default.Info, null) }, label = { Text(stringResource(R.string.tab_stats)) })
    }
}

enum class Overlay { INTEGRITY, SETTINGS, SCRAPER, SAVES, DOCTOR, BIOS, ARCHIVES }

/**
 * Only what the shell needs is collected here (style, tab, overlay). Each screen collects its own data, so a progress
 * tick during a scan no longer recomposes the whole app (that was making the library list stutter).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RetroApp(vm: MainViewModel = viewModel()) {
    val style by vm.appStyle.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.onAppStart() }
    // when the user comes back from an emulator, close the play session
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) vm.onAppResumed() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    RetroTheme(style) {
        // first run: ask for the ROMs folder (it can be changed later in Settings)
        val root by vm.rootUri.collectAsStateWithLifecycle()
        val skipped by vm.onboardingSkipped.collectAsStateWithLifecycle()
        if (root == null && !skipped) {
            OnboardingScreen(vm)
            return@RetroTheme
        }
        val playMsg by vm.playMessage.collectAsStateWithLifecycle()
        if (playMsg != null) {
            AlertDialog(
                onDismissRequest = vm::dismissPlayMessage,
                title = { Text(stringResource(R.string.play_error_title)) },
                text = { Text(stringResource(R.string.play_error)) },
                confirmButton = { TextButton(onClick = vm::dismissPlayMessage) { Text(stringResource(R.string.close)) } }
            )
        }
        var tab by remember { mutableIntStateOf(0) }
        var overlay by remember { mutableStateOf<Overlay?>(null) }
        BackHandler(overlay != null) { overlay = null }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                val st = LocalStyle.current
                // compact bar: 44dp instead of the 64dp Material default
                Surface(color = st.topBar, contentColor = st.onTopBar) {
                    Row(
                        Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets).height(44.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (overlay != null) {
                            IconButton(onClick = { overlay = null }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back),
                                    modifier = Modifier.size(22.dp))
                            }
                        } else {
                            Spacer(Modifier.width(16.dp))
                        }
                        Text(
                            stringResource(
                                when (overlay) {
                                    Overlay.INTEGRITY -> R.string.integrity_title
                                    Overlay.SETTINGS -> R.string.settings
                                    Overlay.SCRAPER -> R.string.scraper_title
                                    Overlay.SAVES -> R.string.saves_title
                                    Overlay.DOCTOR -> R.string.doctor_title
                                    Overlay.BIOS -> R.string.bios_title
                                    Overlay.ARCHIVES -> R.string.arch_title
                                    null -> R.string.app_name
                                }
                            ),
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { overlay = Overlay.SETTINGS }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings),
                                modifier = Modifier.size(22.dp))
                        }
                    }
                }
            },
            bottomBar = {
                val st = LocalStyle.current
                val selected = if (overlay == null) tab else -1
                val select: (Int) -> Unit = { overlay = null; tab = it }
                if (st.navFloating) {
                    Surface(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(28.dp), color = st.navBar, shadowElevation = 8.dp
                    ) { AppNav(selected, select, Color.Transparent, WindowInsets(0.dp)) }
                } else {
                    AppNav(selected, select, st.navBar, NavigationBarDefaults.windowInsets)
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (overlay) {
                    Overlay.INTEGRITY -> IntegrityRoute(vm)
                    Overlay.SETTINGS -> SettingsScreen(vm)
                    Overlay.SAVES -> BackupScreen(vm)
                    Overlay.SCRAPER -> ScraperScreen(vm)
                    Overlay.DOCTOR -> DoctorScreen(vm)
                    Overlay.BIOS -> BiosScreen(vm)
                    Overlay.ARCHIVES -> ArchivesScreen(vm)
                    null -> when (tab) {
                        0 -> HomeRoute(vm) { overlay = it }
                        1 -> LibraryScreen(vm) { tab = 2 }
                        2 -> DuplicatesRoute(vm)
                        else -> StatsRoute(vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegrityRoute(vm: MainViewModel) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val datCount by vm.datCount.collectAsStateWithLifecycle()
    val datBusy by vm.datBusy.collectAsStateWithLifecycle()
    val datError by vm.datError.collectAsStateWithLifecycle()
    val datPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importDat(uri)
    }
    val datList by vm.datList.collectAsStateWithLifecycle()
    val datDir by vm.datDir.collectAsStateWithLifecycle()
    IntegrityScreen(
        roms, datCount, datBusy, datError,
        datList, datDir != null, vm::importDatFolder, vm::removeDat,
        onImport = { datPicker.launch(arrayOf("*/*")) },
        onClear = vm::clearDat, onRename = vm::renameRoms, onDelete = vm::deleteRoms
    )
}

@Composable
private fun DuplicatesRoute(vm: MainViewModel) {
    val dupes by vm.duplicates.collectAsStateWithLifecycle()
    DuplicatesScreen(dupes, vm::deleteRoms)
}

@Composable
private fun StatsRoute(vm: MainViewModel) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    StatsScreen(stats)
}

@Composable
private fun HomeRoute(vm: MainViewModel, onOpen: (Overlay) -> Unit) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val dupes by vm.duplicates.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val root by vm.rootUri.collectAsStateWithLifecycle()
    val saveSources by vm.saveSources.collectAsStateWithLifecycle()
    val backups by vm.backupList.collectAsStateWithLifecycle()
    val doctorCount = remember(roms) { buildDoctorPlan(roms).total }
    val archCounts = remember(roms) { roms.count { Archives.isArchive(it.name) } to roms.count { Archives.isCompressible(it.name) } }
    val biosDir by vm.biosDir.collectAsStateWithLifecycle()
    val biosFound by vm.biosFound.collectAsStateWithLifecycle()
    // -1 = folder not chosen, -2 = not checked yet, otherwise the number of required files missing
    val bios = remember(biosDir, biosFound, stats) {
        val f = biosFound
        when {
            biosDir == null -> -1
            f == null -> -2
            else -> evaluateBios(f, stats.map { it.system }.toSet()).count { it.status == BiosStatus.MISSING }
        }
    }
    HomeScreen(
        roms, stats, dupes.groupBy { it.md5 }.size, progress, root != null,
        saveSources.size, backups.firstOrNull()?.modified, doctorCount, bios,
        archCounts.first, archCounts.second, vm::scan, onOpen
    )
}

@Composable
private fun StatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HomeTile(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    StyledCard(modifier, onClick) {
        Column(Modifier.padding(14.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Compact home: one stats strip, the scanner, and shortcut tiles (all previous features are still reachable). */
@Composable
fun HomeScreen(
    roms: List<Rom>, stats: List<SystemStat>, dupGroups: Int, progress: com.retromanager.scan.Progress,
    hasRoot: Boolean, saveFolders: Int, lastBackup: Long?, doctorCount: Int, bios: Int, toExtract: Int, toCompress: Int,
    onScan: () -> Unit, onOpen: (Overlay) -> Unit
) {
    val busy = progress.phase == Phase.SCANNING || progress.phase == Phase.HASHING
    val covered = roms.count { it.coverUri != null }
    val verified = roms.count { it.datStatus == "OK" }
    val outside = roms.count { it.datStatus == "UNKNOWN" }
    val last = lastBackup?.let {
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            .format(java.util.Date(it))
    } ?: stringResource(R.string.saves_never)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatCell("${roms.size}", stringResource(R.string.stat_games))
                    StatCell(formatSize(stats.sumOf { it.totalSize }), stringResource(R.string.stat_size))
                    StatCell("${stats.size}", stringResource(R.string.systems))
                    StatCell("$dupGroups", stringResource(R.string.duplicates_found))
                }
            }
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.scanner_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            when (progress.phase) {
                                Phase.SCANNING -> stringResource(R.string.scanning, progress.done)
                                Phase.HASHING -> stringResource(R.string.hashing, progress.done, progress.total, progress.current)
                                Phase.DONE -> stringResource(R.string.scan_done)
                                Phase.IDLE -> if (hasRoot) stringResource(R.string.scan_idle) else stringResource(R.string.no_roms)
                            },
                            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = onScan, enabled = hasRoot && !busy) { Text(stringResource(R.string.start_scan)) }
                }
                if (busy) {
                    Spacer(Modifier.height(10.dp))
                    if (progress.phase == Phase.HASHING && progress.total > 0) {
                        LinearProgressIndicator(progress = { progress.done.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeTile(Icons.Default.Star, stringResource(R.string.scraper_title),
                    stringResource(R.string.tile_scraper_sub, covered, roms.size),
                    { onOpen(Overlay.SCRAPER) }, Modifier.weight(1f).fillMaxHeight())
                HomeTile(Icons.Default.CheckCircle, stringResource(R.string.integrity_title),
                    stringResource(R.string.tile_integrity_sub, verified, outside),
                    { onOpen(Overlay.INTEGRITY) }, Modifier.weight(1f).fillMaxHeight())
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeTile(Icons.Default.Refresh, stringResource(R.string.saves_title),
                    if (saveFolders == 0) stringResource(R.string.tile_backup_none)
                    else stringResource(R.string.saves_summary, saveFolders, last),
                    { onOpen(Overlay.SAVES) }, Modifier.weight(1f).fillMaxHeight())
                HomeTile(Icons.Default.Build, stringResource(R.string.doctor_title),
                    if (doctorCount == 0) stringResource(R.string.tile_doctor_ok)
                    else stringResource(R.string.tile_doctor_sub, doctorCount),
                    { onOpen(Overlay.DOCTOR) }, Modifier.weight(1f).fillMaxHeight())
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeTile(Icons.Default.Lock, stringResource(R.string.bios_title),
                    when {
                        bios == -1 -> stringResource(R.string.tile_bios_setup)
                        bios == -2 -> stringResource(R.string.tile_bios_check)
                        bios == 0 -> stringResource(R.string.tile_doctor_ok)
                        else -> stringResource(R.string.tile_bios_sub, bios)
                    },
                    { onOpen(Overlay.BIOS) }, Modifier.weight(1f).fillMaxHeight())
                HomeTile(Icons.Default.Share, stringResource(R.string.arch_title),
                    stringResource(R.string.arch_sub, toExtract, toCompress),
                    { onOpen(Overlay.ARCHIVES) }, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun BigStat(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun ConfirmDelete(list: List<Rom>, onConfirm: () -> Unit, onDismiss: () -> Unit, warning: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.confirm_delete_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (warning != null) {
                    Text(warning, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                }
                Text(stringResource(R.string.confirm_delete_msg, list.size) + "\n\n" + list.joinToString("\n") { it.name })
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun DuplicatesScreen(dupes: List<Rom>, onDelete: (List<Rom>) -> Unit) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val groups = remember(dupes) { dupes.groupBy { it.md5 }.values.toList() }
    val wasted = groups.sumOf { g -> g.drop(1).sumOf { it.size } }
    val chosen = dupes.filter { it.uri in selected }
    val wipedGroups = groups.count { g -> g.all { it.uri in selected } }

    if (groups.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.no_dupes), Modifier.padding(24.dp)) }
    } else {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Column {
                        Text(stringResource(R.string.wasted_space, formatSize(wasted)), style = MaterialTheme.typography.titleMedium)
                        Row {
                            TextButton(onClick = { selected = groups.flatMap { g -> g.drop(1).map { it.uri } }.toSet() }) {
                                Text(stringResource(R.string.select_dupes))
                            }
                            TextButton(onClick = { selected = emptySet() }, enabled = selected.isNotEmpty()) {
                                Text(stringResource(R.string.clear_selection))
                            }
                        }
                    }
                }
                items(groups, key = { it.first().md5 ?: it.first().uri }) { group ->
                    AppCard {
                        group.forEach { rom ->
                            val on = rom.uri in selected
                            Row(
                                Modifier.fillMaxWidth().clickable { selected = if (on) selected - rom.uri else selected + rom.uri },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(on, { selected = if (it) selected + rom.uri else selected - rom.uri })
                                Column(Modifier.weight(1f)) {
                                    Text(rom.name, maxLines = 2)
                                    Text("${rom.system} • ${formatSize(rom.size)}", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { confirm = true },
                enabled = chosen.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) { Text(stringResource(R.string.delete_selected, chosen.size)) }
        }
    }

    if (confirm) {
        ConfirmDelete(
            chosen,
            { onDelete(chosen); selected = emptySet(); confirm = false },
            { confirm = false },
            warning = if (wipedGroups > 0) stringResource(R.string.warn_all_copies, wipedGroups) else null
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(stats: List<SystemStat>) {
    val chart = LocalStyle.current.chart
    val totalSize = stats.sumOf { it.totalSize }
    // Top 6 systems by size, the rest grouped as "Others".
    val top = stats.take(6)
    val othersSize = stats.drop(6).sumOf { it.totalSize }
    val others = stringResource(R.string.others)
    val slices = top.map { it.system to it.totalSize } + (if (othersSize > 0) listOf(others to othersSize) else emptyList())

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            AppCard {
                Text(stringResource(R.string.size_by_system), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stats.forEachIndexed { i, s ->
                        val c = chart[minOf(i, chart.lastIndex)]
                        Surface(color = c, shape = RoundedCornerShape(6.dp)) {
                            Text("${s.system}: ${formatSize(s.totalSize)}", color = Color(0xFF0B1620),
                                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
            }
        }
        if (totalSize > 0) item {
            AppCard {
                Canvas(Modifier.fillMaxWidth().height(200.dp)) {
                    val d = size.minDimension
                    var start = -90f
                    slices.forEachIndexed { i, (_, v) ->
                        val sweep = 360f * v / totalSize
                        drawArc(
                            chart[minOf(i, chart.lastIndex)], start, sweep, true,
                            topLeft = Offset((size.width - d) / 2, (size.height - d) / 2), size = Size(d, d)
                        )
                        start += sweep
                    }
                }
            }
        }
        item {
            Text("${stringResource(R.string.total_size)}: ${formatSize(totalSize)}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        items(stats, key = { it.system }) { s ->
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(s.system)
                    Text("${stringResource(R.string.roms_count, s.count)} • ${formatSize(s.totalSize)}", style = MaterialTheme.typography.bodySmall)
                }
                LinearProgressIndicator(
                    progress = { if (totalSize > 0) s.totalSize.toFloat() / totalSize else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }
        }
    }
}
