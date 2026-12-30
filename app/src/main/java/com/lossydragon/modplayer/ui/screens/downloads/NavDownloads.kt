package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.lossydragon.modplayer.BuildConfig
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.discoveryArtist
import com.lossydragon.modplayer.model.sampleSeed
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.ui.activityViewModel
import com.lossydragon.modplayer.ui.components.collectPref
import com.lossydragon.modplayer.ui.components.rememberAppPreferences
import com.lossydragon.modplayer.ui.screens.downloads.screen.DownloadHistoryScreen
import com.lossydragon.modplayer.ui.screens.downloads.screen.DownloadModuleScreen
import com.lossydragon.modplayer.ui.screens.downloads.screen.DownloadResultScreen
import com.lossydragon.modplayer.ui.screens.downloads.screen.LocalDuplicatesScreen
import com.lossydragon.modplayer.ui.screens.preferences.section.DemozooKeyDialog
import com.lossydragon.modplayer.ui.screens.preferences.section.ModArchiveKeyDialog
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private sealed interface NavKeyDownload : NavKey {
    @Serializable data object Search : NavKeyDownload

    @Serializable data object History : NavKeyDownload

    @Serializable data object LocalDuplicates : NavKeyDownload

    @Serializable data object Favorites : NavKeyDownload

    @Serializable data object DiscoveryHub : NavKeyDownload

    @Serializable data class Station(
        val station: DiscoveryStation,
        val year: Int?,
        val filter: CatalogueFilter
    ) : NavKeyDownload

    @Serializable data object FavoriteArtists : NavKeyDownload

    @Serializable data class Smart(
        val type: SmartList,
        val seed: com.lossydragon.modplayer.model.Module? = null,
        val year: Int? = null
    ) : NavKeyDownload

    @Serializable data class DemozooArtist(val id: Int, val alias: String) : NavKeyDownload

    @Serializable data class SearchResult(val query: String, val type: SearchType) : NavKeyDownload

    @Serializable data class Artist(val id: Int, val alias: String) : NavKeyDownload

    @Serializable data class Module(val moduleId: Int) : NavKeyDownload

    @Serializable data class Random(
        val type: SearchType,
        val year: Int? = null,
        val filter: CatalogueFilter = CatalogueFilter()
    ) : NavKeyDownload

    @Serializable data class SceneYear(
        val year: Int,
        val filter: CatalogueFilter,
        val source: SearchType = SearchType.SCENE
    ) : NavKeyDownload

    @Serializable data class ModlandArtist(val alias: String) : NavKeyDownload

    @Serializable data class PublicModule(
        val module: com.lossydragon.modplayer.model.Module,
        val year: Int? = null,
        val filter: CatalogueFilter = CatalogueFilter()
    ) : NavKeyDownload
}

