@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.lossydragon.modplayer.ui.screens.downloads

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.data.PlaylistRepository
import com.lossydragon.modplayer.data.SmartPlaylistStore
import com.lossydragon.modplayer.data.libraryBackupJson
import com.lossydragon.modplayer.data.parseLibraryBackup
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.model.ListeningStats
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.player.TrackDecorations
import com.lossydragon.modplayer.player.localSampleNames
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.components.rememberAppPreferences
import com.lossydragon.modplayer.util.decodeCatalogueText
import com.lossydragon.modplayer.util.formatMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun DiscoveryHub(
    vm: DownloadsViewModel,
    onBack: () -> Unit,
    onOpenModule: (Module) -> Unit,
    onPlayLocal: (ModuleEntity) -> Unit
) {
    val sections = listOf("Charts", "Advanced", "Following", "Samples", "Recap", "Library")
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Discovery & library") },
            navigationIcon = { BackButton(onBack = onBack) }
        )
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val perRow = if (maxWidth >= 600.dp) sections.size else 3
            Column(Modifier.fillMaxSize()) {
                sections.chunked(perRow).forEachIndexed { group, labels ->
                    SingleChoiceSegmentedButtonRow(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    ) {
                        labels.forEachIndexed { i, name ->
                            val index = group * perRow + i
                            SegmentedButton(
                                selected = tab == index,
                                onClick = { tab = index },
                                shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                                icon = {},
                                label = {
                                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (tab) {
                        0 -> ChartPanel(vm, onOpenModule)
                        1 -> AdvancedPanel(vm, onOpenModule)
                        2 -> FollowedPanel(vm, onOpenModule)
                        3 -> SamplePanel(vm, onPlayLocal)
                        4 -> RecapPanel(vm)
                        5 -> LibraryPanel(vm, onPlayLocal)
                    }
                }
            }
        }
    }
}

private data class CatalogueResults(
    val loading: Boolean = false,
    val items: List<Module> = emptyList(),
    val error: String = "",
    val totalPages: Int = 1
)

private suspend fun loadResults(load: suspend () -> List<Module>): CatalogueResults =
    try {
        CatalogueResults(items = load())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CatalogueResults(error = e.message ?: "Catalogue unavailable")
    }

@Composable
private fun CatalogueResultsList(
    results: CatalogueResults?,
    onOpen: (Module) -> Unit,
    modifier: Modifier = Modifier,
    metric: ((Module) -> String)? = null
) {
    if (results == null) return
    LazyColumn(modifier) {
        if (results.loading) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        } else if (results.items.isEmpty()) {
            item {
                Text(
                    results.error.ifBlank { "No results for these filters." },
                    Modifier.padding(12.dp)
                )
            }
        } else {
            items(results.items) { item -> CatalogueResultRow(item, onOpen, metric) }
        }
    }
}

@Composable
private fun CatalogueResultRow(
    item: Module,
    onOpen: (Module) -> Unit,
    metric: ((Module) -> String)?,
    chartMetadataOnly: Boolean = false
) {
    ListItem(
        headlineContent = { Text(decodeCatalogueText(item.songtitle.ifBlank { item.filename })) },
        supportingContent = {
            Text(
                listOf(
                    if (chartMetadataOnly) item.filename else item.artist,
                    item.format.uppercase(),
                    item.date,
                    item.downloadRoot
                ).filter { it.isNotBlank() }.joinToString(" · ")
            )
        },
        trailingContent = if (metric != null) {
            { Text(metric(item)) }
        } else {
            null
        },
        modifier = Modifier.clickable { onOpen(item) }
    )
}

