package com.retromanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.retromanager.R
import java.text.DateFormat
import java.util.Date

@Composable
internal fun durationText(ms: Long): String {
    val m = ms / 60_000L
    return if (m >= 60) stringResource(R.string.duration_hm, (m / 60).toInt(), (m % 60).toInt())
    else stringResource(R.string.duration_min, m.toInt())
}

/** Games opened from the app, newest first, grouped by day. Tap one to play it again. */
@Composable
fun HistoryScreen(vm: MainViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val roms by vm.roms.collectAsStateWithLifecycle()
    val byUri = remember(roms) { roms.associateBy { it.uri } }
    var confirmClear by remember { mutableStateOf(false) }
    val dayFmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val totalMs = remember(sessions) { sessions.sumOf { it.durationMs } }
    val grouped = remember(sessions) { sessions.groupBy { dayFmt.format(Date(it.startedAt)) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.history_title), style = MaterialTheme.typography.titleMedium)
                if (sessions.isNotEmpty()) {
                    Text(stringResource(R.string.history_summary, sessions.size, durationText(totalMs)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (sessions.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear)) }
            }
        }
        if (sessions.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text(stringResource(R.string.history_empty), Modifier.padding(24.dp))
            }
        } else {
            LazyColumn(
                Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                grouped.forEach { (day, list) ->
                    item(key = "d:$day") {
                        Text(day, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(list, key = { it.id }) { s ->
                        val rom = byUri[s.romUri]
                        StyledCard(Modifier.fillMaxWidth(), if (rom != null) ({ vm.play(ctx, rom) }) else null) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                                    if (rom?.coverUri != null) {
                                        AsyncImage(model = rom.coverUri, contentDescription = null, contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize())
                                    } else {
                                        Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.romName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${s.system} • ${timeFmt.format(Date(s.startedAt))}", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(durationText(s.durationMs), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear)) },
            text = { Text(stringResource(R.string.history_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = { vm.clearHistory(); confirmClear = false }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
