package com.retromanager.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.scan.Archives

@Composable
private fun ArchiveSection(
    checked: Boolean, onChecked: (Boolean) -> Unit, titleRes: Int, descRes: Int, count: Int,
    optionRes: Int, option: Boolean, onOption: (Boolean) -> Unit, enabled: Boolean
) {
    AppCard {
        Row(verticalAlignment = Alignment.Top) {
            Checkbox(checked && count > 0, onChecked, enabled = enabled && count > 0)
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(titleRes), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.doc_found, count), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(descRes), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(option, onOption, enabled = enabled)
                    Text(stringResource(optionRes), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Extract .zip / .7z ROMs and compress uncompressed ROMs into .zip to save space. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchivesScreen(vm: MainViewModel) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val progress by vm.archiveProgress.collectAsStateWithLifecycle()
    val result by vm.archiveResult.collectAsStateWithLifecycle()

    var system by remember { mutableStateOf<String?>(null) }
    var doExtract by remember { mutableStateOf(true) }
    var doCompress by remember { mutableStateOf(false) } // off by default: it replaces the originals
    var deleteArchive by remember { mutableStateOf(false) }
    var deleteOriginal by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }

    val systems = remember(roms) { roms.map { it.system }.distinct().sorted() }
    val scoped = remember(roms, system) { if (system == null) roms else roms.filter { it.system == system } }
    val toExtract = remember(scoped) { scoped.filter { Archives.isArchive(it.name) && it.parentUri != null } }
    val toCompress = remember(scoped) { scoped.filter { Archives.isCompressible(it.name) && it.parentUri != null && it.size > 0 } }
    val running = progress?.running == true
    val exN = if (doExtract) toExtract.size else 0
    val coN = if (doCompress) toCompress.size else 0
    val total = exN + coN

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AppCard { Text(stringResource(R.string.arch_hint), style = MaterialTheme.typography.bodyMedium) } }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(system == null, { system = null }, { Text(stringResource(R.string.filter_all)) }, enabled = !running)
                systems.forEach { s -> FilterChip(system == s, { system = s }, { Text(s) }, enabled = !running) }
            }
        }
        item {
            ArchiveSection(doExtract, { doExtract = it }, R.string.arch_extract, R.string.arch_extract_desc,
                toExtract.size, R.string.arch_delete_archive, deleteArchive, { deleteArchive = it }, !running)
        }
        item {
            ArchiveSection(doCompress, { doCompress = it }, R.string.arch_compress, R.string.arch_compress_desc,
                toCompress.size, R.string.arch_delete_original, deleteOriginal, { deleteOriginal = it }, !running)
        }
        val p = progress
        if (p != null || result != null) item {
            AppCard {
                if (p != null && p.running) {
                    LinearProgressIndicator(
                        progress = { if (p.total > 0) p.done.toFloat() / p.total else 0f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.arch_running, p.done, p.total, p.current),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = vm::cancelArchives) { Text(stringResource(R.string.stop_scrape)) }
                }
                result?.let { r ->
                    if (p == null || !p.running) {
                        Text(
                            stringResource(R.string.arch_result, r.extracted, r.compressed, r.failed, formatSize(r.savedBytes)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        item {
            Button(onClick = { confirm = true }, enabled = total > 0 && !running, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.arch_apply, total))
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.arch_confirm_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.arch_confirm_body, exN, coN))
                    if ((doCompress && deleteOriginal && coN > 0) || (doExtract && deleteArchive && exN > 0)) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.arch_confirm_warn), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.runArchives(
                        if (doExtract) toExtract else emptyList(), if (doCompress) toCompress else emptyList(),
                        deleteArchive, deleteOriginal
                    )
                    confirm = false
                }) { Text(stringResource(R.string.doc_apply_short)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