@Composable
fun NavDownloads(
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToPlayer: () -> Unit
) {
    val playerViewModel = activityViewModel<PlayerViewModel>()
    // One instance for the whole tab, so leaving the module screen doesn't cancel a download.
    val downloadsViewModel = activityViewModel<DownloadsViewModel>()

    val backStack = rememberNavBackStack(NavKeyDownload.Search)
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val radioStatus by downloadsViewModel.radioStatus.collectAsStateWithLifecycle()
    val availableGenres by downloadsViewModel.availableGenres.collectAsStateWithLifecycle()
    val prefs = rememberAppPreferences()
    val stationPresets by prefs.getRadioPresetsFlow().collectAsStateWithLifecycle(emptyList())
    val offlineCatalogue by prefs.getOfflineCatalogueFlow().collectAsStateWithLifecycle(false)
    var preparingCatalogue by remember { mutableStateOf(false) }
    val favoriteArtists by downloadsViewModel.favoriteArtists.collectAsStateWithLifecycle()
    val listeningSummary by downloadsViewModel.listeningSummary.collectAsStateWithLifecycle()
    var showArchiveDialog by remember { mutableStateOf(false) }
    if (showArchiveDialog) {
        ModArchiveKeyDialog(onDismiss = { showArchiveDialog = false })
    }
    var showDemozooDialog by remember { mutableStateOf(false) }
    if (showDemozooDialog) {
        DemozooKeyDialog(onDismiss = { showDemozooDialog = false })
    }
    val hasDemozooKey by prefs.collectPref(BuildConfig.DEMOZOO_API_KEY.isNotBlank()) {
        getDemozooKeyFlow().map { it.isNotBlank() }
    }
    val hasApiKey by prefs.collectPref(BuildConfig.API_KEY.isNotBlank()) {
        getApiKeyFlow().map { it.isNotBlank() }
    }

    val results: @Composable (ResultRequest) -> Unit = { request ->
        DownloadResultScreen(
            modifier = modifier,
            viewModel = downloadsViewModel,
            request = request,
            onBack = backStack::removeLastOrNull,
            onModuleClick = { module ->
                if (module.downloadRoot != "TheModArchive" ||
                    request == ResultRequest.Favorites || request is ResultRequest.Smart ||
                    request is ResultRequest.Station
                ) {
                    val yearRequest = request as? ResultRequest.SceneYear
                    val stationRequest = request as? ResultRequest.Station
                    backStack.add(
                        NavKeyDownload.PublicModule(
                            module,
                            yearRequest?.year ?: stationRequest?.year,
                            yearRequest?.filter ?: stationRequest?.filter ?: CatalogueFilter(),
                        ),
                    )
                } else {
                    backStack.add(NavKeyDownload.Module(module.id))
                }
            },
            onArtistClick = { id, alias -> backStack.add(NavKeyDownload.Artist(id, alias)) },
            onPlayLoaded = { modules ->
                downloadsViewModel.playDiscoveredList(modules, onNavigateToPlayer) { error ->
                    scope.launch { snackbarHostState.showSnackbar(error) }
                }
            },
        )
    }

    val openArtist: (DiscoveryArtist) -> Unit = { artist ->
        when (artist.source) {
            "Demozoo" -> backStack.add(NavKeyDownload.DemozooArtist(artist.id, artist.alias))
            "Modland" -> backStack.add(NavKeyDownload.ModlandArtist(artist.alias))
            "TheModArchive" -> backStack.add(NavKeyDownload.Artist(artist.id, artist.alias))
            else -> Unit
        }
    }
    val moreByArtist: (Module) -> Unit = { module ->
        module.discoveryArtist()?.let(openArtist)
    }
    val artistRadio: (Module) -> Unit = { module ->
        module.discoveryArtist()?.let { artist ->
            downloadsViewModel.startRadio(
                DiscoveryStation.MIXED,
                null,
                CatalogueFilter(artist = artist.alias),
                onNavigateToPlayer,
            ) { error -> scope.launch { snackbarHostState.showSnackbar(error) } }
        }
    }
    val similar: (Module) -> Unit = { module ->
        val destination = NavKeyDownload.Smart(SmartList.SAMPLE_NAMES, module.sampleSeed())
        if (backStack.lastOrNull() != destination) backStack.add(destination)
    }

    val onlineSimilar: (Module) -> Unit = { module ->
        val destination = NavKeyDownload.Smart(SmartList.ONLINE_SAMPLES, module.sampleSeed())
        if (backStack.lastOrNull() != destination) backStack.add(destination)
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        popTransitionSpec = { fadeIn() togetherWith fadeOut() },
        predictivePopTransitionSpec = { fadeIn() togetherWith fadeOut() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<NavKeyDownload.Search> {
                DownloadSearchScreen(
                    modifier = modifier,
                    hasApiKey = hasApiKey,
                    hasDemozooKey = hasDemozooKey,
                    onConfigureDemozoo = { showDemozooDialog = true },
                    onConfigureModArchive = { showArchiveDialog = true },
                    snackbarHostState = snackbarHostState,
                    onBack = onBack,
                    onSearch = { query, type ->
                        backStack.add(NavKeyDownload.SearchResult(query, type))
                    },
                    onRandom = { backStack.add(NavKeyDownload.Random(it)) },
                    onCatalogueYear = { source, year, filter ->
                        backStack.add(NavKeyDownload.SceneYear(year, filter, source))
                    },
                    onRandomYear = { source, year, filter ->
                        backStack.add(NavKeyDownload.Random(source, year, filter))
                    },
                    onRandomFiltered = { source, year, filter ->
                        backStack.add(NavKeyDownload.Random(source, year, filter))
                    },
                    presets = stationPresets,
                    onSavePreset = { preset -> scope.launch { prefs.saveRadioPreset(preset) } },
                    onDeletePreset = { preset -> scope.launch { prefs.deleteRadioPreset(preset) } },
                    offlineCatalogue = offlineCatalogue,
                    onOfflineCatalogue = { enabled ->
                        scope.launch { prefs.setOfflineCatalogue(enabled) }
                    },
                    preparingCatalogue = preparingCatalogue,
                    onPrepareCatalogue = {
                        scope.launch {
                            preparingCatalogue = true
                            try {
                                val result = downloadsViewModel.prepareOfflineCatalogues()
                                result.fold(
                                    onSuccess = { (count, bytes) ->
                                        snackbarHostState.showSnackbar(
                                            resources.getString(
                                                R.string.discovery_catalogue_saved,
                                                count,
                                                bytes / 1024 / 1024
                                            ),
                                        )
                                    },
                                    onFailure = {
                                        snackbarHostState.showSnackbar(
                                            resources.getString(R.string.download_error_failed),
                                        )
                                    },
                                )
                            } finally {
                                preparingCatalogue = false
                            }
                        }
                    },
                    onFavorites = { backStack.add(NavKeyDownload.Favorites) },
                    onLocalDuplicates = { backStack.add(NavKeyDownload.LocalDuplicates) },
                    onBrowseStation = { station, year, filter ->
                        backStack.add(NavKeyDownload.Station(station, year, filter))
                    },
                    onFavoriteArtists = { backStack.add(NavKeyDownload.FavoriteArtists) },
                    onSmartList = { backStack.add(NavKeyDownload.Smart(it)) },
                    radioStatus = radioStatus,
                    availableGenres = availableGenres,
                    listeningSummary = listeningSummary,
                    onDiscoveryHub = { backStack.add(NavKeyDownload.DiscoveryHub) },
                    onTopYear = { year ->
                        backStack.add(NavKeyDownload.Smart(SmartList.TOP, year = year))
                    },
                    onStartRadio = { station, year, filter ->
                        downloadsViewModel.startRadio(
                            station,
                            year,
                            filter,
                            onNavigateToPlayer,
                        ) { error ->
                            scope.launch { snackbarHostState.showSnackbar(error) }
                        }
                    },
                    onStopRadio = downloadsViewModel::stopRadio,
                    onHistory = { backStack.add(NavKeyDownload.History) },
                    onPublicModule = { backStack.add(NavKeyDownload.PublicModule(it)) },
                )
            }

            entry<NavKeyDownload.DiscoveryHub> {
                DiscoveryHub(
                    vm = downloadsViewModel,
                    onBack = { backStack.removeLastOrNull() },
                    onOpenModule = { module ->
                        if (module.downloadRoot == "TheModArchive" && module.id > 0) {
                            backStack.add(NavKeyDownload.Module(module.id))
                        } else {
                            backStack.add(NavKeyDownload.PublicModule(module))
                        }
                    },
                    onPlayLocal = {
                        playerViewModel.play(it)
                        onNavigateToPlayer()
                    }
                )
            }

            entry<NavKeyDownload.LocalDuplicates> {
                LocalDuplicatesScreen(
                    viewModel = downloadsViewModel,
                    onBack = { backStack.removeLastOrNull() },
                    onPlay = { file ->
                        playerViewModel.play(file)
                        onNavigateToPlayer()
                    },
                    modifier = modifier,
                )
            }

            entry<NavKeyDownload.History> {
                DownloadHistoryScreen(
                    modifier = modifier,
                    viewModel = downloadsViewModel,
                    onBack = { backStack.removeLastOrNull() },
                    onModuleClick = { backStack.add(NavKeyDownload.Module(it)) },
                )
            }

            entry<NavKeyDownload.SearchResult> {
                results(ResultRequest.Search(it.query, it.type))
            }

            entry<NavKeyDownload.Artist> {
                results(ResultRequest.Artist(it.id, it.alias))
            }

            entry<NavKeyDownload.ModlandArtist> {
                results(ResultRequest.ModlandArtist(it.alias))
            }

            entry<NavKeyDownload.DemozooArtist> {
                results(ResultRequest.DemozooArtist(it.id, it.alias))
            }

            entry<NavKeyDownload.Smart> {
                results(ResultRequest.Smart(it.type, it.seed, it.year))
            }

            entry<NavKeyDownload.FavoriteArtists> {
                FavoriteArtistsScreen(
                    artists = favoriteArtists,
                    onOpen = openArtist,
                    onRemove = downloadsViewModel::toggleFavoriteArtist,
                    onBack = { backStack.removeLastOrNull() },
                )
            }

            entry<NavKeyDownload.SceneYear> {
                results(ResultRequest.SceneYear(it.year, it.filter, it.source))
            }

            entry<NavKeyDownload.Station> {
                results(ResultRequest.Station(it.station, it.year, it.filter))
            }

            entry<NavKeyDownload.Favorites> {
                results(ResultRequest.Favorites)
            }

            entry<NavKeyDownload.Random> { key ->
                DownloadModuleScreen(
                    modifier = modifier,
                    viewModel = downloadsViewModel,
                    snackbarHostState = snackbarHostState,
                    moduleId = -1,
                    randomType = key.type,
                    randomYear = key.year,
                    randomFilter = key.filter,
                    onBack = { backStack.removeLastOrNull() },
                    onMoreArtist = moreByArtist,
                    onArtistRadio = artistRadio,
                    onSimilar = similar,
                    onOnlineSimilar = onlineSimilar,
                    onPlay = { file ->
                        playerViewModel.play(file)
                        onNavigateToPlayer()
                    },
                )
            }

            entry<NavKeyDownload.PublicModule> { key ->
                DownloadModuleScreen(
                    modifier = modifier,
                    viewModel = downloadsViewModel,
                    snackbarHostState = snackbarHostState,
                    moduleId = key.module.id,
                    publicModule = key.module,
                    randomYear = key.year,
                    randomFilter = key.filter,
                    onBack = { backStack.removeLastOrNull() },
                    onMoreArtist = moreByArtist,
                    onArtistRadio = artistRadio,
                    onSimilar = similar,
                    onOnlineSimilar = onlineSimilar,
                    onPlay = { file ->
                        playerViewModel.play(file)
                        onNavigateToPlayer()
                    },
                )
            }

            entry<NavKeyDownload.Module> { key ->
                DownloadModuleScreen(
                    modifier = modifier,
                    viewModel = downloadsViewModel,
                    snackbarHostState = snackbarHostState,
                    moduleId = key.moduleId,
                    onBack = { backStack.removeLastOrNull() },
                    onMoreArtist = moreByArtist,
                    onArtistRadio = artistRadio,
                    onSimilar = similar,
                    onOnlineSimilar = onlineSimilar,
                    onPlay = { file ->
                        playerViewModel.play(file)
                        onNavigateToPlayer()
                    },
                )
            }
        }
    )
}
