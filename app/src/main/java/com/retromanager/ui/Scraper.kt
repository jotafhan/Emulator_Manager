package com.retromanager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retromanager.R
import com.retromanager.scan.ScrapeSource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScraperScreen(vm: MainViewModel) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val progress by vm.scrapeProgress.collectAsStateWithLifecycle()
    val source by vm.scrapeSource.collectAsStateWithLifecycle()
    val creds by vm.ssCreds.collectAsStateWithLifecycle()
    val boxart by vm.scrapeBox.collectAsStateWithLifecycle()
    val snap by vm.scrapeSnap.collectAsStateWithLifecycle()
    val video by vm.scrapeVideo.collectAsStateWithLifecycle()

    val ssConfigured = creds.complete
    val running = progress?.running == true
    val covered = roms.count { it.coverUri != null }
    val needRescan = roms.any { it.parentUri == null }
    val videoAllowed = ssConfigured && source != ScrapeSource.LIBRETRO
    val useVideo = video && videoAllowed
    val canRun = (boxart || snap || useVideo) && roms.isNotEmpty() &&
        !(source == ScrapeSource.SCREENSCRAPER && !ssConfigured)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppCard {
            Text(stringResource(R.string.scraper_hint), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.scrape_covered, covered, roms.size), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.scrape_source_line, stringResource(source.labelRes)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!ssConfigured) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.scrape_ss_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (needRescan) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.scrape_need_rescan), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
        AppCard {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(boxart, { vm.setScrapeMedia(!boxart, snap, video) }, { Text(stringResource(R.string.media_boxart)) }, enabled = !running)
                FilterChip(snap, { vm.setScrapeMedia(boxart, !snap, video) }, { Text(stringResource(R.string.media_snap)) }, enabled = !running)
                FilterChip(useVideo, { vm.setScrapeMedia(boxart, snap, !video) }, { Text(stringResource(R.string.media_video)) }, enabled = !running && videoAllowed)
            }
            Spacer(Modifier.height(12.dp))
            val p = progress
            if (running && p != null) {
                LinearProgressIndicator(
                    progress = { if (p.total > 0) p.done.toFloat() / p.total else 0f },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.scrape_progress, p.done, p.total, p.current),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = vm::stopScrape, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_scrape)) }
            } else {
                Button(onClick = vm::startScrape, enabled = canRun, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.start_scrape))
                }
            }
            if (p != null) {
                if (!running) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.scrape_result, p.found, p.missing))
                    if (p.errors > 0) {
                        Text(stringResource(R.string.scrape_errors, p.errors), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                when (p.notice) {
                    "SS_AUTH" -> Text(stringResource(R.string.scrape_notice_auth), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    "SS_QUOTA" -> Text(stringResource(R.string.scrape_notice_quota), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
        ImportCard(vm)
        GamelistCard(vm)
        MetaCard(vm)
    }
}

@Composable
private fun MetaCard(vm: MainViewModel) {
    val roms by vm.roms.collectAsStateWithLifecycle()
    val p by vm.metaProgress.collectAsStateWithLifecycle()
    val running = p?.running == true
    val withMeta = remember(roms) { roms.count { it.genre != null || it.year != null } }
    AppCard {
        Text(stringResource(R.string.meta_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.meta_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.meta_covered, withMeta, roms.size), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(12.dp))
        val m = p
        if (running && m != null) {
            if (m.total > 0) {
                LinearProgressIndicator(progress = { m.done.toFloat() / m.total }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.meta_running, m.done, m.total, m.current), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = vm::stopMeta, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_scrape)) }
        } else {
            Button(onClick = vm::fetchMeta, enabled = roms.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.meta_start))
            }
            if (m != null) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.meta_done, m.updated), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
                if (m.failed > 0) Text(stringResource(R.string.meta_errors, m.failed), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ImportCard(vm: MainViewModel) {
    val p by vm.importProgress.collectAsStateWithLifecycle()
    val result by vm.importResult.collectAsStateWithLifecycle()
    val root by vm.rootUri.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.importMedia(uri)
    }
    AppCard {
        Text(stringResource(R.string.import_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.import_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        val cur = p
        if (cur != null && cur.running) {
            if (cur.phase == 1 && cur.total > 0) {
                LinearProgressIndicator(progress = { cur.done.toFloat() / cur.total }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (cur.phase == 0) stringResource(R.string.import_listing, cur.done)
                else stringResource(R.string.import_matching, cur.done, cur.total),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = vm::stopImport, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_scrape)) }
        } else {
            Button(onClick = { vm.importMedia(null) }, enabled = root != null, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_roms_folder))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { picker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_other_folder))
            }
            result?.let { r ->
                Spacer(Modifier.height(8.dp))
                if (r.linked > 0) {
                    Text(stringResource(R.string.import_done, r.linked, r.gamelists, r.images),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(stringResource(R.string.import_none, r.gamelists, r.images),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun GamelistCard(vm: MainViewModel) {
    val p by vm.gamelistProgress.collectAsStateWithLifecycle()
    val r by vm.gamelistResult.collectAsStateWithLifecycle()
    val roms by vm.roms.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val cur = p
    AppCard {
        Text(stringResource(R.string.gl_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.gl_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        if (cur != null && cur.running) {
            if (cur.total > 0) {
                LinearProgressIndicator(progress = { cur.done.toFloat() / cur.total }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.gl_running, cur.done, cur.total, cur.current), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        } else {
            Button(onClick = { confirm = true }, enabled = roms.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.gl_button))
            }
            r?.let { res ->
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.gl_done, res.files, res.games), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
                if (res.failed > 0) Text(stringResource(R.string.gl_failed, res.failed), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.gl_confirm_title)) },
            text = { Text(stringResource(R.string.gl_confirm_body)) },
            confirmButton = { TextButton(onClick = { vm.generateGamelists(); confirm = false }) { Text(stringResource(R.string.doc_apply_short)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