@Composable
internal fun HubChoice(
    label: String,
    options: List<String>,
    selected: String,
    enabled: Boolean = true,
    select: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled, onClick = { expanded = true }) {
            Text("$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        select(item)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ChartPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    val scope = rememberCoroutineScope()
    val sources = listOf("Mod Archive", "Demozoo")
    val archiveMetrics = listOf("Downloads", "Favorites", "Community rating", "Reviewer rating")
    val demozooMetrics = listOf("Competition podium", "Latest releases")
    var source by rememberSaveable { mutableStateOf(sources.first()) }
    val archiveSource = source == sources.first()
    val labels = if (archiveSource) archiveMetrics else demozooMetrics
    var metric by rememberSaveable { mutableStateOf(archiveMetrics.first()) }
    var format by rememberSaveable { mutableStateOf("All") }
    var era by rememberSaveable { mutableStateOf("All") }
    var results by remember { mutableStateOf<CatalogueResults?>(null) }
    var page by remember { mutableIntStateOf(1) }
    val official = archiveSource && metric in archiveMetrics.take(2)
    val loading = results?.loading == true

    fun loadPage(requestedPage: Int) {
        val decade = era.removeSuffix("s").toIntOrNull().takeUnless { official }
        val filter = CatalogueFilter(
            format = format.takeUnless { it == "All" }.orEmpty(),
            fromYear = decade?.coerceAtLeast(1987),
            toYear = decade?.plus(9)
        )
        page = requestedPage
        val totalPages = results?.totalPages ?: 1
        results = CatalogueResults(loading = true, totalPages = totalPages)
        scope.launch {
            results = try {
                if (official || !archiveSource) {
                    val result = if (official) {
                        vm.officialArchiveChart(metric == "Favorites", filter, requestedPage)
                    } else {
                        vm.demozooChart(filter, metric == demozooMetrics.first(), requestedPage)
                    }
                    CatalogueResults(items = result.module, totalPages = result.totalpages)
                } else {
                    val station = if (metric == "Community rating") {
                        DiscoveryStation.COMMUNITY_RATED
                    } else {
                        DiscoveryStation.REVIEWER_RATED
                    }
                    CatalogueResults(items = vm.chart(station, filter))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CatalogueResults(
                    error = e.message ?: "Catalogue unavailable",
                    totalPages = totalPages
                )
            }
        }
    }

    val filters: @Composable () -> Unit = {
        Text("$source charts", style = MaterialTheme.typography.titleLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            sources.forEachIndexed { index, catalogue ->
                SegmentedButton(
                    selected = source == catalogue,
                    enabled = !loading,
                    onClick = {
                        source = catalogue
                        metric = if (catalogue == sources.first()) {
                            archiveMetrics.first()
                        } else {
                            demozooMetrics.first()
                        }
                        results = null
                        page = 1
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, sources.size),
                    label = { Text(catalogue, maxLines = 1) },
                )
            }
        }
        Text(
            when {
                official && metric == "Downloads" -> "Official top 1,000 downloads"
                official -> "Official member favorites"
                archiveSource -> "Sample of rated modules"
                else -> "Competition results and releases (no play/download counters)"
            },
            style = MaterialTheme.typography.bodySmall
        )
        if (official && format != "All") {
            Text(
                "Format filters the current chart page.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val rankLabel = if (archiveSource) "Rank by" else "Browse"
            HubChoice(rankLabel, labels, metric, enabled = !loading) {
                metric = it
                page = 1
                results = null
            }
            HubChoice(
                "Format",
                listOf(
                    "All", "MOD", "XM", "S3M", "IT", "MPTM", "AHX", "HVL",
                    "669", "DMF", "MED", "MO3", "MTM", "OCT", "OKT", "STM"
                ),
                format,
                enabled = !loading
            ) {
                format = it
                page = 1
                results = null
            }
            // The official chart contains no release dates. Never silently discard all rows.
            if (!official) {
                HubChoice(
                    "Era",
                    listOf("All", "1980s", "1990s", "2000s", "2010s", "2020s"),
                    era,
                    enabled = !loading
                ) {
                    era = it
                    page = 1
                    results = null
                }
            }
        }
        Button(enabled = !loading, onClick = { loadPage(1) }) { Text("Load chart") }
    }
    val counter: ((Module) -> String)? = if (archiveSource) {
        { item ->
            when (metric) {
                "Downloads" -> item.hits.toString()
                "Favorites" -> item.favourites.favoured.toString()
                "Community rating" -> item.overallRatings.comment_rating.toString()
                else -> item.overallRatings.review_rating.toString()
            }
        }
    } else {
        null
    }
    val navigation: @Composable () -> Unit = {
        val total = results?.totalPages ?: 1
        if (results != null && (official || !archiveSource) && (total > 1 || page > 1)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                OutlinedButton(enabled = page > 1 && !loading, onClick = { loadPage(page - 1) }) {
                    Text("Previous")
                }
                Text("$page / $total", Modifier.weight(1f))
                OutlinedButton(
                    enabled = page < total && !loading,
                    onClick = { loadPage(page + 1) }
                ) {
                    Text("Next")
                }
            }
        }
    }
    val chartResults = results
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        if (maxWidth >= 600.dp && maxHeight < 500.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    Modifier.weight(0.43f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filters()
                    navigation()
                }
                LazyColumn(Modifier.weight(0.57f).fillMaxHeight()) {
                    if (chartResults?.loading == true) {
                        item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    } else if (chartResults != null && chartResults.items.isEmpty()) {
                        item { Text(chartResults.error.ifBlank { "No results on this page." }) }
                    } else if (chartResults != null) {
                        items(chartResults.items) { item ->
                            CatalogueResultRow(item, onOpen, counter, official)
                        }
                    }
                }
            }
        } else {
            // One scroll container in portrait: headers and first result can no longer clip
            // against the independent half-height panes.
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { filters() }
                }
                item { navigation() }
                if (chartResults?.loading == true) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                } else if (chartResults != null && chartResults.items.isEmpty()) {
                    item { Text(chartResults.error.ifBlank { "No results on this page." }) }
                } else if (chartResults != null) {
                    items(chartResults.items) { item ->
                        CatalogueResultRow(item, onOpen, counter, official)
                    }
                    if (chartResults.items.size > 8) item { navigation() }
                }
            }
        }
    }
}

