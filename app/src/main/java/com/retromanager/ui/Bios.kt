package com.retromanager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.scan.BiosItem
import com.retromanager.scan.BiosStatus
import com.retromanager.scan.evaluateBios

@Composable
private fun BiosRow(item: BiosItem) {
    val label: Int
    val color = when (item.status) {
        BiosStatus.OK, BiosStatus.RENAME -> MaterialTheme.colorScheme.primary
        BiosStatus.WRONG, BiosStatus.MISSING -> MaterialTheme.colorScheme.error
        BiosStatus.OPTIONAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    label = when (item.status) {
        BiosStatus.OK -> R.string.bios_ok
        BiosStatus.RENAME -> R.string.bios_rename
        BiosStatus.WRONG -> R.string.bios_wrong
        BiosStatus.MISSING -> R.string.bios_missing
        BiosStatus.OPTIONAL -> R.string.bios_optional
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(item.spec.file, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium)
            Text(stringResource(label), color = color, style = MaterialTheme.typography.labelMedium)
        }
        val detail = when {
            item.status == BiosStatus.RENAME -> stringResource(R.string.bios_found_as, item.foundName ?: "")
            item.spec.md5 != null && (item.status == BiosStatus.MISSING || item.status == BiosStatus.WRONG) ->
                listOf(item.spec.note, "MD5 ${item.spec.md5}").filter { it.isNotBlank() }.joinToString(" • ")
            else -> item.spec.note
        }
        if (detail.isNotBlank()) {
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BiosScreen(vm: MainViewModel) {
    val dir by vm.biosDir.collectAsStateWithLifecycle()
    val dirName by vm.biosDirName.collectAsStateWithLifecycle()
    val found by vm.biosFound.collectAsStateWithLifecycle()
    val busy by vm.biosBusy.collectAsStateWithLifecycle()
    val progress by vm.biosProgress.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    var onlyMine by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBiosDir(uri)
    }
    val archivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBiosArchive(uri)
    }
    val imp by vm.biosImportResult.collectAsStateWithLifecycle()
    LaunchedEffect(dir) { if (dir != null && found == null && !busy) vm.scanBios() }

    val mine = remember(stats) { stats.map { it.system }.toSet() }
    val items = remember(found, onlyMine, mine) { found?.let { evaluateBios(it, if (onlyMine) mine else null) } }
    val fixable = items?.filter { it.status == BiosStatus.RENAME } ?: emptyList()
    val missing = items?.count { it.status == BiosStatus.MISSING } ?: 0
    val ok = items?.count { it.status == BiosStatus.OK || it.status == BiosStatus.RENAME } ?: 0

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard {
                Text(stringResource(R.string.bios_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.bios_folder), style = MaterialTheme.typography.titleSmall)
                Text(dirName ?: stringResource(R.string.dest_not_set), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch(null) }, enabled = !busy) { Text(stringResource(R.string.choose_folder)) }
                    Button(onClick = vm::scanBios, enabled = dir != null && !busy) { Text(stringResource(R.string.bios_verify)) }
                }
                OutlinedButton(
                    onClick = { archivePicker.launch(arrayOf("*/*")) },
                    enabled = dir != null && !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) { Text(stringResource(R.string.bios_import)) }
                imp?.let { r ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (r.ok) stringResource(R.string.bios_import_done, r.files, r.folder) else stringResource(R.string.bios_import_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (r.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                if (busy) {
                    Spacer(Modifier.height(10.dp))
                    val p = progress
                    if (p != null && !p.listing && p.total > 0) {
                        LinearProgressIndicator(progress = { p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            p == null -> stringResource(R.string.bios_scanning)
                            p.listing -> stringResource(R.string.bios_listing, p.done)
                            else -> stringResource(R.string.bios_hashing, p.done, p.total, p.current)
                        },
                        style = MaterialTheme.typography.bodySmall, maxLines = 1
                    )
                }
            }
        }
        if (items != null) {
            item {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(onlyMine, { onlyMine = true }, { Text(stringResource(R.string.bios_only_mine)) })
                        FilterChip(!onlyMine, { onlyMine = false }, { Text(stringResource(R.string.bios_all)) })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.bios_summary, missing, ok),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (missing > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (fixable.isNotEmpty()) item {
                Button(onClick = { vm.fixBiosNames(fixable) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.bios_fix, fixable.size))
                }
            }
            if (items.isEmpty()) item {
                Text(stringResource(R.string.bios_none), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items.groupBy { it.spec.system }.forEach { (system, list) ->
                item(key = system) {
                    AppCard {
                        Text(system, style = MaterialTheme.typography.titleSmall)
                        list.forEach { BiosRow(it) }
                    }
                }
            }
        }
    }
}
