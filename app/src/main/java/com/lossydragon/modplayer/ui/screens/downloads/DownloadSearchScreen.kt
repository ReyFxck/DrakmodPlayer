package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.data.RadioPreset
import com.lossydragon.modplayer.data.publicModArchiveLink
import com.lossydragon.modplayer.data.trackerExtensions
import com.lossydragon.modplayer.model.ListeningStats
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.player.RadioPhase
import com.lossydragon.modplayer.player.RadioStatus
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.theme.AppTheme
import kotlinx.coroutines.launch

private const val MIN_QUERY = 3

@Composable
fun DownloadSearchScreen(
    hasApiKey: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSearch: (String, SearchType) -> Unit,
    onRandom: (SearchType) -> Unit,
    modifier: Modifier = Modifier,
    onHistory: () -> Unit,
    onPublicModule: (Module) -> Unit = {},
    onCatalogueYear: (SearchType, Int, CatalogueFilter) -> Unit = { _, _, _ -> },
    onRandomYear: (SearchType, Int, CatalogueFilter) -> Unit = { _, _, _ -> },
    onRandomFiltered: (SearchType, Int?, CatalogueFilter) -> Unit = { type, year, filter ->
        if (year == null) onRandom(type) else onRandomYear(type, year, filter)
    },
    onFavorites: () -> Unit = {},
    presets: List<RadioPreset> = emptyList(),
    onSavePreset: (RadioPreset) -> Unit = {},
    onDeletePreset: (RadioPreset) -> Unit = {},
    offlineCatalogue: Boolean = false,
    onOfflineCatalogue: (Boolean) -> Unit = {},
    preparingCatalogue: Boolean = false,
    onPrepareCatalogue: () -> Unit = {},
    radioStatus: RadioStatus = RadioStatus(),
    onStartRadio: (DiscoveryStation, Int?, CatalogueFilter) -> Unit = { _, _, _ -> },
    onStopRadio: () -> Unit = {},
    hasDemozooKey: Boolean = false,
    onConfigureDemozoo: () -> Unit = {},
    onConfigureModArchive: () -> Unit = {},
    onFavoriteArtists: () -> Unit = {},
    onSmartList: (SmartList) -> Unit = {},
    availableGenres: List<String> = emptyList(),
    onTopYear: (Int) -> Unit = {},
    onLocalDuplicates: () -> Unit = {},
    onBrowseStation: (DiscoveryStation, Int?, CatalogueFilter) -> Unit = { _, _, _ -> },
    listeningSummary: ListeningStats = ListeningStats(),
    onDiscoveryHub: () -> Unit = {}
) {
    val resource = LocalResources.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val currentYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var source by rememberSaveable { mutableStateOf(SearchType.ALL) }
    var station by rememberSaveable { mutableStateOf(DiscoveryStation.MIXED) }
    var query by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableIntStateOf(0) }
    var format by rememberSaveable { mutableStateOf("") }
    var maxKiB by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf("") }
    var artist by rememberSaveable { mutableStateOf("") }
    var podium by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showLink by rememberSaveable { mutableStateOf(false) }
    var stats by rememberSaveable { mutableStateOf(false) }
    var showPresets by rememberSaveable { mutableStateOf(false) }
    var savePreset by rememberSaveable { mutableStateOf(false) }
    var presetName by rememberSaveable { mutableStateOf("") }
    val archive = source == SearchType.ARTIST || source == SearchType.TITLE
    val configureKey = if (archive) onConfigureModArchive else onConfigureDemozoo
    val canSearch = (!archive || hasApiKey) && (source != SearchType.DEMOZOO || hasDemozooKey)
    val randomType = when (station) {
        DiscoveryStation.SCENE -> SearchType.SCENE
        DiscoveryStation.MODLAND -> SearchType.MODLAND
        DiscoveryStation.MODARCHIVE -> SearchType.TITLE
        DiscoveryStation.DEMOZOO -> SearchType.DEMOZOO
        DiscoveryStation.MIXED -> SearchType.ALL
        else -> null
    }
    val stationAvailable = when (station) {
        DiscoveryStation.MODARCHIVE,
        DiscoveryStation.COMMUNITY_RATED,
        DiscoveryStation.REVIEWER_RATED,
        DiscoveryStation.POPULAR_RATED,
        DiscoveryStation.FAVORITED_RATED -> hasApiKey

        DiscoveryStation.DEMOZOO,
        DiscoveryStation.COMPETITIONS,
        DiscoveryStation.NEW_RELEASES -> hasDemozooKey

        else -> true
    }
    val yearValue = year.takeIf { it > 0 }
    val decade = (-year).takeIf { year < 0 }
    val filter = CatalogueFilter(
        format = format,
        maxKiB = if (station in
            setOf(
                DiscoveryStation.DEMOZOO,
                DiscoveryStation.COMPETITIONS,
                DiscoveryStation.NEW_RELEASES
            )
        ) {
            0
        } else {
            maxKiB
        },
        fromYear = yearValue ?: decade?.coerceAtLeast(1987),
        toYear = yearValue ?: decade?.plus(9)?.coerceAtMost(currentYear),
        podiumOnly =
            station == DiscoveryStation.COMPETITIONS ||
                (station == DiscoveryStation.DEMOZOO && podium),
        genre = genre.trim(),
        artist = artist.trim(),
    )
    if (savePreset) {
        AlertDialog(
            onDismissRequest = { savePreset = false },
            title = { Text(stringResource(R.string.discovery_save_station)) },
            text = {
                OutlinedTextField(
                    presetName,
                    { presetName = it.take(80) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = presetName.isNotBlank(),
                    onClick = {
                        onSavePreset(
                            RadioPreset(presetName.trim(), station.name, yearValue, filter)
                        )
                        savePreset = false
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    savePreset = false
                }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (showPresets) {
        AlertDialog(
            onDismissRequest = { showPresets = false },
            title = { Text(stringResource(R.string.discovery_saved_stations)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (presets.isEmpty()) Text(stringResource(R.string.discovery_no_stations))
                    presets.forEach { preset ->
                        val savedStation = DiscoveryStation.entries.firstOrNull {
                            it.name == when (preset.station) {
                                "TOP" -> "COMMUNITY_RATED"
                                "REVIEWED" -> "REVIEWER_RATED"
                                "POPULAR" -> "POPULAR_RATED"
                                "MOST_FAVORITED" -> "FAVORITED_RATED"
                                "RECOMMENDED" -> "RECOMMENDED_ONLINE"
                                else -> preset.station
                            }
                        }
                        if (savedStation != null) {
                            ListItem(
                                headlineContent = { Text(preset.name) },
                                supportingContent = { Text(stationLabel(savedStation)) },
                                trailingContent = {
                                    IconButton(onClick = { onDeletePreset(preset) }) {
                                        Icon(Icons.Default.Delete, stringResource(R.string.delete))
                                    }
                                },
                                modifier = Modifier.clickable {
                                    station = savedStation
                                    year = preset.year ?: preset.filter.fromYear?.let { start ->
                                        if (preset.filter.toYear !=
                                            start
                                        ) {
                                            -(start / 10 * 10)
                                        } else {
                                            start
                                        }
                                    } ?: 0
                                    format = preset.filter.format
                                    maxKiB = preset.filter.maxKiB
                                    genre = preset.filter.genre
                                    artist = preset.filter.artist
                                    podium = preset.filter.podiumOnly
                                    tab = 1
                                    showPresets = false
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showPresets = false
                }) { Text(stringResource(R.string.close)) }
            },
        )
    }
    val submit: () -> Unit = {
        if (canSearch && query.trim().length >= if (source == SearchType.ARTIST) 1 else MIN_QUERY) {
            focus.clearFocus()
            onSearch(query.trim(), source)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    resource.getString(
                        if (canSearch) R.string.snack_query_too_short else R.string.snack_no_api
                    ),
                )
            }
        }
    }
    val any = stringResource(R.string.discovery_any)
    if (showLink) {
        PublicModuleLinkDialog({ showLink = false }) {
            showLink = false
            onPublicModule(it)
        }
    }
    if (stats) {
        AlertDialog(
            onDismissRequest = { stats = false },
            title = { Text(stringResource(R.string.discovery_stats_title, listeningSummary.year)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.discovery_stats_overview,
                            listeningSummary.starts,
                            listeningSummary.tracks
                        )
                    )
                    val sections = listOf(
                        R.string.discovery_stats_formats to listeningSummary.formats,
                        R.string.discovery_stats_artists to listeningSummary.artists,
                        R.string.discovery_stats_genres to listeningSummary.genres,
                        R.string.discovery_stats_sources to listeningSummary.sources,
                        R.string.discovery_stats_decades to listeningSummary.decades,
                        R.string.discovery_stats_months to listeningSummary.months,
                    )
                    sections.forEach { (label, entries) ->
                        if (entries.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                            val max = entries.maxOf { it.second }.coerceAtLeast(1)
                            entries.forEach { (name, count) ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(name, modifier = Modifier.weight(1f))
                                    Text(count.toString())
                                }
                                LinearProgressIndicator(
                                    progress = { count.toFloat() / max.toFloat() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    TextButton(onClick = {
                        stats = false
                        onTopYear(listeningSummary.year)
                    }) {
                        Text(stringResource(R.string.discovery_top_year, listeningSummary.year))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    stats = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.title_download)) },
                navigationIcon = { BackButton(onBack = onBack) },
                actions = {
                    IconButton(onClick = onHistory) {
                        Icon(Icons.Default.History, stringResource(R.string.history))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.discovery_more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Charts & discovery") }, onClick = {
                                menu = false
                                onDiscoveryHub()
                            })
                            DropdownMenuItem(text = { Text("Mod Archive · API") }, onClick = {
                                menu =
                                    false
                                onConfigureModArchive()
                            })
                            DropdownMenuItem(text = { Text("Demozoo · API") }, onClick = {
                                menu =
                                    false
                                onConfigureDemozoo()
                            })
                            DropdownMenuItem(text = {
                                Text(
                                    stringResource(
                                        R.string.discovery_stats_title,
                                        listeningSummary.year
                                    )
                                )
                            }, onClick = {
                                menu =
                                    false
                                stats = true
                            })
                            DropdownMenuItem(text = {
                                Text(stringResource(R.string.search_paste_archive_link))
                            }, onClick = {
                                menu =
                                    false
                                showLink = true
                            })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val tabs = listOf(
                stringResource(R.string.discovery_tab_search),
                stringResource(R.string.search_discover),
                stringResource(R.string.discovery_tab_library),
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = tab == index,
                        onClick = { tab = index },
                        shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> {
                        val sources =
                            listOf(
                                SearchType.ALL,
                                SearchType.MODLAND,
                                SearchType.SCENE,
                                SearchType.TITLE,
                                SearchType.DEMOZOO
                            )
                        CatalogueChoice(
                            label = stringResource(R.string.discovery_catalogue),
                            selected = catalogueLabel(source),
                            options = sources.map { it to catalogueLabel(it) },
                            onSelect = { source = it },
                        )
                        if (archive) {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                listOf(SearchType.TITLE, SearchType.ARTIST).forEachIndexed {
                                        index,
                                        type
                                    ->
                                    SegmentedButton(
                                        selected = source == type,
                                        onClick = { source = type },
                                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                                        label = {
                                            Text(
                                                stringResource(
                                                    if (type ==
                                                        SearchType.TITLE
                                                    ) {
                                                        R.string.search_selection_title
                                                    } else {
                                                        R.string.search_selection_artist
                                                    }
                                                )
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        SearchField(query, canSearch, false, { query = it }, submit)
                        if (canSearch) {
                            Button(
                                onClick = submit,
                                modifier = Modifier.fillMaxWidth(),
                                enabled =
                                    query.trim().length >=
                                        if (source == SearchType.ARTIST) 1 else MIN_QUERY
                            ) {
                                Text(stringResource(R.string.discovery_tab_search))
                            }
                        } else {
                            Button(
                                onClick = configureKey,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.discovery_configure_key))
                            }
                        }
                    }

                    1 -> {
                        FilledTonalButton(
                            onClick = onDiscoveryHub,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Charts & discovery")
                        }
                        CatalogueChoice(
                            label = stringResource(R.string.discovery_catalogue),
                            selected = stationLabel(station),
                            options = DiscoveryStation.entries.filterNot {
                                it ==
                                    DiscoveryStation.TOP
                            }.map { it to stationLabel(it) },
                            onSelect = {
                                station = it
                                year = 0
                                maxKiB = 0
                                format = ""
                                artist = ""
                                genre = ""
                                podium = false
                            },
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (station != DiscoveryStation.MODLAND) {
                                CatalogueChoice(
                                    label = stringResource(R.string.discovery_year),
                                    selected =
                                        yearValue?.toString() ?: decade?.let { "${it}s" } ?: any,
                                    options = listOf(0 to any) +
                                        ((currentYear / 10 * 10) downTo 1980 step 10)
                                            .map { -it to "${it}s" } +
                                        (currentYear downTo 1987).map { it to it.toString() },
                                    onSelect = { year = it },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            CatalogueChoice(
                                label = stringResource(R.string.discovery_format_filter),
                                selected = format.ifBlank { any },
                                options =
                                    listOf("" to any) +
                                        trackerExtensions.sorted().map {
                                            it.uppercase() to
                                                it.uppercase()
                                        },
                                onSelect = { format = it },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TextButton(onClick = { showFilters = !showFilters }) {
                            Icon(Icons.Default.Tune, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.discovery_filters))
                        }
                        if (showFilters) {
                            if (station !in
                                setOf(
                                    DiscoveryStation.DEMOZOO,
                                    DiscoveryStation.COMPETITIONS,
                                    DiscoveryStation.NEW_RELEASES
                                )
                            ) {
                                CatalogueChoice(
                                    label = stringResource(R.string.discovery_size_filter),
                                    selected = if (maxKiB == 0) any else "$maxKiB KiB",
                                    options = listOf(
                                        0 to any,
                                        256 to "256 KiB",
                                        1024 to "1 MiB",
                                        5120 to "5 MiB"
                                    ),
                                    onSelect = { maxKiB = it },
                                )
                            }
                            OutlinedTextField(artist, {
                                artist = it
                            }, label = {
                                Text(stringResource(R.string.discovery_filter_artist))
                            }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            if (availableGenres.isNotEmpty() && station !in setOf(
                                    DiscoveryStation.SCENE,
                                    DiscoveryStation.MODLAND,
                                    DiscoveryStation.DEMOZOO,
                                    DiscoveryStation.NEW_RELEASES,
                                    DiscoveryStation.COMPETITIONS
                                )
                            ) {
                                CatalogueChoice(
                                    label = stringResource(R.string.discovery_filter_genre),
                                    selected = genre.ifBlank { any },
                                    options = listOf("" to any) + availableGenres.map { it to it },
                                    onSelect = { genre = it },
                                )
                            }
                            if (station == DiscoveryStation.DEMOZOO) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(podium, { podium = it })
                                    Text(stringResource(R.string.discovery_podium))
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = {
                                presetName = ""
                                savePreset = true
                            }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.discovery_save_station))
                            }
                            OutlinedButton(onClick = {
                                showPresets = true
                            }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.discovery_saved_stations))
                            }
                        }
                        if (!stationAvailable) {
                            Button(
                                onClick = if (station in
                                    setOf(
                                        DiscoveryStation.MODARCHIVE,
                                        DiscoveryStation.COMMUNITY_RATED,
                                        DiscoveryStation.REVIEWER_RATED,
                                        DiscoveryStation.POPULAR_RATED,
                                        DiscoveryStation.FAVORITED_RATED
                                    )
                                ) {
                                    onConfigureModArchive
                                } else {
                                    onConfigureDemozoo
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.discovery_configure_key))
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DiscoverButton(
                                    Icons.Default.LibraryMusic,
                                    stringResource(R.string.discovery_tracks),
                                    true,
                                    {
                                        if (yearValue != null &&
                                            randomType in
                                            setOf(SearchType.SCENE, SearchType.DEMOZOO)
                                        ) {
                                            onCatalogueYear(
                                                requireNotNull(randomType),
                                                yearValue,
                                                filter
                                            )
                                        } else {
                                            onBrowseStation(station, yearValue, filter)
                                        }
                                    },
                                    Modifier.weight(1f),
                                )
                                if (randomType != null) {
                                    DiscoverButton(
                                        Icons.Default.Shuffle,
                                        stringResource(R.string.random),
                                        true,
                                        { onRandomFiltered(randomType, yearValue, filter) },
                                        Modifier.weight(1f),
                                    )
                                }
                            }
                            Button(onClick = {
                                onStartRadio(station, yearValue, filter)
                            }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Radio, null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(
                                        if (radioStatus.active) {
                                            R.string.discovery_change_radio
                                        } else {
                                            R.string.discovery_start_radio
                                        }
                                    )
                                )
                            }
                        }
                    }

                    else -> {
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                ListItem(
                                    headlineContent = {
                                        Text(stringResource(R.string.discovery_offline_search))
                                    },
                                    supportingContent = { Text("Scene.org · Modland") },
                                    trailingContent = {
                                        Switch(offlineCatalogue, onOfflineCatalogue)
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent
                                    ),
                                )
                                FilledTonalButton(
                                    onClick = onPrepareCatalogue,
                                    enabled = !preparingCatalogue,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.discovery_cache_catalogues)) }
                                if (preparingCatalogue) {
                                    LinearProgressIndicator(
                                        Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                        val items = listOf(
                            Triple(
                                R.string.discovery_favorites,
                                Icons.Default.Favorite,
                                onFavorites
                            ),
                            Triple(
                                R.string.discovery_favorite_artists,
                                Icons.Default.Person,
                                onFavoriteArtists
                            ),
                            Triple(R.string.discovery_recent, Icons.Default.History, {
                                onSmartList(SmartList.RECENT)
                            }),
                            Triple(R.string.discovery_recommended, Icons.Default.AutoAwesome, {
                                onSmartList(SmartList.RECOMMENDED)
                            }),
                            Triple(R.string.discovery_unplayed, Icons.Default.LibraryMusic, {
                                onSmartList(SmartList.UNPLAYED)
                            }),
                            Triple(R.string.discovery_rediscover, Icons.Default.History, {
                                onSmartList(SmartList.REDISCOVER)
                            }),
                            Triple(R.string.discovery_duplicates, Icons.Default.ContentCopy, {
                                onSmartList(SmartList.DUPLICATES)
                            }),
                            Triple(
                                R.string.discovery_local_duplicates,
                                Icons.Default.Folder,
                                onLocalDuplicates
                            ),
                        )
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column {
                                items.forEachIndexed { index, (label, icon, action) ->
                                    if (index > 0) HorizontalDivider()
                                    ListItem(
                                        headlineContent = { Text(stringResource(label)) },
                                        leadingContent = { Icon(icon, null) },
                                        modifier = Modifier.clickable(onClick = action),
                                        colors = ListItemDefaults.colors(
                                            containerColor = Color.Transparent
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                if (radioStatus.active) {
                    FilledTonalButton(onClick = onStopRadio, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Stop, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.discovery_stop_radio))
                    }
                }
                RadioProgress(radioStatus)
            }
        }
    }
}

@Composable
private fun catalogueLabel(type: SearchType): String = when (type) {
    SearchType.MODLAND -> "Modland"
    SearchType.SCENE -> "Scene.org"
    SearchType.DEMOZOO -> "Demozoo"
    SearchType.ALL -> stringResource(R.string.discovery_all_catalogues)
    else -> "Mod Archive"
}

@Composable
private fun stationLabel(station: DiscoveryStation): String = stringResource(stationTitle(station))

@Composable
private fun <T> CatalogueChoice(
    label: String,
    selected: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(selected, maxLines = 1)
            }
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    expanded = false
                    onSelect(value)
                })
            }
        }
    }
}

@Composable
private fun RadioProgress(status: RadioStatus) {
    val label = when (status.phase) {
        RadioPhase.IDLE, RadioPhase.ACTIVE -> return

        RadioPhase.CATALOGUE -> stringResource(R.string.discovery_radio_catalogue)

        RadioPhase.DOWNLOAD -> stringResource(
            R.string.discovery_radio_download,
            status.title,
            status.attempt,
        )

        RadioPhase.STARTING -> stringResource(R.string.discovery_radio_starting, status.title)

        RadioPhase.ERROR -> stringResource(R.string.discovery_radio_error, status.error)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (status.active) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (status.phase == RadioPhase.ERROR) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun PublicModuleLinkDialog(onDismiss: () -> Unit, onOpen: (Module) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val module = remember(input) { publicModArchiveLink(input) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_paste_archive_link)) },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.search_public_link_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    isError = input.isNotBlank() && module == null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { module?.let(onOpen) }, enabled = module != null) {
                Text(stringResource(R.string.search_public_link_open))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Pill-shaped filled search input, matching the M3 Expressive search bar look. */
@Composable
private fun SearchField(
    query: String,
    enabled: Boolean,
    isError: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    TextField(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            errorContainerColor = container,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        enabled = enabled,
        value = query,
        onValueChange = onQueryChange,
        isError = isError,
        singleLine = true,
        placeholder = { Text(text = stringResource(R.string.search_placeholder)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    content = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.desc_search_clear),
                        )
                    }
                )
            }
        } else {
            null
        },
        supportingText = if (isError) {
            { Text(text = stringResource(R.string.snack_query_too_short)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
    )
}

/** Medium tonal button. */
@Composable
private fun DiscoverButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val height = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        modifier = modifier.heightIn(min = height),
        onClick = onClick,
        shape = ButtonDefaults.shapesFor(height).shape,
        enabled = enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true),
        content = {
            Icon(
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
                imageVector = icon,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
            Text(
                text = label,
                style = ButtonDefaults.textStyleFor(height),
                maxLines = 1,
            )
        }
    )
}

@Preview
@Composable
private fun Preview_NoApiKey() {
    AppTheme {
        DownloadSearchScreen(
            hasApiKey = false,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSearch = { _, _ -> },
            onRandom = {},
            onHistory = {},
        )
    }
}

@Preview
@Composable
private fun Preview() {
    AppTheme {
        DownloadSearchScreen(
            hasApiKey = true,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSearch = { _, _ -> },
            onRandom = {},
            onHistory = {},
        )
    }
}
