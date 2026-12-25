package com.retromanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.retromanager.R
import com.retromanager.data.Rom
import com.retromanager.scan.Ranking

@Composable
internal fun RatingStars(rating: Int?) {
    if (rating == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(2.dp))
        Text("$rating", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TopRow(rank: Int?, rom: Rom, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rank != null) {
            Text("$rank", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(28.dp))
        }
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            if (rom.coverUri != null) {
                AsyncImage(model = rom.coverUri, contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(rom.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (rom.favorite) {
            Icon(Icons.Default.Favorite, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        RatingStars(rom.rating)
    }
}

/** Top 10 of each system (from ratings + favorites) and a few suggestions to discover. Tap a game to rate it. */
@Composable
fun TopScreen(vm: MainViewModel, onBack: () -> Unit, onOpenSystem: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val roms by vm.roms.collectAsStateWithLifecycle()
    val tops = remember(roms) { Ranking.topBySystem(roms) }
    var seed by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)) }
    val picks = remember(roms, seed) { Ranking.recommend(roms, seed) }
    var rateTarget by remember { mutableStateOf<Rom?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.top_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.top_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (tops.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Text(stringResource(R.string.no_roms), Modifier.padding(24.dp)) }
        } else {
            LazyColumn(
                Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                tops.forEach { (sys, list) ->
                    item(key = "h:$sys") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SystemBadge(sys)
                            Spacer(Modifier.width(10.dp))
                            Text(sys, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { onOpenSystem(sys) }) { Text(stringResource(R.string.top_see_all)) }
                        }
                    }
                    item(key = "c:$sys") {
                        StyledCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                list.forEachIndexed { i, r ->
                                    TopRow(i + 1, r, listOfNotNull(r.genre, r.year?.toString()).joinToString(" • ")) { rateTarget = r }
                                    if (i < list.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
                if (picks.isNotEmpty()) {
                    item(key = "discover") {
                        Column(Modifier.padding(top = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.discover_title), style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { seed++ }) { Text(stringResource(R.string.discover_more)) }
                            }
                            Text(stringResource(R.string.discover_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item(key = "picks") {
                        StyledCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                picks.forEachIndexed { i, r ->
                                    TopRow(null, r, listOfNotNull(r.system, r.genre, r.year?.toString()).joinToString(" • ")) { rateTarget = r }
                                    if (i < picks.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    rateTarget?.let { t ->
        RatingDialog(t, { v -> vm.setRating(t.uri, v); rateTarget = null }, { rateTarget = null })
    }
}
