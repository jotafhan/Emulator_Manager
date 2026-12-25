package com.retromanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.retromanager.R
import com.retromanager.data.Rom
import com.retromanager.data.SystemStat
import com.retromanager.scan.Ranking
import com.retromanager.scan.RegionLang
import com.retromanager.scan.RomTags
import com.retromanager.scan.Systems
import com.retromanager.scan.hasAny

private const val ALL = "*" // "all systems" scope
private const val TOP = "#top" // Top 10 per system screen
private const val HISTORY = "#history" // play history screen

@Stable
private class RomCallbacks(
    val onFav: (Rom) -> Unit,
    val onAdd: (Rom) -> Unit,
    val onRemove: (Rom) -> Unit,
    val onDupes: () -> Unit,
    val onDelete: (Rom) -> Unit,
    val onRate: (Rom) -> Unit,
    val onPlay: (Rom) -> Unit
)

/** Library = overview of systems (emulators); tapping one opens its games. */
@Composable
fun LibraryScreen(vm: MainViewModel, onShowDupes: () -> Unit) {
    var view by rememberSaveable { mutableStateOf<String?>(null) } // null = overview, ALL or a system name
    var filter by rememberSaveable { mutableStateOf("all") }
    var search by rememberSaveable { mutableStateOf("") }
    val current = view
    if (current == null) {
        LibraryOverview(vm) { sys, f, q -> view = sys; filter = f; search = q }
    } else if (current == HISTORY) {
        HistoryScreen(vm) { view = null }
    } else if (current == TOP) {
        TopScreen(vm, { view = null }) { sys -> view = sys; filter = "all"; search = "" }
    } else {
        GamesScreen(vm, if (current == ALL) null else current, filter, search, { view = null }, onShowDupes)
    }
}

@Composable
internal fun SystemBadge(system: String) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(Systems.abbr(system), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
    }
}

@Composable
private fun SystemThumb(cover: String?) {
    if (cover != null) {
        AsyncImage(
            model = cover, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
        )
    }
}

@Composable
private fun SystemTile(stat: SystemStat, cover: String?, grid: Boolean, onClick: () -> Unit) {
    StyledCard(Modifier.fillMaxWidth(), onClick) {
        val info = stringResource(R.string.games_count, stat.count, formatSize(stat.totalSize))
        if (grid) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SystemBadge(stat.system)
                    SystemThumb(cover)
                }
                Spacer(Modifier.height(10.dp))
                Text(stat.system, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(info, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                SystemBadge(stat.system)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stat.system, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SystemThumb(cover)
            }
        }
    }
}

