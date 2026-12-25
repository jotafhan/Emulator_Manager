package com.retromanager.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.retromanager.R
import com.retromanager.data.DatInfo
import com.retromanager.data.Rom
import com.retromanager.scan.Systems

/** DAT name with the file's own extension (so a .zip stays a .zip). */
fun suggestedName(rom: Rom): String {
    val ext = rom.name.substringAfterLast('.', "")
    val base = (rom.datName ?: rom.name).substringBeforeLast('.')
    return if (ext.isEmpty()) base else "$base.$ext"
}

@Composable
fun IntegrityScreen(
    roms: List<Rom>, datCount: Int, datBusy: Int?, datError: String?,
    datList: List<DatInfo>, datDirSet: Boolean, onImportFolder: () -> Unit, onRemoveDat: (String) -> Unit,
    onImport: () -> Unit, onClear: () -> Unit,
    onRename: (List<Rom>) -> Unit, onDelete: (List<Rom>) -> Unit
) {
    val ok = remember(roms) { roms.filter { it.datStatus == "OK" } }
    val rename = remember(roms) { roms.filter { it.datStatus == "RENAME" } }
    val unknown = remember(roms) { roms.filter { it.datStatus == "UNKNOWN" } }

    // A rename is blocked when another file in the same folder already uses the target name.
    val conflicts: Map<String, Rom> = remember(roms) {
        val byKey = roms.filter { it.parentUri != null }.groupBy { it.parentUri to it.name.lowercase() }
        val m = HashMap<String, Rom>()
        for (r in roms) {
            if (r.datStatus != "RENAME" || r.parentUri == null) continue
            val other = byKey[r.parentUri to suggestedName(r).lowercase()]?.firstOrNull { it.uri != r.uri }
            if (other != null) m[r.uri] = other
        }
        m
    }
    fun isDupCopy(r: Rom): Boolean = conflicts[r.uri]?.let { o -> o.md5 != null && o.md5 == r.md5 } == true
    val renamable = rename.filter { it.uri !in conflicts }
    val dupCopies = rename.filter { isDupCopy(it) }

    var section by remember { mutableIntStateOf(1) }
    var confirmRename by remember { mutableStateOf<List<Rom>?>(null) }
    var confirmDelete by remember { mutableStateOf<List<Rom>?>(null) }
    val list = when (section) { 0 -> ok; 1 -> rename; else -> unknown }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AppCard {
                Text(
                    if (datCount > 0) stringResource(R.string.dat_entries, datCount) else stringResource(R.string.no_dat),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (datList.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.dat_loaded_title), style = MaterialTheme.typography.titleSmall)
                    datList.forEach { d ->
                        val sys = Systems.fromDatName(d.dat)
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.dat, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    stringResource(R.string.dat_belongs, sys ?: stringResource(R.string.dat_unknown)) +
                                        " • " + stringResource(R.string.dat_entries_n, d.count),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (sys != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            TextButton(onClick = { onRemoveDat(d.dat) }, enabled = datBusy == null) {
                                Text(stringResource(R.string.remove))
                            }
                        }
                    }
                }
                if (datBusy != null) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (datBusy < 0) stringResource(R.string.verifying) else stringResource(R.string.importing, datBusy),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (datError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (datError == "EMPTY") stringResource(R.string.dat_empty) else stringResource(R.string.dat_error, datError),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onImport, enabled = datBusy == null) { Text(stringResource(R.string.import_dat)) }
                    if (datDirSet) OutlinedButton(onClick = onImportFolder, enabled = datBusy == null) {
                        Text(stringResource(R.string.import_dat_folder))
                    }
                    if (datCount > 0) TextButton(onClick = onClear, enabled = datBusy == null) { Text(stringResource(R.string.clear_dat)) }
                }
            }
        }
        if (datCount > 0) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(section == 0, { section = 0 }, { Text("${stringResource(R.string.status_ok)} ${ok.size}") })
                    FilterChip(section == 1, { section = 1 }, { Text("${stringResource(R.string.status_rename)} ${rename.size}") })
                    FilterChip(section == 2, { section = 2 }, { Text("${stringResource(R.string.status_unknown)} ${unknown.size}") })
                }
            }
            if (section == 1 && renamable.isNotEmpty()) item {
                Button(onClick = { confirmRename = renamable }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.rename_all, renamable.size))
                }
            }
            if (section == 1 && dupCopies.isNotEmpty()) item {
                OutlinedButton(onClick = { confirmDelete = dupCopies }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.delete_dup_copies, dupCopies.size), color = MaterialTheme.colorScheme.error)
                }
            }
            if (section == 2 && unknown.isNotEmpty()) item {
                Text(stringResource(R.string.unknown_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(list, key = { it.uri }) { rom ->
                val other = conflicts[rom.uri]
                val dup = isDupCopy(rom)
                StyledCard {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rom.name, maxLines = 2)
                            if (section == 1) {
                                Text("→ ${suggestedName(rom)}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary)
                                if (other != null) {
                                    Text(
                                        stringResource(if (dup) R.string.rename_conflict_dup else R.string.rename_conflict_other),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else {
                                Text("${rom.system} • ${formatSize(rom.size)}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (section == 2 || (section == 1 && dup)) {
                            IconButton(onClick = { confirmDelete = listOf(rom) }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    confirmRename?.let { l ->
        AlertDialog(
            onDismissRequest = { confirmRename = null },
            title = { Text(stringResource(R.string.confirm_rename_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        l.take(12).joinToString("\n\n") { "${it.name}\n→ ${suggestedName(it)}" } +
                            if (l.size > 12) "\n\n… +${l.size - 12}" else ""
                    )
                }
            },
            confirmButton = { TextButton(onClick = { onRename(l); confirmRename = null }) { Text(stringResource(R.string.rename)) } },
            dismissButton = { TextButton(onClick = { confirmRename = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    confirmDelete?.let { ConfirmDelete(it, { onDelete(it); confirmDelete = null }, { confirmDelete = null }) }
}