@Composable
private fun AdvancedPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    var calendar by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        HubSwitch("Filters", "Calendar", calendar) { calendar = it }
        Box(Modifier.weight(1f)) {
            if (calendar) CalendarPanel(vm, onOpen) else AdvancedFiltersPanel(vm, onOpen)
        }
    }
}

@Composable
private fun HubSwitch(
    first: String,
    second: String,
    showSecond: Boolean,
    onSelect: (Boolean) -> Unit
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        listOf(first, second).forEachIndexed { index, label ->
            SegmentedButton(
                selected = showSecond == (index == 1),
                onClick = { onSelect(index == 1) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun CalendarPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    val scope = rememberCoroutineScope()
    val now = remember { java.time.YearMonth.now() }
    var year by rememberSaveable { mutableIntStateOf(now.year) }
    var month by rememberSaveable { mutableIntStateOf(now.monthValue) }
    var results by remember { mutableStateOf<CatalogueResults?>(null) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HubChoice("Year", (now.year downTo 1987).map(Int::toString), year.toString()) {
                year = it.toInt()
                results = null
            }
            HubChoice("Month", (1..12).map(Int::toString), month.toString()) {
                month = it.toInt()
                results = null
            }
        }
        Button(
            enabled = results?.loading != true,
            onClick = {
                val selected = java.time.YearMonth.of(year, month)
                results = CatalogueResults(loading = true)
                scope.launch {
                    val loaded = loadResults { vm.releaseCalendar(selected) }
                    if (selected == java.time.YearMonth.of(year, month)) results = loaded
                }
            }
        ) { Text("Load Demozoo releases") }
        CatalogueResultsList(results, onOpen, Modifier.weight(1f))
    }
}

@Composable
private fun AdvancedFiltersPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf("All") }
    var minChannels by rememberSaveable { mutableStateOf("") }
    var maxChannels by rememberSaveable { mutableStateOf("") }
    var minSeconds by rememberSaveable { mutableStateOf("") }
    var maxSeconds by rememberSaveable { mutableStateOf("") }
    var instruments by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<CatalogueResults?>(null) }
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HubChoice(
                "Format",
                listOf("All", "MOD", "XM", "S3M", "IT", "MPTM", "AHX", "HVL"),
                format
            ) { format = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumericField("Min channels", minChannels, { minChannels = it }, Modifier.weight(1f))
                NumericField("Max channels", maxChannels, { maxChannels = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumericField("Min seconds", minSeconds, { minSeconds = it }, Modifier.weight(1f))
                NumericField("Max seconds", maxSeconds, { maxSeconds = it }, Modifier.weight(1f))
            }
            NumericField("Min instruments", instruments, { instruments = it })
            Text(
                "Unknown metadata is excluded. Duration and instruments " +
                    "are available for previously indexed tracks.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(enabled = results?.loading != true, onClick = {
                val filter = CatalogueFilter(
                    format = format.takeUnless { it == "All" }.orEmpty(),
                    minChannels = minChannels.toIntOrNull() ?: 0,
                    maxChannels = maxChannels.toIntOrNull() ?: 0,
                    minDurationSeconds = minSeconds.toIntOrNull() ?: 0,
                    maxDurationSeconds = maxSeconds.toIntOrNull() ?: 0,
                    minInstruments = instruments.toIntOrNull() ?: 0
                )
                if ((filter.maxChannels > 0 && filter.minChannels > filter.maxChannels) ||
                    (
                        filter.maxDurationSeconds > 0 &&
                            filter.minDurationSeconds > filter.maxDurationSeconds
                        )
                ) {
                    results = CatalogueResults(error = "Minimum cannot exceed maximum.")
                } else {
                    results = CatalogueResults(loading = true)
                    scope.launch { results = loadResults { vm.advancedDiscovery(filter) } }
                }
            }) { Text("Find tracks") }
        }
        if (results != null) {
            CatalogueResultsList(results, onOpen, Modifier.weight(1f)) { item ->
                listOfNotNull(
                    item.channels.takeIf { it > 0 }?.let { "$it CH" },
                    item.durationMs.takeIf { it > 0 }?.toLong()?.formatMs(),
                    item.instrumentCount.takeIf { it > 0 }?.let { "$it INS" }
                ).joinToString(" · ")
            }
        }
    }
}

