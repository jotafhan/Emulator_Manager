package com.retromanager.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.data.Rom
import com.retromanager.scan.RegionLang
import com.retromanager.scan.Systems

data class MoveTarget(val system: String, val parentUri: String)

/** Move [rom] into the subfolder [sub] of the folder [baseUri] (the system folder). */
data class OrganizeOp(val rom: Rom, val baseUri: String, val sub: String)

data class DoctorPlan(
    val invalid: List<Rom>,
    val dupDelete: List<Rom>,
    val moves: List<Pair<Rom, MoveTarget>>,
    val renames: List<Rom>,
    val organize: List<OrganizeOp> = emptyList()
) {
    val total: Int get() = invalid.size + dupDelete.size + moves.size + renames.size + organize.size
}

data class DoctorProgress(val done: Int, val total: Int, val current: String, val running: Boolean)
data class DoctorResult(val deleted: Int, val moved: Int, val renamed: Int, val organized: Int, val failed: Int)

private fun folderName(parentUri: String): String = Uri.decode(parentUri).substringAfterLast('/')

/** Looks at the library and proposes fixes. Nothing is changed here. */
/** [organizeBy]: null = do not propose subfolders, "REGION" or "LANG" to propose them. */
fun buildDoctorPlan(roms: List<Rom>, organizeBy: String? = null): DoctorPlan {
    // 1) empty / truncated files
    val invalid = roms.filter { it.size < 1024 }
    val invalidUris = invalid.map { it.uri }.toSet()
    val valid = roms.filter { it.uri !in invalidUris }

    // 2) duplicates by hash: keep favorites first, then correctly named files, then the shortest name
    val dupDelete = ArrayList<Rom>()
    valid.filter { it.md5 != null }.groupBy { it.md5 }.values.filter { it.size > 1 }.forEach { g ->
        val keeper = g.sortedWith(
            compareBy<Rom>({ if (it.favorite) 0 else 1 }, { if (it.rating != null) 0 else 1 }, { if (it.datStatus == "OK") 0 else 1 }, { it.name.length }, { it.name })
        ).first()
        dupDelete += g.filter { it.uri != keeper.uri }
    }
    val delUris = dupDelete.map { it.uri }.toSet()
    val remaining = valid.filter { it.uri !in delUris }

    // 3) names: only when the target name is free in that folder
    val byKey = remaining.filter { it.parentUri != null }.groupBy { it.parentUri to it.name.lowercase() }
    val renames = remaining.filter { r ->
        r.datStatus == "RENAME" && r.parentUri != null &&
            byKey[r.parentUri to suggestedName(r).lowercase()]?.any { o -> o.uri != r.uri } != true
    }

    // 4) wrong folder: the DAT says it is another system and a standard-named folder for that system exists
    val folderOf: Map<String, String> = remaining
        .filter { it.parentUri != null && Systems.fromFolder(folderName(it.parentUri)) == it.system }
        .groupBy { it.system }
        .mapValues { (_, l) -> l.groupingBy { it.parentUri!! }.eachCount().maxByOrNull { it.value }!!.key }
    val moves = remaining.mapNotNull { r ->
        val detected = r.datSystem?.let { Systems.fromDatName(it) } ?: return@mapNotNull null
        val parent = r.parentUri ?: return@mapNotNull null
        if (detected == r.system) return@mapNotNull null
        val target = folderOf[detected] ?: return@mapNotNull null
        if (target == parent) null else r to MoveTarget(detected, target)
    }

    // 5) optional: subfolders by region or language, inside the system folder
    val moveUris = moves.map { it.first.uri }.toSet()
    val organize: List<OrganizeOp> = if (organizeBy == null) emptyList() else remaining.mapNotNull { r ->
        val parent = r.parentUri ?: return@mapNotNull null
        if (r.uri in moveUris) return@mapNotNull null // will be placed first, organized on a later run
        val info = RegionLang.infoFor(r)
        val sub = if (organizeBy == "LANG") RegionLang.languageFolder(info) else RegionLang.regionFolder(info)
        val base = folderOf[r.system]
        val here = folderName(parent)
        when {
            base == null && here in RegionLang.folderNames -> null // already inside some subfolder and the system folder is unknown
            base != null && parent != base && here.equals(sub, ignoreCase = true) -> null // already in the right subfolder
            else -> OrganizeOp(r, base ?: parent, sub)
        }
    }
    return DoctorPlan(invalid, dupDelete, moves, renames, organize)
}

