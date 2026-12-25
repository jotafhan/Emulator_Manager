package com.retromanager.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.scan.BackupInfo
import com.retromanager.scan.RestoreMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(vm: MainViewModel) {
    val sources by vm.saveSources.collectAsStateWithLifecycle()
    val dest by vm.backupDest.collectAsStateWithLifecycle()
    val keep by vm.backupKeep.collectAsStateWithLifecycle()
    val list by vm.backupList.collectAsStateWithLifecycle()
    val progress by vm.backupProgress.collectAsStateWithLifecycle()
    val result by vm.opResult.collectAsStateWithLifecycle()
    val plan by vm.restorePlan.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }

    var pendingSource by remember { mutableStateOf<Uri?>(null) }
    var deleteTarget by remember { mutableStateOf<BackupInfo?>(null) }
    var mode by remember { mutableStateOf(RestoreMode.NEWER) }

    val addPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) pendingSource = uri
    }
    val destPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupDest(uri)
    }

    LaunchedEffect(dest) { vm.refreshBackups() }
    val busy = progress.running
    val destName = remember(dest) {
        try { dest?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it))?.name } } catch (e: Exception) { null }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppCard { Text(stringResource(R.string.backup_hint), style = MaterialTheme.typography.bodyMedium) }

        AppCard {
            Text(stringResource(R.string.save_folders), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (sources.isEmpty()) {
                Text(stringResource(R.string.no_save_folders), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            sources.forEach { s ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.label, Modifier.weight(1f))
                    IconButton(onClick = { vm.removeSource(s) }, enabled = !busy) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.remove))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { addPicker.launch(null) }, enabled = !busy) { Text(stringResource(R.string.add_folder)) }
        }

        AppCard {
            Text(stringResource(R.string.backup_dest), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(destName ?: stringResource(R.string.dest_not_set), style = MaterialTheme.typography.bodyMedium,
                color = if (dest == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { destPicker.launch(null) }, enabled = !busy) { Text(stringResource(R.string.choose_folder)) }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.keep_last), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 20, 50).forEach { n ->
                    FilterChip(keep == n, { vm.setBackupKeep(n) }, { Text("$n") })
                }
            }
        }

        AppCard {
            if (busy) {
                if (progress.total > 0) {
                    LinearProgressIndicator(progress = { progress.done.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (progress.kind) {
                        "BACKUP" -> stringResource(R.string.backup_running, progress.done, progress.total, progress.current)
                        "RESTORE" -> stringResource(R.string.restore_running, progress.done, progress.total, progress.current)
                        else -> stringResource(R.string.analyzing)
                    },
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = vm::cancelBackupOp, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_scrape)) }
            } else {
                Button(
                    onClick = vm::runBackup,
                    enabled = sources.isNotEmpty() && dest != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.backup_now)) }
            }
            result?.let { r ->
                Spacer(Modifier.height(12.dp))
                val (text, isError) = when (r.code) {
                    "OK" ->
                        if (r.kind == "BACKUP") stringResource(R.string.backup_done, r.n1, formatSize(r.bytes), r.n3) to (r.n3 > 0)
                        else stringResource(R.string.restore_done, r.n1, r.n2, r.n3) to (r.n3 > 0)
                    "NO_SOURCES" -> stringResource(R.string.err_no_sources) to true
                    "NO_DEST" -> stringResource(R.string.err_no_dest) to true
                    "SAFETY_FAILED" -> stringResource(R.string.err_safety) to true
                    "BAD_BACKUP" -> stringResource(R.string.err_bad_backup) to true
                    else -> stringResource(R.string.err_generic) to true
                }
                Text(text, style = MaterialTheme.typography.bodyMedium,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }

        AppCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.backups_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::refreshBackups, enabled = !busy) { Text(stringResource(R.string.refresh)) }
            }
            if (list.isEmpty()) {
                Text(stringResource(R.string.no_backups), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list.forEach { b ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(b.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${fmt.format(java.util.Date(b.modified))} • ${formatSize(b.size)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        TextButton(onClick = { vm.analyzeBackup(b) }, enabled = !busy) { Text(stringResource(R.string.restore)) }
                        TextButton(onClick = { deleteTarget = b }, enabled = !busy) {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }

    pendingSource?.let { uri ->
        val initial = try { DocumentFile.fromTreeUri(ctx, uri)?.name } catch (e: Exception) { null } ?: "saves"
        LabelDialog(
            stringResource(R.string.name_folder_title), initial,
            onConfirm = { vm.addSource(uri, it); pendingSource = null },
            onDismiss = { pendingSource = null }
        )
    }

    deleteTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.delete_backup_title)) },
            text = { Text(b.name) },
            confirmButton = {
                TextButton(onClick = { vm.deleteBackup(b); deleteTarget = null }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    plan?.let { p ->
        val count = when (mode) {
            RestoreMode.MISSING -> p.missing
            RestoreMode.NEWER -> p.missing + p.newer
            RestoreMode.ALL -> p.missing + p.newer + p.older
        }
        AlertDialog(
            onDismissRequest = vm::dismissPlan,
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(p.backup.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.plan_missing, p.missing))
                    Text(stringResource(R.string.plan_newer, p.newer))
                    Text(stringResource(R.string.plan_older, p.older))
                    Text(stringResource(R.string.plan_same, p.same))
                    if (p.unmapped > 0) {
                        Text(stringResource(R.string.plan_unmapped, p.unmapped), color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.restore_mode), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(mode == RestoreMode.MISSING, { mode = RestoreMode.MISSING }, { Text(stringResource(R.string.mode_missing)) })
                        FilterChip(mode == RestoreMode.NEWER, { mode = RestoreMode.NEWER }, { Text(stringResource(R.string.mode_newer)) })
                        FilterChip(mode == RestoreMode.ALL, { mode = RestoreMode.ALL }, { Text(stringResource(R.string.mode_all)) })
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.safety_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.restoreBackup(p.backup, mode) }, enabled = count > 0) {
                    Text(stringResource(R.string.restore_n, count))
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissPlan) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun LabelDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                label = { Text(stringResource(R.string.folder_name)) }
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