@Composable
private fun NumericField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value,
        { input -> onChange(input.filter(Char::isDigit).take(6)) },
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
        )
    )
}

@Composable
private fun FollowedPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    var connections by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        HubSwitch("Release feed", "Connections", connections) { connections = it }
        Box(Modifier.weight(1f)) {
            if (connections) {
                ArtistConnectionsPanel(vm.artistGraphTracks(), onOpen)
            } else {
                FollowedFeedPanel(vm, onOpen)
            }
        }
    }
}

@Composable
private fun FollowedFeedPanel(vm: DownloadsViewModel, onOpen: (Module) -> Unit) {
    val scope = rememberCoroutineScope()
    val artists by vm.favoriteArtists.collectAsState()
    var artistKey by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<CatalogueResults?>(null) }
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Followed artists", style = MaterialTheme.typography.titleLarge)
        if (artists.isEmpty()) {
            Text(
                "Follow artists from a track's details to create your release feed."
            )
        }
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(artists.firstOrNull { it.key == artistKey }?.alias ?: "All followed artists")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("All followed artists") },
                    onClick = {
                        artistKey = ""
                        expanded = false
                    }
                )
                artists.forEach { artist ->
                    DropdownMenuItem(
                        text = { Text("${artist.alias} · ${artist.source}") },
                        onClick = {
                            artistKey = artist.key
                            expanded = false
                        }
                    )
                }
            }
        }
        Text(
            "Sorted by available dates; the feed checks up to 12 followed artists.",
            style = MaterialTheme.typography.bodySmall
        )
        Button(enabled = artists.isNotEmpty() && results?.loading != true, onClick = {
            val artist = artists.firstOrNull { it.key == artistKey }
            results = CatalogueResults(loading = true)
            scope.launch {
                results =
                    loadResults {
                        if (artist == null) vm.followedReleases() else vm.artistTimeline(artist)
                    }
            }
        }) { Text(if (artistKey.isEmpty()) "Refresh release feed" else "Artist timeline") }
        CatalogueResultsList(results, onOpen, Modifier.weight(1f))
    }
}

