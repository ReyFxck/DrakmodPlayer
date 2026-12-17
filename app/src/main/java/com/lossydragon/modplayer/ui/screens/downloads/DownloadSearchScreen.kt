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
import com.lossydragon.modplayer.core.Constants
import com.lossydragon.modplayer.data.CatalogueFilter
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
    onFavorites: () -> Unit = {},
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
    listeningSummary: ListeningStats = ListeningStats()
) {
    val resource = LocalResources.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val currentYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    var year by rememberSaveable { mutableIntStateOf(currentYear) }
    var showYears by remember { mutableStateOf(false) }
    var format by rememberSaveable { mutableStateOf("") }
    var showFormats by remember { mutableStateOf(false) }
    var showGenres by remember { mutableStateOf(false) }
    var customArtist by rememberSaveable { mutableStateOf("") }
    var customGenre by rememberSaveable { mutableStateOf("") }
    var customYearOnly by rememberSaveable { mutableStateOf(false) }
    var maxKiB by rememberSaveable { mutableIntStateOf(0) }
    var podiumOnly by rememberSaveable { mutableStateOf(false) }
    var selectedYearSource by rememberSaveable { mutableStateOf(SearchType.SCENE) }
    val yearSource = if (hasDemozooKey) selectedYearSource else SearchType.SCENE
    val yearStation = if (yearSource == SearchType.DEMOZOO) {
        DiscoveryStation.DEMOZOO
    } else {
        DiscoveryStation.SCENE
    }
    val filter = CatalogueFilter(
        format,
        if (yearSource == SearchType.DEMOZOO) 0 else maxKiB,
        podiumOnly = yearSource == SearchType.DEMOZOO && podiumOnly,
    )
    var showPublicLink by rememberSaveable { mutableStateOf(false) }
    var showExtras by remember { mutableStateOf(false) }
    var showListeningStats by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedType by rememberSaveable { mutableStateOf<SearchType?>(null) }
    val type = selectedType ?: if (hasApiKey) SearchType.TITLE else SearchType.MODLAND
    val isArchive = type == SearchType.TITLE || type == SearchType.ARTIST
    val canSearch = (!isArchive || hasApiKey) && (type != SearchType.DEMOZOO || hasDemozooKey)
    val minQuery = if (type == SearchType.ARTIST) 1 else MIN_QUERY

    if (showPublicLink) {
        PublicModuleLinkDialog(
            onDismiss = { showPublicLink = false },
            onOpen = { module ->
                showPublicLink = false
                onPublicModule(module)
            },
        )
    }

    val submit: () -> Unit = {
        val error = when {
            !canSearch -> R.string.snack_no_api
            query.trim().length < minQuery -> R.string.snack_query_too_short
            else -> null
        }
        if (error == null) {
            focusManager.clearFocus()
            onSearch(query.trim(), type)
        } else {
            scope.launch { snackbarHostState.showSnackbar(resource.getString(error)) }
        }
    }

    if (showListeningStats) {
        AlertDialog(
            onDismissRequest = { showListeningStats = false },
            title = { Text(stringResource(R.string.discovery_stats_title, listeningSummary.year)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.discovery_stats_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        stringResource(
                            R.string.discovery_stats_overview,
                            listeningSummary.starts,
                            listeningSummary.tracks,
                        )
                    )
                    if (listeningSummary.formats.isNotEmpty()) {
                        Text(
                            stringResource(R.string.discovery_format_filter),
                            style = MaterialTheme.typography.titleSmall
                        )
                        listeningSummary.formats.forEach { (name, count) ->
                            Text("$name · $count")
                        }
                    }
                    if (listeningSummary.artists.isNotEmpty()) {
                        Text(
                            stringResource(R.string.discovery_filter_artist),
                            style = MaterialTheme.typography.titleSmall
                        )
                        listeningSummary.artists.forEach { (name, count) ->
                            Text("$name · $count")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showListeningStats = false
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
                        IconButton(onClick = { showExtras = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.discovery_more))
                        }
                        DropdownMenu(
                            expanded = showExtras,
                            onDismissRequest = { showExtras = false },
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            R.string.discovery_stats_title,
                                            listeningSummary.year
                                        )
                                    )
                                },
                                onClick = {
                                    showExtras = false
                                    showListeningStats = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.pref_api_key)) },
                                onClick = {
                                    showExtras = false
                                    onConfigureModArchive()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.search_open_public_archive))
                                },
                                onClick = {
                                    showExtras = false
                                    uriHandler.openUri(Constants.TMA_BASE_URL)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.search_paste_archive_link)) },
                                onClick = {
                                    showExtras = false
                                    showPublicLink = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.discovery_catalogue),
                    style = MaterialTheme.typography.titleMedium,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = type == SearchType.MODLAND,
                        onClick = { selectedType = SearchType.MODLAND },
                        label = { Text(stringResource(R.string.search_source_modland)) },
                    )
                    FilterChip(
                        selected = type == SearchType.SCENE,
                        onClick = { selectedType = SearchType.SCENE },
                        label = { Text(stringResource(R.string.search_source_scene)) },
                    )
                    FilterChip(
                        selected = type == SearchType.DEMOZOO,
                        onClick = { selectedType = SearchType.DEMOZOO },
                        label = { Text("Demozoo") },
                    )
                    FilterChip(
                        selected = isArchive,
                        onClick = { selectedType = SearchType.TITLE },
                        label = { Text(stringResource(R.string.search_source_modarchive)) },
                    )
                }
                if (type == SearchType.DEMOZOO && !hasDemozooKey) {
                    Text(
                        stringResource(R.string.discovery_demozoo_key_help),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onConfigureDemozoo,
                    ) { Text(stringResource(R.string.discovery_demozoo_key)) }
                } else if (isArchive && !hasApiKey) {
                    Text(
                        text = stringResource(R.string.discovery_archive_key_required),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onConfigureModArchive,
                    ) { Text(stringResource(R.string.pref_api_key)) }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { uriHandler.openUri(Constants.TMA_BASE_URL) },
                    ) {
                        Text(stringResource(R.string.search_open_public_archive))
                    }
                } else {
                    if (isArchive) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = type == SearchType.TITLE,
                                onClick = { selectedType = SearchType.TITLE },
                                label = { Text(stringResource(R.string.search_selection_title)) },
                            )
                            FilterChip(
                                selected = type == SearchType.ARTIST,
                                onClick = { selectedType = SearchType.ARTIST },
                                label = { Text(stringResource(R.string.search_selection_artist)) },
                            )
                        }
                    }
                    if (type == SearchType.DEMOZOO) {
                        Text(
                            stringResource(R.string.discovery_demozoo_query_help),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    SearchField(
                        query = query,
                        enabled = true,
                        isError = false,
                        onQueryChange = { query = it },
                        onSubmit = submit,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DiscoverButton(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Search,
                            label = stringResource(R.string.search),
                            enabled = query.trim().length >= minQuery,
                            onClick = submit,
                        )
                        DiscoverButton(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Shuffle,
                            label = stringResource(R.string.random),
                            enabled = true,
                            onClick = {
                                focusManager.clearFocus()
                                onRandom(type)
                            },
                        )
                    }
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onFavorites,
                ) {
                    Icon(Icons.Default.FavoriteBorder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.discovery_favorites))
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onFavoriteArtists,
                ) {
                    Icon(Icons.Default.Person, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.discovery_favorite_artists))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { onSmartList(SmartList.TOP) },
                    ) { Text(stringResource(R.string.discovery_top)) }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { onSmartList(SmartList.RECENT) },
                    ) { Text(stringResource(R.string.discovery_recent)) }
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSmartList(SmartList.RECOMMENDED) },
                ) { Text(stringResource(R.string.discovery_recommended)) }
                Text(
                    stringResource(R.string.discovery_stations),
                    style = MaterialTheme.typography.titleMedium,
                )
                RadioProgress(radioStatus)
                if (radioStatus.active) {
                    FilledTonalButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onStopRadio,
                    ) { Text(stringResource(R.string.discovery_stop_radio)) }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val stations = listOf(
                            DiscoveryStation.MIXED to stringResource(
                                R.string.discovery_mixed_radio
                            ),
                            DiscoveryStation.RECOMMENDED to
                                stringResource(R.string.discovery_recommended),
                            DiscoveryStation.MODLAND to "Modland",
                            DiscoveryStation.MODARCHIVE to "ModArchive",
                            DiscoveryStation.DEMOZOO to "Demozoo",
                            DiscoveryStation.FAVORITES to
                                stringResource(R.string.discovery_favorites),
                            DiscoveryStation.TOP to stringResource(R.string.discovery_top),
                            DiscoveryStation.RECENT to stringResource(R.string.discovery_recent),
                        )
                        for ((station, name) in stations) {
                            val enabled = when (station) {
                                DiscoveryStation.MODARCHIVE -> hasApiKey
                                DiscoveryStation.DEMOZOO -> hasDemozooKey
                                else -> true
                            }
                            OutlinedButton(
                                enabled = enabled,
                                onClick = { onStartRadio(station, null, CatalogueFilter()) },
                            ) { Text(name) }
                        }
                    }
                }

                if (!radioStatus.active && availableGenres.isNotEmpty()) {
                    Box {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { showGenres = true },
                        ) { Text(stringResource(R.string.discovery_local_genres)) }
                        DropdownMenu(
                            expanded = showGenres,
                            onDismissRequest = { showGenres = false },
                            modifier = Modifier.heightIn(max = 320.dp),
                        ) {
                            availableGenres.forEach { genre ->
                                DropdownMenuItem(
                                    text = { Text(genre) },
                                    onClick = {
                                        showGenres = false
                                        onStartRadio(
                                            DiscoveryStation.LOCAL_GENRE,
                                            null,
                                            CatalogueFilter(genre = genre),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.discovery_by_year),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = stringResource(
                                if (yearSource == SearchType.DEMOZOO) {
                                    R.string.discovery_demozoo_year_explanation
                                } else {
                                    R.string.discovery_year_explanation
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (hasDemozooKey) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = yearSource == SearchType.SCENE,
                                    onClick = { selectedYearSource = SearchType.SCENE },
                                    label = { Text("Scene.org") },
                                )
                                FilterChip(
                                    selected = yearSource == SearchType.DEMOZOO,
                                    onClick = { selectedYearSource = SearchType.DEMOZOO },
                                    label = { Text("Demozoo") },
                                )
                            }
                        }
                        Box {
                            OutlinedButton(onClick = { showYears = true }) {
                                Text(year.toString())
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = showYears,
                                onDismissRequest = { showYears = false },
                                modifier = Modifier.heightIn(max = 340.dp),
                            ) {
                                for (option in currentYear downTo 1987) {
                                    DropdownMenuItem(
                                        text = { Text(option.toString()) },
                                        onClick = {
                                            year = option
                                            showYears = false
                                        },
                                    )
                                }
                            }
                        }
                        Text(
                            stringResource(R.string.discovery_format_filter),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        val commonFormats =
                            listOf("", "MOD", "XM", "S3M", "IT", "MPTM", "AHX", "HVL")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (option in commonFormats) {
                                FilterChip(
                                    selected = format == option,
                                    onClick = { format = option },
                                    label = {
                                        Text(
                                            option.ifBlank {
                                                stringResource(R.string.discovery_any)
                                            },
                                        )
                                    },
                                )
                            }
                            Box {
                                FilterChip(
                                    selected = format !in commonFormats,
                                    onClick = { showFormats = true },
                                    label = {
                                        Text(
                                            if (format !in commonFormats) {
                                                format
                                            } else {
                                                stringResource(R.string.discovery_other_formats)
                                            },
                                        )
                                    },
                                    trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
                                )
                                DropdownMenu(
                                    expanded = showFormats,
                                    onDismissRequest = { showFormats = false },
                                    modifier = Modifier.heightIn(max = 340.dp),
                                ) {
                                    trackerExtensions.map { it.uppercase() }
                                        .filterNot {
                                            it in commonFormats
                                        }.sorted().forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(option) },
                                                onClick = {
                                                    format = option
                                                    showFormats = false
                                                },
                                            )
                                        }
                                }
                            }
                        }
                        if (yearSource == SearchType.SCENE) {
                            Text(
                                stringResource(R.string.discovery_size_filter),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (option in listOf(0, 256, 1024, 5120)) {
                                    FilterChip(
                                        selected = maxKiB == option,
                                        onClick = { maxKiB = option },
                                        label = {
                                            Text(
                                                when (option) {
                                                    0 -> stringResource(R.string.discovery_any)
                                                    256 -> "256 KB"
                                                    1024 -> "1 MB"
                                                    else -> "5 MB"
                                                },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        if (yearSource == SearchType.DEMOZOO) {
                            FilterChip(
                                selected = podiumOnly,
                                onClick = { podiumOnly = !podiumOnly },
                                label = { Text(stringResource(R.string.discovery_podium)) },
                            )
                        }
                        if (yearSource == SearchType.SCENE && maxKiB == 0) {
                            Text(
                                stringResource(R.string.discovery_size_limit),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DiscoverButton(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.LibraryMusic,
                                label = stringResource(R.string.discovery_tracks),
                                enabled = true,
                                onClick = {
                                    focusManager.clearFocus()
                                    onCatalogueYear(yearSource, year, filter)
                                },
                            )
                            DiscoverButton(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Shuffle,
                                label = stringResource(R.string.random),
                                enabled = true,
                                onClick = {
                                    focusManager.clearFocus()
                                    onRandomYear(yearSource, year, filter)
                                },
                            )
                        }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onTopYear(year) },
                        ) { Text(stringResource(R.string.discovery_top_year, year)) }
                        if (!radioStatus.active) {
                            Text(
                                stringResource(R.string.discovery_custom_radio),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            OutlinedTextField(
                                value = customArtist,
                                onValueChange = { customArtist = it.take(100) },
                                label = { Text(stringResource(R.string.discovery_filter_artist)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = customGenre,
                                onValueChange = { customGenre = it.take(100) },
                                label = { Text(stringResource(R.string.discovery_filter_genre)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            FilterChip(
                                selected = customYearOnly,
                                onClick = { customYearOnly = !customYearOnly },
                                label = {
                                    Text(stringResource(R.string.discovery_filter_year_only, year))
                                },
                            )
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartRadio(
                                        DiscoveryStation.MIXED,
                                        year.takeIf { customYearOnly },
                                        CatalogueFilter(
                                            format = format,
                                            maxKiB = maxKiB,
                                            genre = customGenre.trim(),
                                            artist = customArtist.trim(),
                                        ),
                                    )
                                },
                            ) { Text(stringResource(R.string.discovery_mixed_radio)) }
                            Text(
                                stringResource(R.string.discovery_custom_radio_hint),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        RadioProgress(radioStatus)
                        if (radioStatus.active) {
                            FilledTonalButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = onStopRadio,
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.discovery_stop_radio))
                            }
                        } else {
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartRadio(yearStation, year, filter)
                                },
                            ) {
                                Icon(Icons.Default.Radio, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.discovery_radio_year, year))
                            }
                            val decade = year / 10 * 10
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartRadio(
                                        yearStation,
                                        null,
                                        filter.copy(fromYear = decade, toYear = decade + 9),
                                    )
                                },
                            ) {
                                Text(stringResource(R.string.discovery_radio_decade, decade))
                            }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartRadio(yearStation, null, filter)
                                },
                            ) {
                                Text(stringResource(R.string.discovery_radio_all))
                            }
                        }
                    }
                }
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
                Text(stringResource(R.string.search_public_link_help))
                Spacer(Modifier.height(12.dp))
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