@Composable
private fun DoctorSection(
    checked: Boolean, onChecked: (Boolean) -> Unit, titleRes: Int, descRes: Int,
    count: Int, preview: List<String>, enabled: Boolean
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
                preview.take(3).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (preview.size > 3) {
                    Text("… +${preview.size - 3}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
fun DoctorScreen(vm: MainViewModel) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val progress by vm.doctorProgress.collectAsStateWithLifecycle()
    val result by vm.doctorResult.collectAsStateWithLifecycle()
    var orgMode by remember { mutableStateOf("REGION") }
    var doOrganize by remember { mutableStateOf(false) }
    val plan = remember(roms, orgMode) { buildDoctorPlan(roms, orgMode) }

    var doInvalid by remember { mutableStateOf(true) }
    var doDup by remember { mutableStateOf(true) }
    var doMove by remember { mutableStateOf(true) }
    var doRename by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }

    val running = progress?.running == true
    val del = (if (doInvalid) plan.invalid.size else 0) + (if (doDup) plan.dupDelete.size else 0)
    val mv = if (doMove) plan.moves.size else 0
    val rn = if (doRename) plan.renames.size else 0
    val org = if (doOrganize) plan.organize.size else 0
    val total = del + mv + rn + org

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AppCard { Text(stringResource(R.string.doctor_hint), style = MaterialTheme.typography.bodyMedium) } }
        if (plan.total == 0 && !running) item {
            Text(stringResource(R.string.doc_nothing), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary)
        }
        item {
            DoctorSection(doDup, { doDup = it }, R.string.doc_dups, R.string.doc_dups_desc,
                plan.dupDelete.size, plan.dupDelete.map { it.name }, !running)
        }
        item {
            DoctorSection(doMove, { doMove = it }, R.string.doc_move, R.string.doc_move_desc,
                plan.moves.size, plan.moves.map { "${it.first.name} → ${it.second.system}" }, !running)
        }
        item {
            DoctorSection(doRename, { doRename = it }, R.string.doc_rename, R.string.doc_rename_desc,
                plan.renames.size, plan.renames.map { "${it.name} → ${suggestedName(it)}" }, !running)
        }
        item {
            AppCard {
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(doOrganize && plan.organize.isNotEmpty(), { doOrganize = it }, enabled = !running && plan.organize.isNotEmpty())
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.doc_organize), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.doc_found, plan.organize.size), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(R.string.doc_organize_desc), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(orgMode == "REGION", { orgMode = "REGION" }, { Text(stringResource(R.string.org_region)) }, enabled = !running)
                            FilterChip(orgMode == "LANG", { orgMode = "LANG" }, { Text(stringResource(R.string.org_language)) }, enabled = !running)
                        }
                        plan.organize.take(3).forEach {
                            Text("${it.rom.name} → ${it.sub}/", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                        if (plan.organize.size > 3) {
                            Text("… +${plan.organize.size - 3}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        item {
            DoctorSection(doInvalid, { doInvalid = it }, R.string.doc_invalid, R.string.doc_invalid_desc,
                plan.invalid.size, plan.invalid.map { it.name }, !running)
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
                    Text(stringResource(R.string.doc_running, p.done, p.total, p.current),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = vm::cancelDoctor) { Text(stringResource(R.string.stop_scrape)) }
                }
                result?.let { r ->
                    if (p == null || !p.running) {
                        Text(stringResource(R.string.doc_result, r.deleted, r.moved, r.renamed, r.organized, r.failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        item {
            Button(onClick = { confirm = true }, enabled = total > 0 && !running, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.doc_apply, total))
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.doc_confirm_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.doc_confirm_body, del, mv, rn, org))
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.doc_confirm_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.runDoctor(plan, doInvalid, doDup, doMove, doRename, doOrganize); confirm = false }) {
                    Text(stringResource(R.string.doc_apply_short))
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