@Composable
private fun LibraryOverview(vm: MainViewModel, onOpen: (String, String, String) -> Unit) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val roms by vm.roms.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val grid by vm.layoutGrid.collectAsStateWithLifecycle()
    val tags by vm.romTags.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val ptCount = remember(tags) { tags.values.count { it.hasAny(RomTags.PT_ANY) } }
    val hackCount = remember(tags) { tags.values.count { it.hasAny(RomTags.HACK_ANY) } }
    val remasterCount = remember(tags) { tags.values.count { it.hasAny(RomTags.REMASTER) } }

    val covers = remember(roms) { roms.filter { it.coverUri != null }.groupBy { it.system }.mapValues { it.value.first().coverUri } }
    val favCount = remember(roms) { roms.count { it.favorite } }
    val systems = remember(stats, query) {
        stats.sortedBy { it.system }.filter { query.isBlank() || it.system.contains(query, true) }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            label = { Text(stringResource(R.string.search)) },
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onOpen(ALL, "all", query) }),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { AssistChip(onClick = { onOpen(ALL, "all", "") }, label = { Text("${stringResource(R.string.filter_all)} (${roms.size})") }) }
            item {
                AssistChip(
                    onClick = { onOpen(ALL, "fav", "") }, label = { Text("${stringResource(R.string.filter_favorites)} ($favCount)") },
                    leadingIcon = { Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)) }
                )
            }
            item {
                AssistChip(
                    onClick = { onOpen(TOP, "all", "") }, label = { Text(stringResource(R.string.filter_top)) },
                    leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) }
                )
            }
            item { AssistChip(onClick = { onOpen(HISTORY, "all", "") }, label = { Text(stringResource(R.string.history_chip)) }) }
            item { AssistChip(onClick = { onOpen(ALL, "recent", "") }, label = { Text(stringResource(R.string.filter_recent)) }) }
            if (ptCount > 0) item { AssistChip(onClick = { onOpen(ALL, "t:PT", "") }, label = { Text("${stringResource(R.string.filter_pt)} ($ptCount)") }) }
            if (hackCount > 0) item { AssistChip(onClick = { onOpen(ALL, "t:HACK", "") }, label = { Text("${stringResource(R.string.filter_hacks)} ($hackCount)") }) }
            if (remasterCount > 0) item { AssistChip(onClick = { onOpen(ALL, "t:REMASTER", "") }, label = { Text("${stringResource(R.string.filter_remaster)} ($remasterCount)") }) }
            items(collections, key = { it.id }) { c ->
                AssistChip(onClick = { onOpen(ALL, "c:${c.id}", "") }, label = { Text(c.name) })
            }
        }
        if (tags.isNotEmpty()) {
            Text(stringResource(R.string.tags_legend), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        if (query.isNotBlank()) {
            TextButton(onClick = { onOpen(ALL, "all", query) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.search_games_for, query))
            }
        }
        if (roms.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text(stringResource(R.string.no_roms), Modifier.padding(24.dp))
            }
        } else {
            LazyVerticalGrid(
                GridCells.Fixed(if (grid) 2 else 1), Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                gridItems(systems, key = { it.system }) { s ->
                    SystemTile(s, covers[s.system], grid) { onOpen(s.system, "all", "") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GamesScreen(
    vm: MainViewModel, system: String?, initialFilter: String, initialQuery: String,
    onBack: () -> Unit, onShowDupes: () -> Unit
) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val roms by vm.roms.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val members by vm.memberships.collectAsStateWithLifecycle()
    val grid by vm.layoutGrid.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val iconSize by vm.iconSize.collectAsStateWithLifecycle()
    val fill by vm.coverFill.collectAsStateWithLifecycle()
    val tags by vm.romTags.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf(initialQuery) }
    var filterKey by remember { mutableStateOf(initialFilter) } // all | fav | recent | c:<id>
    var sortMenu by remember { mutableStateOf(false) }
    var genreFilter by remember { mutableStateOf<String?>(null) }
    var genreMenu by remember { mutableStateOf(false) }
    var regionFilter by remember { mutableStateOf<String?>(null) }
    var regionMenu by remember { mutableStateOf(false) }
    var langFilter by remember { mutableStateOf<String?>(null) }
    var langMenu by remember { mutableStateOf(false) }
    var rateTarget by remember { mutableStateOf<Rom?>(null) }
    var pendingDelete by remember { mutableStateOf<List<Rom>?>(null) }
    var addTo by remember { mutableStateOf<Rom?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var createFor by remember { mutableStateOf<Rom?>(null) }
    var renameColl by remember { mutableStateOf(false) }
    var deleteColl by remember { mutableStateOf(false) }

    val activeCollection = collections.firstOrNull { "c:${it.id}" == filterKey }
    val key = if (filterKey.startsWith("c:") && activeCollection == null) "all" else filterKey

    // only the games of the opened system (null = all systems)
    val scoped = remember(roms, system) { if (system == null) roms else roms.filter { it.system == system } }
    val scopedSize = remember(scoped) { scoped.sumOf { it.size } }
    val ptCount = remember(scoped, tags) { scoped.count { (tags[it.uri] ?: 0).hasAny(RomTags.PT_ANY) } }
    val hackCount = remember(scoped, tags) { scoped.count { (tags[it.uri] ?: 0).hasAny(RomTags.HACK_ANY) } }
    val remasterCount = remember(scoped, tags) { scoped.count { (tags[it.uri] ?: 0).hasAny(RomTags.REMASTER) } }
    val playedCount = remember(scoped) { scoped.count { it.lastPlayed != null } }

    val genres = remember(scoped) { scoped.mapNotNull { it.genre }.groupingBy { it }.eachCount().toList().sortedBy { it.first } }
    val info = remember(scoped) { scoped.associate { it.uri to RegionLang.infoFor(it) } }
    val regions = remember(info) { info.values.mapNotNull { it.region }.groupingBy { it }.eachCount().toList().sortedBy { it.first } }
    val languages = remember(info) { info.values.flatMap { it.langs }.groupingBy { it }.eachCount().toList().sortedBy { it.first } }
    val shown = remember(scoped, query, key, members, sort, tags, genreFilter, info, regionFilter, langFilter) {
        var l = when {
            key == "fav" -> scoped.filter { it.favorite }
            key == "recent" -> scoped.sortedByDescending { it.addedAt }.take(50)
            key == "top" -> Ranking.topBySystem(scoped).flatMap { it.second }
            key == "played" -> scoped.filter { it.lastPlayed != null }.sortedByDescending { it.lastPlayed }
            key == "t:PT" -> scoped.filter { (tags[it.uri] ?: 0).hasAny(RomTags.PT_ANY) }
            key == "t:HACK" -> scoped.filter { (tags[it.uri] ?: 0).hasAny(RomTags.HACK_ANY) }
            key == "t:REMASTER" -> scoped.filter { (tags[it.uri] ?: 0).hasAny(RomTags.REMASTER) }
            key.startsWith("c:") -> {
                val set = members[key.removePrefix("c:").toLongOrNull()] ?: emptySet()
                scoped.filter { it.uri in set }
            }
            else -> scoped
        }
        if (query.isNotBlank()) l = l.filter { it.name.contains(query, true) || it.system.contains(query, true) }
        genreFilter?.let { g -> l = l.filter { it.genre == g } }
        regionFilter?.let { rf -> l = l.filter { info[it.uri]?.region == rf } }
        langFilter?.let { lf -> l = l.filter { info[it.uri]?.langs?.contains(lf) == true } }
        if (key == "recent" || key == "top" || key == "played") l else when (sort) {
            SortMode.NAME -> l.sortedBy { it.name.lowercase() }
            SortMode.DATE -> l.sortedByDescending { it.addedAt }
            SortMode.SYSTEM -> l.sortedWith(compareBy({ it.system }, { it.name.lowercase() }))
            SortMode.YEAR -> l.sortedWith(compareBy<Rom>({ it.year == null }, { it.year }, { it.name.lowercase() }))
            SortMode.GENRE -> l.sortedWith(compareBy<Rom>({ it.genre == null }, { it.genre }, { it.name.lowercase() }))
            SortMode.RATING -> l.sortedWith(compareBy<Rom>({ it.rating == null }, { -(it.rating ?: 0) }, { it.name.lowercase() }))
            SortMode.PLAYED -> l.sortedWith(compareBy<Rom>({ it.lastPlayed == null }, { -(it.lastPlayed ?: 0L) }, { it.name.lowercase() }))
            SortMode.PLAYTIME -> l.sortedWith(compareByDescending<Rom> { it.playTime }.thenBy { it.name.lowercase() })
        }
    }

    // remembered so the list items can be skipped when nothing relevant changed
    val cb = remember(activeCollection?.id) {
        RomCallbacks(
            onFav = vm::toggleFavorite,
            onAdd = { addTo = it },
            onRemove = { r -> activeCollection?.let { vm.setMembership(it.id, r.uri, false) } },
            onDupes = onShowDupes,
            onDelete = { pendingDelete = listOf(it) },
            onRate = { rateTarget = it },
            onPlay = { r -> vm.play(ctx, r) }
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Column(Modifier.weight(1f)) {
                Text(system ?: stringResource(R.string.library_all_games), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.games_count, scoped.size, formatSize(scopedSize)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                label = { Text(stringResource(R.string.search)) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    Text(stringResource(sort.labelRes))
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    SortMode.values().forEach { m ->
                        DropdownMenuItem(text = { Text(stringResource(m.labelRes)) }, onClick = { vm.setSort(m); sortMenu = false })
                    }
                }
            }
        }

        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(key == "all", { filterKey = "all" }, { Text(stringResource(R.string.filter_all)) }) }
            item {
                FilterChip(key == "fav", { filterKey = "fav" }, { Text(stringResource(R.string.filter_favorites)) },
                    leadingIcon = { Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)) })
            }
            item { FilterChip(key == "recent", { filterKey = "recent" }, { Text(stringResource(R.string.filter_recent)) }) }
            item { FilterChip(key == "top", { filterKey = "top" }, { Text(stringResource(R.string.filter_top)) }) }
            if (playedCount > 0) item {
                FilterChip(key == "played", { filterKey = "played" }, { Text("${stringResource(R.string.filter_played)} ($playedCount)") })
            }
            if (genres.isNotEmpty()) item {
                Box {
                    FilterChip(
                        genreFilter != null, { genreMenu = true },
                        { Text(genreFilter ?: stringResource(R.string.genre)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }
                    )
                    DropdownMenu(genreMenu, { genreMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.filter_all)) }, onClick = { genreFilter = null; genreMenu = false })
                        genres.forEach { (g, n) ->
                            DropdownMenuItem(text = { Text("$g ($n)") }, onClick = { genreFilter = g; genreMenu = false })
                        }
                    }
                }
            }
            if (regions.isNotEmpty()) item {
                Box {
                    FilterChip(
                        regionFilter != null, { regionMenu = true },
                        { Text(regionFilter ?: stringResource(R.string.region)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }
                    )
                    DropdownMenu(regionMenu, { regionMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.filter_all)) }, onClick = { regionFilter = null; regionMenu = false })
                        regions.forEach { (g, n) ->
                            DropdownMenuItem(text = { Text("$g ($n)") }, onClick = { regionFilter = g; regionMenu = false })
                        }
                    }
                }
            }
            if (languages.isNotEmpty()) item {
                Box {
                    FilterChip(
                        langFilter != null, { langMenu = true },
                        { Text(langFilter ?: stringResource(R.string.language)) },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }
                    )
                    DropdownMenu(langMenu, { langMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.filter_all)) }, onClick = { langFilter = null; langMenu = false })
                        languages.forEach { (g, n) ->
                            DropdownMenuItem(text = { Text("$g ($n)") }, onClick = { langFilter = g; langMenu = false })
                        }
                    }
                }
            }
            if (ptCount > 0) item { FilterChip(key == "t:PT", { filterKey = "t:PT" }, { Text("${stringResource(R.string.filter_pt)} ($ptCount)") }) }
            if (hackCount > 0) item { FilterChip(key == "t:HACK", { filterKey = "t:HACK" }, { Text("${stringResource(R.string.filter_hacks)} ($hackCount)") }) }
            if (remasterCount > 0) item { FilterChip(key == "t:REMASTER", { filterKey = "t:REMASTER" }, { Text("${stringResource(R.string.filter_remaster)} ($remasterCount)") }) }
            items(collections, key = { it.id }) { c ->
                FilterChip(key == "c:${c.id}", { filterKey = "c:${c.id}" }, { Text(c.name) })
            }
            item {
                AssistChip(
                    onClick = { createFor = null; showCreate = true },
                    label = { Text(stringResource(R.string.new_collection)) },
                    leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) }
                )
            }
        }

        if (activeCollection != null) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { renameColl = true }) { Text(stringResource(R.string.rename_collection)) }
                TextButton(onClick = { deleteColl = true }) {
                    Text(stringResource(R.string.delete_collection), color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                roms.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(stringResource(R.string.no_roms), Modifier.padding(24.dp))
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(stringResource(R.string.no_items), Modifier.padding(24.dp))
                }
                grid -> LazyVerticalGrid(
                    GridCells.Adaptive(iconSize.gridMin.dp), contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(shown, key = { it.uri }) { rom -> RomItem(rom, true, activeCollection != null, cb, iconSize, fill, tags[rom.uri] ?: 0) }
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(shown, key = { it.uri }) { rom -> RomItem(rom, false, activeCollection != null, cb, iconSize, fill, tags[rom.uri] ?: 0) }
                }
            }
        }
    }

    // ---- dialogs ----
    pendingDelete?.let { ConfirmDelete(it, { vm.deleteRoms(it); pendingDelete = null }, { pendingDelete = null }) }
    rateTarget?.let { t -> RatingDialog(t, { v -> vm.setRating(t.uri, v); rateTarget = null }, { rateTarget = null }) }

    if (showCreate) {
        NameDialog(
            stringResource(R.string.new_collection), "", stringResource(R.string.create),
            onConfirm = { vm.createCollection(it, createFor); showCreate = false; createFor = null },
            onDismiss = { showCreate = false; createFor = null }
        )
    }
    if (renameColl && activeCollection != null) {
        NameDialog(
            stringResource(R.string.rename_collection), activeCollection.name, stringResource(R.string.save),
            onConfirm = { vm.renameCollection(activeCollection.id, it); renameColl = false },
            onDismiss = { renameColl = false }
        )
    }
    if (deleteColl && activeCollection != null) {
        AlertDialog(
            onDismissRequest = { deleteColl = false },
            title = { Text(stringResource(R.string.delete_collection)) },
            text = { Text(stringResource(R.string.confirm_delete_collection)) },
            confirmButton = {
                TextButton(onClick = { vm.deleteCollection(activeCollection.id); deleteColl = false; filterKey = "all" }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteColl = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    addTo?.let { rom ->
        AlertDialog(
            onDismissRequest = { addTo = null },
            title = { Text(stringResource(R.string.add_to_collection)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (collections.isEmpty()) Text(stringResource(R.string.no_collections))
                    collections.forEach { c ->
                        val checked = members[c.id]?.contains(rom.uri) == true
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, { vm.setMembership(c.id, rom.uri, it) })
                            Text(c.name)
                        }
                    }
                    TextButton(onClick = { createFor = rom; showCreate = true; addTo = null }) {
                        Text(stringResource(R.string.new_collection))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addTo = null }) { Text(stringResource(R.string.done)) } }
        )
    }
}

@Composable
private fun RomItem(rom: Rom, grid: Boolean, inCollection: Boolean, cb: RomCallbacks, iconSize: IconSize, fill: Boolean, tagBits: Int) {
    var menu by remember { mutableStateOf(false) }
    val sub = buildString {
        append(rom.system); append(" • "); append(formatSize(rom.size))
        rom.year?.let { append(" • "); append(it) }
        rom.rating?.let { append(" • ★"); append(it) }
    }
    val subList = rom.genre?.let { "$sub • $it" } ?: sub

    val heart: @Composable () -> Unit = {
        IconButton(onClick = { cb.onFav(rom) }, modifier = Modifier.size(40.dp)) {
            Icon(
                if (rom.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = stringResource(R.string.favorite),
                tint = if (rom.favorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    val menuButton: @Composable () -> Unit = {
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.play)) },
                    leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                    onClick = { menu = false; cb.onPlay(rom) }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.rate)) },
                    leadingIcon = { Icon(Icons.Default.Star, null) },
                    onClick = { menu = false; cb.onRate(rom) }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_to_collection)) },
                    leadingIcon = { Icon(Icons.Default.Add, null) },
                    onClick = { menu = false; cb.onAdd(rom) }
                )
                if (inCollection) DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove_from_collection)) },
                    leadingIcon = { Icon(Icons.Default.Close, null) },
                    onClick = { menu = false; cb.onRemove(rom) }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.show_duplicates)) },
                    leadingIcon = { Icon(Icons.Default.Warning, null) },
                    onClick = { menu = false; cb.onDupes() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete)) },
                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                    onClick = { menu = false; cb.onDelete(rom) }
                )
            }
        }
    }
    val cover: @Composable (Modifier) -> Unit = { mod ->
        Box(mod, contentAlignment = Alignment.Center) {
            if (rom.coverUri != null) {
                AsyncImage(
                    model = rom.coverUri, contentDescription = null,
                    contentScale = if (fill) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }

    StyledCard(onClick = { cb.onPlay(rom) }) {
        if (grid) {
            Column {
                cover(
                    Modifier.fillMaxWidth().height(iconSize.coverHeight.dp)
                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                        .then(if (fill) Modifier else Modifier.padding(8.dp))
                )
                Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)) {
                    Text(
                        rom.name, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                        style = if (iconSize == IconSize.SMALL) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
                    )
                    Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.height(20.dp)) { TagBadges(tagBits) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { heart(); menuButton() }
                }
            }
        } else {
            Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                cover(Modifier.size(iconSize.listThumb.dp).clip(RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(rom.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subList, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TagBadges(tagBits)
                }
                heart(); menuButton()
            }
        }
    }
}

@Composable
internal fun RatingDialog(rom: Rom, onRate: (Int?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rate_title)) },
        text = {
            Column {
                Text(rom.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row {
                    for (i in 1..5) {
                        IconButton(onClick = { onRate(i) }) {
                            Icon(
                                Icons.Default.Star, contentDescription = stringResource(R.string.stars, i),
                                tint = if ((rom.rating ?: 0) >= i) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            if (rom.rating != null) TextButton(onClick = { onRate(null) }) { Text(stringResource(R.string.rate_remove)) }
        }
    )
}

@Composable
private fun TagBadge(text: String) {
    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

@Composable
private fun TagBadges(bits: Int) {
    if (bits == 0) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
        if (bits.hasAny(RomTags.PT_FAN)) TagBadge("PT-BR") else if (bits.hasAny(RomTags.PT_OFFICIAL)) TagBadge("PT")
        if (bits.hasAny(RomTags.HACK)) TagBadge("HACK") else if (bits.hasAny(RomTags.MODIFIED)) TagBadge("MOD")
        if (bits.hasAny(RomTags.REMASTER)) TagBadge("DEF")
    }
}

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                label = { Text(stringResource(R.string.collection_name)) }
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