private data class LocalSampleGroup(val file: ModuleEntity, val names: List<String>)

@Composable
private fun SamplePanel(vm: DownloadsViewModel, onPlayLocal: (ModuleEntity) -> Unit) {
    val context = LocalContext.current
    val files by produceState<List<ModuleEntity>?>(null) {
        value =
            vm.indexedFiles().filter {
                it.fileExtension.lowercase().trimStart('.') in setOf("mod", "xm", "s3m", "it")
            }
                .sortedBy { it.filename.lowercase() }
    }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val groups by produceState<List<LocalSampleGroup>?>(null, files, page) {
        value = null
        val selected = files ?: return@produceState
        value = withContext(Dispatchers.IO) {
            selected.drop(page * 40).take(40).mapNotNull { file ->
                val names = runCatching {
                    context.contentResolver.openInputStream(file.uri)?.use(::localSampleNames)
                }.getOrNull().orEmpty()
                if (names.isEmpty()) null else LocalSampleGroup(file, names)
            }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Local sample library", style = MaterialTheme.typography.titleLarge)
        Text(
            "Named instruments and samples from indexed MOD, XM, S3M and IT files. " +
                "Search the current page.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth(),
            label = { Text("Search sample names") },
            singleLine = true
        )
        val total = files?.size ?: 0
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { page-- }, enabled = page > 0) { Text("Previous") }
            Text(
                "Page ${page + 1} / ${((total + 39) / 40).coerceAtLeast(1)}",
                Modifier.weight(1f).padding(top = 12.dp)
            )
            TextButton(onClick = { page++ }, enabled = (page + 1) * 40 < total) { Text("Next") }
        }
        if (groups == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LazyColumn {
                items(groups.orEmpty()) { group ->
                    val names = group.names.filter { it.contains(query, ignoreCase = true) }
                    if (names.isNotEmpty()) {
                        ListItem(
                            headlineContent = { Text(group.file.name) },
                            supportingContent = { Text(names.joinToString("\n")) },
                            trailingContent = {
                                TextButton(onClick = { onPlayLocal(group.file) }) { Text("Play") }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecapPanel(vm: DownloadsViewModel) {
    val context = LocalContext.current
    val summary by vm.listeningSummary.collectAsState()
    val years = vm.recapYears()
    var year by rememberSaveable { mutableIntStateOf(years.first()) }
    val stats = if (year == summary.year) summary else vm.recap(year)
    val sections = recapSections(stats)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HubChoice("Year", years.map(Int::toString), year.toString()) { year = it.toInt() }
        Text(
            "${stats.starts} playback starts · ${stats.tracks} tracks",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            "Recorded catalogue playback starts, not total listening minutes.",
            style = MaterialTheme.typography.bodySmall
        )
        sections.forEach { (label, entries) ->
            if (entries.isNotEmpty()) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                val max = entries.maxOf { it.second }.coerceAtLeast(1)
                entries.forEach { (name, count) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(name, Modifier.weight(1f))
                        Text(count.toString())
                    }
                    LinearProgressIndicator(
                        progress = { count.toFloat() / max },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Button(onClick = {
            val text = buildString {
                appendLine("Drakmod · ${stats.year}")
                appendLine("${stats.starts} playback starts · ${stats.tracks} tracks")
                sections.forEach { (label, entries) ->
                    if (entries.isNotEmpty()) {
                        appendLine(label)
                        entries.forEach { appendLine("${it.first}: ${it.second}") }
                    }
                }
            }
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    },
                    "Share recap"
                )
            )
        }) { Text("Share recap") }
    }
}

private fun recapSections(stats: ListeningStats) = listOf(
    "Formats" to stats.formats,
    "Artists" to stats.artists,
    "Genres" to stats.genres,
    "Catalogues" to stats.sources,
    "Decades" to stats.decades,
    "Months" to stats.months
)

@Composable
private fun LibraryPanel(vm: DownloadsViewModel, onPlayLocal: (ModuleEntity) -> Unit) {
    var smart by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        HubSwitch("Backup", "Smart lists", smart) { smart = it }
        Box(Modifier.weight(1f)) {
            if (smart) SmartListsPanel(vm, onPlayLocal) else BackupPanel()
        }
    }
}

@Composable
private fun BackupPanel() {
    val context = LocalContext.current
    val prefs = rememberAppPreferences()
    val playlists = koinInject<PlaylistRepository>()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    if (share) LanShareDialog { share = false }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    try {
                        val snapshot = prefs.libraryBackup(playlists.backupSnapshot())
                        withContext(Dispatchers.IO) {
                            val complete = snapshot.copy(
                                smartRules = SmartPlaylistStore(context).all(),
                                decorations = TrackDecorations.backup(context)
                            )
                            val json = libraryBackupJson.encodeToString(complete)
                            require(json.length <= 20 * 1024 * 1024) { "Backup exceeds 20 MiB" }
                            val stream = context.contentResolver.openOutputStream(uri, "wt")
                            stream?.bufferedWriter()?.use {
                                it.write(json)
                            } ?: error("Cannot write backup")
                        }
                        status = "Backup saved"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        status = e.message ?: "Backup failed"
                    } finally {
                        busy = false
                    }
                }
            }
        }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openInputStream(uri)
                        val content = stream?.bufferedReader()?.use { reader ->
                            val buffer = CharArray(8192)
                            buildString {
                                while (true) {
                                    val read = reader.read(buffer)
                                    if (read < 0) break
                                    require(length + read <= 20 * 1024 * 1024) {
                                        "Backup is too large"
                                    }
                                    append(buffer, 0, read)
                                }
                            }
                        } ?: error("Cannot read backup")
                        parseLibraryBackup(content).also {
                            TrackDecorations.validateImages(it.decorations)
                        }
                    }
                    val imported = playlists.restoreSnapshot(snapshot.playlists)
                    prefs.restoreLibrary(snapshot)
                    withContext(Dispatchers.IO) {
                        SmartPlaylistStore(context).restore(snapshot.smartRules)
                        TrackDecorations.restore(context, snapshot.decorations)
                    }
                    status =
                        "Restored · ${imported.playlistsImported} playlists, " +
                        "${imported.skipped} inaccessible entries skipped"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status = e.message ?: "Restore failed"
                } finally {
                    busy = false
                }
            }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FilledTonalButton(
            onClick = { share = true },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Share file on Wi-Fi") }
        Text("Backup & restore", style = MaterialTheme.typography.titleLarge)
        Text(
            "Includes playlists, favorites, followed artists, catalogue history, bookmarks, " +
                "radio presets, smart rules, covers, notes and interface preferences. " +
                "No API keys, signing keys or music files."
        )
        Button(enabled = !busy, onClick = {
            export.launch("drakmod-library.json")
        }) { Text("Export backup") }
        OutlinedButton(
            enabled = !busy,
            onClick = {
                restore.launch(
                    arrayOf("application/json", "text/plain", "application/octet-stream")
                )
            }
        ) { Text("Restore backup") }
        Text(
            "Restoring merges lists and applies backed-up preferences. " +
                "Choose the music folder again if its permission changed.",
            style = MaterialTheme.typography.bodySmall
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotBlank()) Text(status)
    }
}
