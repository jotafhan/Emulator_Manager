package com.retromanager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.scan.Launcher
import com.retromanager.scan.CoverStyle
import com.retromanager.scan.ScrapeSource
import com.retromanager.scan.SsCreds
import com.retromanager.scan.SsRegion

enum class SortMode(val labelRes: Int) {
    NAME(R.string.sort_name), DATE(R.string.sort_date), SYSTEM(R.string.sort_system),
    YEAR(R.string.sort_year), GENRE(R.string.sort_genre), RATING(R.string.sort_rating),
    PLAYED(R.string.sort_played), PLAYTIME(R.string.sort_playtime)
}

/** Cover/icon sizes in dp: grid cell minimum width, cover height in grid, thumbnail size in list. */
enum class IconSize(val labelRes: Int, val gridMin: Int, val coverHeight: Int, val listThumb: Int) {
    SMALL(R.string.size_small, 120, 100, 36),
    MEDIUM(R.string.size_medium, 160, 140, 48),
    LARGE(R.string.size_large, 220, 200, 72)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val grid by vm.layoutGrid.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val autoScan by vm.autoScan.collectAsStateWithLifecycle()
    val autoBackup by vm.autoBackup.collectAsStateWithLifecycle()
    val autoInfo by vm.autoBackupInfo.collectAsStateWithLifecycle()
    val rootName by vm.rootName.collectAsStateWithLifecycle()
    val mediaName by vm.mediaDirName.collectAsStateWithLifecycle()
    val datName by vm.datDirName.collectAsStateWithLifecycle()
    val biosName by vm.biosDirName.collectAsStateWithLifecycle()
    val rootPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.setRoot(uri) }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.setMediaDir(uri) }
    val datPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.setDatDir(uri) }
    val biosPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.setBiosDir(uri) }
    val appStyle by vm.appStyle.collectAsStateWithLifecycle()
    val iconSize by vm.iconSize.collectAsStateWithLifecycle()
    val coverFill by vm.coverFill.collectAsStateWithLifecycle()
    val source by vm.scrapeSource.collectAsStateWithLifecycle()
    val region by vm.ssRegion.collectAsStateWithLifecycle()
    val coverStyle by vm.ssCover.collectAsStateWithLifecycle()
    val creds by vm.ssCreds.collectAsStateWithLifecycle()
    val test by vm.ssTest.collectAsStateWithLifecycle()
    val testing by vm.ssTesting.collectAsStateWithLifecycle()

    var user by remember(creds) { mutableStateOf(creds.user) }
    var pass by remember(creds) { mutableStateOf(creds.pass) }
    var devId by remember(creds) { mutableStateOf(creds.devId) }
    var devPass by remember(creds) { mutableStateOf(creds.devPass) }
    fun current() = SsCreds(user.trim(), pass, devId.trim(), devPass)

    val ctx = LocalContext.current
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppCard {
            Text(stringResource(R.string.folders_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.folders_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            FolderRow(stringResource(R.string.folder_roms), rootName ?: stringResource(R.string.dest_not_set), null) { rootPicker.launch(null) }
            FolderRow(
                stringResource(R.string.folder_media), mediaName ?: stringResource(R.string.folder_default_media),
                if (mediaName != null) ({ vm.clearMediaDir() }) else null
            ) { mediaPicker.launch(null) }
            FolderRow(
                stringResource(R.string.folder_dat), datName ?: stringResource(R.string.dest_not_set),
                if (datName != null) ({ vm.clearDatDir() }) else null
            ) { datPicker.launch(null) }
            FolderRow(stringResource(R.string.bios_folder), biosName ?: stringResource(R.string.dest_not_set), null) { biosPicker.launch(null) }
        }
        EmulatorsCard(vm)
        AppCard {
            Text(stringResource(R.string.style_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppStyle.values().forEach { s ->
                    FilterChip(appStyle == s, { vm.setAppStyle(s) }, { Text(stringResource(s.labelRes)) })
                }
            }
        }
        AppCard {
            Text(stringResource(R.string.library_layout), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!grid, { vm.setGrid(false) }, { Text(stringResource(R.string.layout_list)) })
                FilterChip(grid, { vm.setGrid(true) }, { Text(stringResource(R.string.layout_grid)) })
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.icon_size), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconSize.values().forEach { s ->
                    FilterChip(iconSize == s, { vm.setIconSize(s) }, { Text(stringResource(s.labelRes)) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.cover_display), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!coverFill, { vm.setCoverFill(false) }, { Text(stringResource(R.string.cover_fit)) })
                FilterChip(coverFill, { vm.setCoverFill(true) }, { Text(stringResource(R.string.cover_fill)) })
            }
        }
        AppCard {
            Text(stringResource(R.string.auto_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.auto_scan))
                    Text(stringResource(R.string.auto_scan_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = autoScan, onCheckedChange = { vm.setAutoScan(it) })
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.auto_backup_title))
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(autoBackup == "OFF", { vm.setAutoBackup("OFF") }, { Text(stringResource(R.string.auto_off)) })
                FilterChip(autoBackup == "DAILY", { vm.setAutoBackup("DAILY") }, { Text(stringResource(R.string.auto_daily)) })
                FilterChip(autoBackup == "WEEKLY", { vm.setAutoBackup("WEEKLY") }, { Text(stringResource(R.string.auto_weekly)) })
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.auto_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (autoBackup != "OFF") {
                Spacer(Modifier.height(4.dp))
                val info = autoInfo
                val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
                Text(
                    when {
                        info == null -> stringResource(R.string.auto_never)
                        info.second == "OK" -> stringResource(R.string.auto_last_ok, fmt.format(java.util.Date(info.first)))
                        else -> stringResource(R.string.auto_last_fail, info.second)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (info != null && info.second != "OK") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
        AppCard {
            Text(stringResource(R.string.default_sort), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SortMode.values().forEach { m ->
                    FilterChip(sort == m, { vm.setSort(m) }, { Text(stringResource(m.labelRes)) })
                }
            }
        }
        AppCard {
            Text(stringResource(R.string.scraper_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.scraper_source), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScrapeSource.values().forEach { s ->
                    FilterChip(source == s, { vm.setScrapeSource(s) }, { Text(stringResource(s.labelRes)) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.ss_region), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SsRegion.values().forEach { r ->
                    FilterChip(region == r, { vm.setSsRegion(r) }, { Text(stringResource(r.labelRes)) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.ss_cover_style), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CoverStyle.values().forEach { c ->
                    FilterChip(coverStyle == c, { vm.setSsCover(c) }, { Text(stringResource(c.labelRes)) })
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.ss_account), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.ss_help), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(user, { user = it }, singleLine = true, label = { Text(stringResource(R.string.ss_user)) },
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(pass, { pass = it }, singleLine = true, label = { Text(stringResource(R.string.ss_pass)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(devId, { devId = it }, singleLine = true, label = { Text(stringResource(R.string.ss_dev_id)) },
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(devPass, { devPass = it }, singleLine = true, label = { Text(stringResource(R.string.ss_dev_pass)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveSs(current()) }) { Text(stringResource(R.string.save)) }
                OutlinedButton(onClick = { vm.testSs(current()) }, enabled = !testing && current().complete) {
                    Text(stringResource(if (testing) R.string.ss_testing else R.string.ss_test))
                }
            }
            test?.let { t ->
                Spacer(Modifier.height(8.dp))
                val ok = t.code == "OK"
                Text(
                    when (t.code) {
                        "OK" -> stringResource(R.string.ss_test_ok, t.a, t.b)
                        "AUTH" -> stringResource(R.string.ss_test_auth)
                        "NET" -> stringResource(R.string.ss_test_net)
                        else -> stringResource(R.string.ss_test_other)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
        }
        AppCard {
            Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.app_name))
            Text(stringResource(R.string.version, version), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FolderRow(label: String, value: String, onClear: (() -> Unit)?, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClear != null) TextButton(onClick = onClear) { Text(stringResource(R.string.folder_clear)) }
        OutlinedButton(onClick = onChange) { Text(stringResource(R.string.folder_change)) }
    }
}

/** Which app opens the games of each system (used by "Play"). */
@Composable
private fun EmulatorsCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val stats by vm.stats.collectAsStateWithLifecycle()
    val chosen by vm.emulators.collectAsStateWithLifecycle()
    val roms by vm.roms.collectAsStateWithLifecycle()
    var pickFor by remember { mutableStateOf<String?>(null) }

    AppCard {
        Text(stringResource(R.string.emu_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.emu_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        stats.sortedBy { it.system }.forEach { s ->
            val pkg = chosen[s.system]
            val label = pkg?.let { Launcher.label(ctx, it) } ?: stringResource(R.string.emu_ask)
            FolderRow(s.system, label, if (pkg != null) ({ vm.setEmulator(s.system, null) }) else null) { pickFor = s.system }
        }
    }
    pickFor?.let { sys ->
        val sample = roms.firstOrNull { it.system == sys }
        val options = remember(sys) { if (sample == null) emptyList() else Launcher.resolve(ctx, sample) }
        AlertDialog(
            onDismissRequest = { pickFor = null },
            title = { Text(stringResource(R.string.emu_pick_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (options.isEmpty()) Text(stringResource(R.string.emu_none))
                    options.forEach { o ->
                        TextButton(onClick = { vm.setEmulator(sys, o.pkg); pickFor = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(o.label, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.setEmulator(sys, null); pickFor = null }) { Text(stringResource(R.string.emu_ask)) } },
            dismissButton = { TextButton(onClick = { pickFor = null }) { Text(stringResource(R.string.close)) } }
        )
    }
}
