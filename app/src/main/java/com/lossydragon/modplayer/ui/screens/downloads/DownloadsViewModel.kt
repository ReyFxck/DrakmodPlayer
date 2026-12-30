package com.lossydragon.modplayer.ui.screens.downloads

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.*
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.data.DemozooService
import com.lossydragon.modplayer.data.DownloadHistoryRepository
import com.lossydragon.modplayer.data.ModArchiveService
import com.lossydragon.modplayer.data.ModuleRepository
import com.lossydragon.modplayer.data.OnlineModuleCache
import com.lossydragon.modplayer.data.PublicModuleCatalog
import com.lossydragon.modplayer.data.ResultPagingSource
import com.lossydragon.modplayer.data.SafDataSource
import com.lossydragon.modplayer.data.unsupportedModuleMessage
import com.lossydragon.modplayer.data.withModuleResponse
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.db.entity.DownloadHistoryEntity
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.model.ArtistResult
import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.model.DiscoveryPlay
import com.lossydragon.modplayer.model.ListeningStats
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.ResultItem
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.model.TypeResult
import com.lossydragon.modplayer.model.discoveryDuplicates
import com.lossydragon.modplayer.model.discoveryKey
import com.lossydragon.modplayer.model.listeningStats
import com.lossydragon.modplayer.model.newRecommendations
import com.lossydragon.modplayer.model.recommendedModules
import com.lossydragon.modplayer.model.rediscoverTracks
import com.lossydragon.modplayer.model.relatedSamples
import com.lossydragon.modplayer.model.unplayedFavorites
import com.lossydragon.modplayer.player.DiscoveryListeningHistory
import com.lossydragon.modplayer.player.DiscoveryRadio
import com.lossydragon.modplayer.player.ModPlayer
import com.lossydragon.modplayer.player.RadioStatus
import com.lossydragon.modplayer.player.interleaveRadioSources
import com.lossydragon.modplayer.util.UiText
import com.lossydragon.renderer.model.ModInfo
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

enum class SearchType { ARTIST, TITLE, MODLAND, SCENE, DEMOZOO, ALL }

enum class DiscoveryStation {
    SCENE,
    MODLAND,
    MODARCHIVE,
    DEMOZOO,
    FAVORITES,
    TOP,
    RECENT,
    LOCAL_GENRE,
    MIXED,
    RECOMMENDED,
    REVIEWED,
    POPULAR,
    MOST_FAVORITED,
    COMPETITIONS,
    NEW_RELEASES,
    UNPLAYED,
    REDISCOVER
}

@StringRes
internal fun stationTitle(station: DiscoveryStation): Int = when (station) {
    DiscoveryStation.TOP -> R.string.discovery_catalogue_top
    DiscoveryStation.REVIEWED -> R.string.discovery_reviewed
    DiscoveryStation.POPULAR -> R.string.discovery_popular_rated
    DiscoveryStation.MOST_FAVORITED -> R.string.discovery_favorited_rated
    DiscoveryStation.COMPETITIONS -> R.string.discovery_competitions
    DiscoveryStation.NEW_RELEASES -> R.string.discovery_new_releases
    DiscoveryStation.UNPLAYED -> R.string.discovery_unplayed
    DiscoveryStation.REDISCOVER -> R.string.discovery_rediscover
    DiscoveryStation.FAVORITES -> R.string.discovery_favorites
    DiscoveryStation.RECENT -> R.string.discovery_recent
    DiscoveryStation.LOCAL_GENRE -> R.string.discovery_local_genres
    DiscoveryStation.RECOMMENDED -> R.string.discovery_new_recommendations
    else -> R.string.discovery_tracks
}

enum class SmartList { TOP, RECENT, SAMPLE_NAMES, RECOMMENDED, UNPLAYED, REDISCOVER, DUPLICATES }

enum class SearchResultType { NONE, MODULES, ARTISTS }

/** What a results screen lists; each one is its own nav entry. */
sealed interface ResultRequest {
    data class Search(val query: String, val type: SearchType) : ResultRequest
    data class Artist(val id: Int, val alias: String) : ResultRequest
    data class ModlandArtist(val alias: String) : ResultRequest
    data class DemozooArtist(val id: Int, val alias: String) : ResultRequest
    data class Smart(
        val type: SmartList,
        val seed: Module? = null,
        val year: Int? = null
    ) : ResultRequest
    data class SceneYear(
        val year: Int,
        val filter: CatalogueFilter,
        val source: SearchType = SearchType.SCENE
    ) : ResultRequest
    data class Station(
        val station: DiscoveryStation,
        val year: Int?,
        val filter: CatalogueFilter
    ) : ResultRequest
    data object Favorites : ResultRequest
}

/** Loading is derived from `LazyPagingItems.loadState`, not tracked here. */
@Immutable
data class DownloadSearchState(
    val title: UiText? = null,
    val activeType: SearchResultType = SearchResultType.NONE
)

@Immutable
sealed class DownloadStatus {
    data class Progress(val percent: Float) : DownloadStatus()
    data object Loading : DownloadStatus()
    data object None : DownloadStatus()
}

/** One-shot notifications; the UI shows them as a snackbar. */
sealed interface DownloadsEvent {
    data class Error(val message: UiText) : DownloadsEvent
    data object PickDownloadFolder : DownloadsEvent
}

@Immutable
data class ModuleResultState(
    val downloadStatus: DownloadStatus = DownloadStatus.None,
    val isLoading: Boolean = false,
    val isPreviewing: Boolean = false,
    val isRandom: Boolean = false,
    val moduleExists: Boolean = false,
    val result: ModuleResult? = null,
    val softError: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(
    private val service: ModArchiveService,
    private val httpClient: HttpClient,
    private val historyRepo: DownloadHistoryRepository,
    private val moduleRepo: ModuleRepository,
    private val saf: SafDataSource,
    private val prefs: AppPreferences,
    private val publicCatalog: PublicModuleCatalog,
    private val onlineCache: OnlineModuleCache,
    private val radio: DiscoveryRadio,
    private val player: ModPlayer,
    private val demozoo: DemozooService,
    private val listeningHistory: DiscoveryListeningHistory
) : ViewModel() {

    private companion object {
        const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
        const val PUBLIC_MODULE_MAX_BYTES = 20L * 1024 * 1024
        const val DOWNLOAD_REQUEST_TIMEOUT_MS = 10 * 60 * 1000L
        const val DOWNLOAD_SOCKET_TIMEOUT_MS = 60 * 1000L
    }

    private var downloadJob: Job? = null
    private var pendingDownload: Module? = null
    private var randomSource = SearchType.TITLE
    private var randomYear: Int? = null
    private var randomFilter = CatalogueFilter()
    private var activeDetail: String? = null

    /** A shared VM must not display another navigation entry's module on back navigation. */
    fun claimDetail(key: String): Boolean {
        val changed = activeDetail != key
        activeDetail = key
        return changed
    }
    private val lastDirectory: Flow<String?> = prefs.getLastDirectoryFlow()
    private val activeRequest = MutableStateFlow<ResultRequest?>(null)
    private val pagingConfig = PagingConfig(pageSize = 25, enablePlaceholders = false)

    val moduleResultState: StateFlow<ModuleResultState>
        field = MutableStateFlow(ModuleResultState())

    val history: StateFlow<ImmutableList<DownloadHistoryEntity>> = historyRepo.getAllFlow()
        .map { it.toPersistentList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentListOf())

    private val _events = Channel<DownloadsEvent>(Channel.BUFFERED)
    val events: Flow<DownloadsEvent> = _events.receiveAsFlow()

    val favorites: StateFlow<List<Module>> = prefs.getDiscoveryFavoritesFlow()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteArtists: StateFlow<List<DiscoveryArtist>> = prefs.getFavoriteArtistsFlow()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val plays: StateFlow<List<DiscoveryPlay>> = prefs.getDiscoveryPlaysFlow()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val availableGenres = combine(plays, favorites) { records, saved ->
        (records.map { it.module } + saved).map { it.genretext.trim() }
            .filter { it.isNotEmpty() }.plus("Chiptune").distinctBy { it.lowercase() }.sorted()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val listeningSummary = plays.map { records ->
        listeningStats(records, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ListeningStats())

    val radioStatus: StateFlow<RadioStatus> = radio.status

    suspend fun prepareOfflineCatalogues() = publicCatalog.prepareOfflineCatalogues()

    fun startRadio(
        station: DiscoveryStation,
        year: Int?,
        filter: CatalogueFilter,
        onStarted: () -> Unit,
        onError: (String) -> Unit
    ) = radio.start(
        loadCandidates = { stationCandidates(station, year, filter) },
        refreshCandidates = station in setOf(
            DiscoveryStation.SCENE,
            DiscoveryStation.MODLAND,
            DiscoveryStation.MODARCHIVE,
            DiscoveryStation.DEMOZOO,
            DiscoveryStation.MIXED,
            DiscoveryStation.RECOMMENDED,
        ),
        onStarted = onStarted,
        onError = onError,
    )

    private suspend fun stationCandidates(
        station: DiscoveryStation,
        yearSelection: Int?,
        filter: CatalogueFilter
    ): List<Module> {
        val requested = filter.forYear(yearSelection)
        val year = yearSelection?.takeIf { it > 0 }
        return when (station) {
            DiscoveryStation.SCENE ->
                publicCatalog.sceneRadioCandidates(year, requested).getOrThrow()

            DiscoveryStation.MODLAND ->
                publicCatalog.modlandRadioCandidates(requested).getOrThrow()

            DiscoveryStation.MODARCHIVE -> archiveCandidates(requested)

            DiscoveryStation.DEMOZOO -> demozoo.randomCandidates(year, requested).getOrThrow()

            DiscoveryStation.FAVORITES -> favorites.value.filter(requested::accepts)

            DiscoveryStation.TOP, DiscoveryStation.REVIEWED,
            DiscoveryStation.POPULAR, DiscoveryStation.MOST_FAVORITED ->
                rankedArchive(station, requested)

            DiscoveryStation.RECENT -> plays.value.map { it.module }.filter(requested::accepts)

            DiscoveryStation.MIXED -> mixedCandidates(year, requested)

            DiscoveryStation.RECOMMENDED -> newRecommendations(
                mixedCandidates(year, requested),
                plays.value,
                favorites.value,
            )

            DiscoveryStation.LOCAL_GENRE ->
                (plays.value.map { it.module } + favorites.value)
                    .distinctBy { it.discoveryKey }.filter(requested::accepts)

            DiscoveryStation.COMPETITIONS ->
                demozoo.randomCandidates(year, requested.copy(podiumOnly = true)).getOrThrow()

            DiscoveryStation.NEW_RELEASES ->
                demozoo.search("", 1, filter = requested).getOrThrow().module

            DiscoveryStation.UNPLAYED ->
                unplayedFavorites(plays.value, favorites.value).filter(requested::accepts)

            DiscoveryStation.REDISCOVER -> rediscoverTracks(plays.value).filter(requested::accepts)
        }
    }

    // Real download/favorite counts from a bounded sample of rated tracks.
    // Never present those counters as a global ranking of plays.
    private suspend fun rankedArchive(
        station: DiscoveryStation,
        filter: CatalogueFilter
    ): List<Module> {
        val modules = mutableListOf<Module>()
        for (page in 1..4) {
            val result = service.ratedModules(page, station == DiscoveryStation.REVIEWED).getOrThrow()
            modules.addAll(result.module.filter(filter::accepts))
            if (page >= result.totalpages) break
            delay(1100)
        }
        val unique = modules.distinctBy { it.discoveryKey }
        return when (station) {
            DiscoveryStation.POPULAR -> unique.filter { it.hits > 0 }.sortedByDescending { it.hits }
            DiscoveryStation.MOST_FAVORITED ->
                unique.filter { it.favourites.favoured > 0 }.sortedByDescending { it.favourites.favoured }

            DiscoveryStation.REVIEWED -> unique.sortedByDescending { it.overallRatings.review_rating }
            else -> unique.sortedByDescending { it.overallRatings.comment_rating }
        }
    }

    private suspend fun archiveCandidates(filter: CatalogueFilter): List<Module> {
        if (filter.artist.isNotBlank()) {
            val response = service.getArtistSearch(filter.artist).getOrNull()
            val artist = response?.listItems?.firstOrNull()
            delay(1100)
            val matches = if (artist != null && artist.id > 0) {
                service.getArtistById(artist.id).getOrThrow()
            } else {
                service.guessedArtist(filter.artist).getOrThrow()
            }
            val found = matches.module.filter(filter::accepts)
            if (found.isNotEmpty()) return found.distinctBy { it.discoveryKey }
        }
        if (filter.genre.isNotBlank()) {
            val genreId = (plays.value.map { it.module } + favorites.value)
                .firstOrNull { it.genretext.equals(filter.genre, true) && it.genreid > 0 }?.genreid
                ?: 54.takeIf { filter.genre.equals("Chiptune", true) }
            if (genreId != null) {
                return service.searchGenre(genreId).getOrThrow().module.filter(filter::accepts)
            }
        }
        val candidates = mutableListOf<Module>()
        var lastError: Throwable? = null
        repeat(8) {
            val response = withTimeoutOrNull(6_000) { service.getRandomModule() }
            response?.fold(
                onSuccess = {
                    if (filter.accepts(it.module)) candidates.add(it.module)
                },
                onFailure = {
                    if (it is CancellationException) throw it
                    lastError = it
                },
            )
            if (candidates.distinctBy { it.discoveryKey }.size >= 4) {
                return candidates.distinctBy { it.discoveryKey }
            }
            delay(1100)
        }
        if (candidates.isEmpty()) lastError?.let { throw it }
        return candidates.distinctBy { it.discoveryKey }
    }

    /** Each catalogue is independent: timeout or missing key on one never blocks the others. */
    private suspend fun mixedCandidates(
        year: Int?,
        filter: CatalogueFilter
    ): List<Module> = supervisorScope {
        suspend fun safe(load: suspend () -> List<Module>): List<Module> = try {
            withTimeoutOrNull(55_000) { load() }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        val range = filter.forYear(year)
        listOf(
            async { safe { publicCatalog.sceneRadioCandidates(year, range).getOrThrow() } },
            async { safe { publicCatalog.modlandRadioCandidates(range).getOrThrow() } },
            async {
                safe {
                    if (prefs.getDemozooKey().isBlank()) {
                        emptyList()
                    } else {
                        demozoo.randomCandidates(year, range).getOrThrow()
                    }
                }
            },
            async {
                safe {
                    if (prefs.getApiKey().isBlank()) return@safe emptyList()
                    archiveCandidates(range)
                }
            },
        ).awaitAll().let { sources ->
            interleaveRadioSources(sources.map { it.filter(range::accepts).shuffled().take(80) })
        }
    }

    fun toggleFavoriteArtist(artist: DiscoveryArtist) {
        viewModelScope.launch { prefs.toggleFavoriteArtist(artist) }
    }

    private fun topPlayed(records: List<DiscoveryPlay>, year: Int? = null): List<Module> =
        records.mapNotNull {
            val count = if (year == null) it.starts else it.yearlyStarts[year] ?: 0
            it.module.copy(localStarts = count).takeIf { count > 0 }
        }.sortedByDescending { it.localStarts }

    fun stopRadio() = radio.stop()

    fun toggleFavorite(module: Module) {
        viewModelScope.launch {
            try {
                prefs.toggleDiscoveryFavorite(module)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.trySend(
                    DownloadsEvent.Error(UiText.Raw(e.message ?: "Could not update favorites")),
                )
            }
        }
    }

    val searchState: StateFlow<DownloadSearchState>
        field = MutableStateFlow(DownloadSearchState())

    val pagingData: Flow<PagingData<ResultItem>> = activeRequest
        .flatMapLatest { request ->
            when (request) {
                is ResultRequest.Artist -> pager(SearchListResult::module) {
                    service.getArtistById(request.id, it)
                }

                is ResultRequest.ModlandArtist -> pager(SearchListResult::module) {
                    publicCatalog.searchModland(request.alias, it, artistOnly = true)
                }

                is ResultRequest.DemozooArtist -> pager(SearchListResult::module) {
                    demozoo.search("", it, author = request.id)
                }

                is ResultRequest.Station -> pager(SearchListResult::module) {
                    try {
                        val items = stationCandidates(request.station, request.year, request.filter)
                        Result.success(
                            SearchListResult(module = items, results = items.size, totalpages = 1),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }

                is ResultRequest.Search if request.type == SearchType.ALL ->
                    pager(SearchListResult::module) { searchAll(request.query, it) }

                is ResultRequest.Smart -> combine(plays, favorites) { records, saved ->
                    val modules = when (request.type) {
                        SmartList.TOP -> topPlayed(records, request.year)

                        SmartList.RECENT -> records.map { it.module }

                        SmartList.RECOMMENDED -> recommendedModules(records, saved)
                        SmartList.UNPLAYED -> unplayedFavorites(records, saved)
                        SmartList.REDISCOVER -> rediscoverTracks(records)
                        SmartList.DUPLICATES -> discoveryDuplicates(records, saved)

                        SmartList.SAMPLE_NAMES -> request.seed?.let {
                            relatedSamples(it, records, saved)
                        }.orEmpty()
                    }
                    PagingData.from<ResultItem>(modules)
                }.flowOn(Dispatchers.Default)

                is ResultRequest.SceneYear -> pager(SearchListResult::module) {
                    if (request.source == SearchType.DEMOZOO) {
                        demozoo.search(request.year.toString(), it, filter = request.filter)
                    } else {
                        publicCatalog.searchSceneYear(request.year, it, request.filter)
                    }
                }

                ResultRequest.Favorites -> favorites.map {
                    PagingData.from<ResultItem>(it)
                }

                is ResultRequest.Search if request.type == SearchType.ARTIST -> pager(
                    ArtistResult::listItems
                ) {
                    service.getArtistSearch(request.query, it)
                }

                is ResultRequest.Search if request.type == SearchType.MODLAND ->
                    pager(SearchListResult::module) {
                        publicCatalog.searchModland(
                            request.query,
                            it,
                            offlineOnly = prefs.getOfflineCatalogueFlow().first()
                        )
                    }

                is ResultRequest.Search if request.type == SearchType.DEMOZOO ->
                    pager(SearchListResult::module) { demozoo.search(request.query, it) }

                is ResultRequest.Search if request.type == SearchType.SCENE ->
                    pager(SearchListResult::module) {
                        publicCatalog.searchScene(
                            request.query,
                            it,
                            offlineOnly = prefs.getOfflineCatalogueFlow().first()
                        )
                    }

                is ResultRequest.Search -> pager(SearchListResult::module) {
                    service.searchByFileNameOrTitle(request.query, it)
                }

                else -> flowOf(PagingData.empty())
            }
        }
        .cachedIn(viewModelScope)

    private suspend fun searchAll(query: String, page: Int): Result<SearchListResult> = supervisorScope {
        val offline = prefs.getOfflineCatalogueFlow().first()
        val requests = mutableListOf<suspend () -> Result<SearchListResult>>(
            { publicCatalog.searchModland(query, page, offlineOnly = offline) },
            { publicCatalog.searchScene(query, page, offlineOnly = offline) },
        )
        if (!offline && prefs.getApiKey().isNotBlank()) {
            requests.add { service.searchByFileNameOrTitle(query, page) }
        }
        if (!offline && prefs.getDemozooKey().isNotBlank()) {
            requests.add { demozoo.search(query, page) }
        }
        val results = requests.map { request ->
            async {
                try {
                    request().getOrNull()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
        if (results.isEmpty()) {
            Result.failure(IllegalStateException("No catalogue responded"))
        } else {
            val tracks = interleaveRadioSources(results.map { it.module })
            Result.success(
                SearchListResult(
                    module = tracks,
                    results = results.sumOf { it.results },
                    totalpages = results.maxOf { it.totalpages },
                ),
            )
        }
    }

    private fun <T : TypeResult> pager(
        extract: (T) -> List<ResultItem>,
        fetch: suspend (page: Int) -> Result<T>
    ) = Pager(pagingConfig) { ResultPagingSource(fetch, extract) }.flow

    /** A negative [id] fetches a random module. */
    fun getModuleById(id: Int) {
        val isRandom = id < 0
        randomSource = SearchType.TITLE
        randomYear = null
        randomFilter = CatalogueFilter()
        viewModelScope.launch {
            moduleResultState.update {
                it.copy(isLoading = true, isRandom = isRandom, result = null, softError = null)
            }
            val fetched = if (isRandom) service.getRandomModule() else service.getModuleById(id)
            fetched.fold(
                onSuccess = { result ->
                    moduleResultState.update {
                        it.copy(
                            result = result,
                            moduleExists = checkExists(result.module),
                            isLoading = false,
                            softError = null,
                        )
                    }
                    historyRepo.add(result.module)
                },
                onFailure = ::handleFailure
            )
        }
    }

    fun showPublicModule(
        module: Module,
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ) {
        randomYear = year.takeIf { module.downloadRoot in setOf("Scene.org", "Demozoo") }
        randomFilter = filter
        randomSource = when (module.downloadRoot) {
            "Demozoo" -> SearchType.DEMOZOO
            "Modland" -> SearchType.MODLAND
            "Scene.org" -> SearchType.SCENE
            else -> SearchType.TITLE
        }
        viewModelScope.launch {
            moduleResultState.update {
                it.copy(isLoading = true, isRandom = false, softError = null, result = null)
            }
            val exists = checkExists(module)
            moduleResultState.update {
                it.copy(
                    result = ModuleResult(module = module),
                    moduleExists = exists,
                    isLoading = false,
                )
            }
        }
    }

    fun getRandomModule(
        type: SearchType = randomSource,
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ) {
        randomSource = type
        randomYear = year
        val effectiveFilter = filter.forYear(year)
        randomFilter = effectiveFilter
        if (type in setOf(SearchType.ARTIST, SearchType.TITLE) &&
            effectiveFilter == CatalogueFilter()
        ) {
            getModuleById(-1)
            return
        }
        viewModelScope.launch {
            moduleResultState.update {
                it.copy(isLoading = true, isRandom = true, result = null, softError = null)
            }
            val fetched = when {
                type == SearchType.DEMOZOO -> demozoo.random(year, effectiveFilter)

                type == SearchType.MODLAND -> publicCatalog.randomModland(effectiveFilter)

                type in setOf(SearchType.TITLE, SearchType.ARTIST) -> try {
                    val module = archiveCandidates(effectiveFilter).randomOrNull()
                    Result.success(
                        SearchListResult(
                            module = listOfNotNull(module),
                            results = if (module ==
                                null
                            ) {
                                0
                            } else {
                                1
                            }
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }

                year != null -> publicCatalog.randomSceneYear(year, effectiveFilter)

                else -> publicCatalog.randomScene(effectiveFilter)
            }
            fetched.fold(
                onSuccess = { list ->
                    val module = list.module.firstOrNull()
                    if (module == null) {
                        handleFailure(IllegalStateException("No playable modules found"))
                    } else {
                        moduleResultState.update {
                            it.copy(
                                result = ModuleResult(module = module),
                                moduleExists = checkExists(module),
                                isLoading = false,
                            )
                        }
                    }
                },
                onFailure = ::handleFailure,
            )
        }
    }

    fun randomFromCurrentSource() = getRandomModule(
        when (moduleResultState.value.result?.module?.downloadRoot) {
            "Demozoo" -> SearchType.DEMOZOO
            "Modland" -> SearchType.MODLAND
            "Scene.org" -> SearchType.SCENE
            "TheModArchive" -> SearchType.TITLE
            else -> randomSource
        },
        year = randomYear,
        filter = randomFilter,
    )

    fun onDownloadFolderPicked(uri: Uri?) {
        val module = pendingDownload
        pendingDownload = null
        if (uri == null || module == null) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { moduleRepo.setRootFolder(uri) }
                downloadModule(module)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setDownloadError(R.string.download_error_no_folder, e.message)
            }
        }
    }

    fun downloadModule(module: Module) {
        val previous = downloadJob
        downloadJob = viewModelScope.launch(Dispatchers.IO) {
            // Its cleanup deletes the .part file, which may be the one this job creates.
            previous?.cancelAndJoin()
            moduleResultState.update { it.copy(downloadStatus = DownloadStatus.Loading) }

            val rootUri = lastDirectory.firstOrNull()?.takeIf { it.isNotBlank() }?.toUri()
            if (rootUri == null || !saf.hasWritableGrant(rootUri)) {
                pendingDownload = module
                moduleResultState.update { it.copy(downloadStatus = DownloadStatus.None) }
                _events.send(DownloadsEvent.PickDownloadFolder)
                return@launch
            }
            val download = saf.createPartialDownload(rootUri, module) ?: run {
                setDownloadError(R.string.download_error_create_file)
                return@launch
            }

            try {
                val prefix = ByteArray(64)
                var prefixSize = 0
                httpClient.withModuleResponse(
                    module.downloadUrl,
                    requestTimeout = DOWNLOAD_REQUEST_TIMEOUT_MS,
                    socketTimeout = DOWNLOAD_SOCKET_TIMEOUT_MS,
                ) { response ->
                    val isPublicModule = module.downloadRoot != "TheModArchive" ||
                        module.bytes <= 0
                    val totalBytes = response.contentLength() ?: 0L
                    if (isPublicModule) {
                        require(totalBytes <= PUBLIC_MODULE_MAX_BYTES) { "Module is too large" }
                    }
                    val channel = response.bodyAsChannel()
                    var bytesRead = 0L
                    var lastPercent = -1
                    val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)

                    val out = saf.openPartialDownload(download)
                        ?: error("Could not open download")
                    out.use {
                        while (!channel.isClosedForRead) {
                            val read = channel.readAvailable(buf, 0, buf.size)
                            if (read < 0) break
                            if (read == 0) continue
                            bytesRead += read
                            if (isPublicModule) {
                                require(bytesRead <= PUBLIC_MODULE_MAX_BYTES) {
                                    "Module is too large"
                                }
                            }
                            if (prefixSize < prefix.size) {
                                val count = minOf(read, prefix.size - prefixSize)
                                buf.copyInto(prefix, prefixSize, 0, count)
                                prefixSize += count
                            }
                            out.write(buf, 0, read)
                            if (totalBytes > 0) {
                                val percent = (bytesRead * 100 / totalBytes).toInt()
                                    .coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    val progress = DownloadStatus.Progress(percent.toFloat())
                                    moduleResultState.update {
                                        it.copy(downloadStatus = progress)
                                    }
                                }
                            }
                        }
                    }
                    require(bytesRead > 0) { "The download server returned an empty file" }
                }

                require(saf.testModule(download.partUri, ModInfo())) {
                    unsupportedModuleMessage(module.downloadFilename, prefix.copyOf(prefixSize))
                }

                if (saf.finalizeDownload(rootUri, download) == null) {
                    saf.discardPartialDownload(download)
                    setDownloadError(R.string.download_error_create_file)
                    return@launch
                }
                // Make it show up in the file browser without a manual refresh.
                moduleRepo.indexDirectoryShallow(rootUri, download.dirUri)
                moduleResultState.update {
                    it.copy(downloadStatus = DownloadStatus.None, moduleExists = true)
                }
            } catch (e: CancellationException) {
                saf.discardPartialDownload(download)
                moduleResultState.update { it.copy(downloadStatus = DownloadStatus.None) }
                throw e
            } catch (e: Exception) {
                Timber.e(e)
                saf.discardPartialDownload(download)
                setDownloadError(R.string.download_error_failed, e.message)
            }
        }
    }

    private fun setDownloadError(@StringRes fallback: Int, detail: String? = null) {
        val message = detail?.let { UiText.Raw(it) } ?: UiText.Res(fallback)
        moduleResultState.update { it.copy(downloadStatus = DownloadStatus.None) }
        _events.trySend(DownloadsEvent.Error(message))
    }

    /** Prefer a saved copy; otherwise validate and play a private cached file. */
    suspend fun preparePlayback(module: Module): ModuleEntity? {
        if (moduleResultState.value.isPreviewing) return null
        moduleResultState.update { it.copy(isPreviewing = true) }
        try {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val uri = findModuleUri(module)
                    val info = ModInfo()
                    if (uri != null && saf.testModule(uri, info)) {
                        ModuleEntity(
                            filePath = uri.toString(),
                            filename = module.downloadFilename,
                            fileExtension = module.format.lowercase(),
                            fileSize = module.bytes.toLong(),
                            isValidModule = true,
                            moduleName = info.name.trim().ifBlank { module.songtitle },
                            moduleType = info.type.trim().ifBlank { module.format },
                        )
                    } else {
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null // Revoked SAF grant or stale file must not disable online playback.
                }
            }
            if (saved != null) {
                return saved.also {
                    listeningHistory.register(it.filePath, module)
                }
            }
            return onlineCache.prepare(module) {
                player.queueFlow.value.mapTo(mutableSetOf()) { it.filePath }
            }.also { listeningHistory.register(it.filePath, module) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.trySend(
                DownloadsEvent.Error(UiText.Raw(e.message ?: "Could not play online")),
            )
            return null
        } finally {
            moduleResultState.update { it.copy(isPreviewing = false) }
        }
    }

    /** The downloaded file for [module] as a playable entity; reports why not through [events]. */
    suspend fun findDownloaded(module: Module): ModuleEntity? {
        val error = when {
            lastDirectory.firstOrNull().isNullOrBlank() -> R.string.download_error_no_folder

            else -> {
                val uri = findModuleUri(module)
                if (uri != null) {
                    val filename = module.downloadFilename
                    return ModuleEntity(
                        filePath = uri.toString(),
                        filename = filename,
                        fileExtension = filename.substringAfterLast('.', ""),
                        fileSize = module.bytes.toLong(),
                        isValidModule = true,
                        moduleName = module.songtitle,
                        moduleType = module.format,
                    )
                }
                R.string.snack_module_not_found
            }
        }
        _events.trySend(DownloadsEvent.Error(UiText.Res(error)))
        return null
    }

    fun deleteModule(module: Module) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val fileUri = findModuleUri(module) ?: return@launch
                saf.deleteDocument(fileUri)
                moduleResultState.update { it.copy(moduleExists = false) }
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyRepo.clear()
        }
    }

    /**
     * Ignores a repeat of the current request so a results screen can re-issue it on
     * re-entry without dropping the loaded pages.
     */
    fun search(request: ResultRequest) {
        if (activeRequest.value == request) return
        val artists = request is ResultRequest.Search && request.type == SearchType.ARTIST
        val title =
            if (artists) R.string.download_title_artists else R.string.download_title_results
        val query = when (request) {
            is ResultRequest.Search -> request.query
            is ResultRequest.Artist -> request.alias
            is ResultRequest.ModlandArtist -> request.alias
            is ResultRequest.DemozooArtist -> request.alias
            is ResultRequest.Smart -> ""
            is ResultRequest.SceneYear -> request.year.toString()
            is ResultRequest.Station -> ""
            ResultRequest.Favorites -> ""
        }
        searchState.value = DownloadSearchState(
            title = when (request) {
                ResultRequest.Favorites -> UiText.Res(R.string.discovery_favorites)
                is ResultRequest.Station -> UiText.Res(stationTitle(request.station))

                is ResultRequest.Smart -> if (request.type == SmartList.TOP &&
                    request.year != null
                ) {
                    UiText.Res(R.string.discovery_top_year, request.year)
                } else {
                    UiText.Res(
                        when (request.type) {
                            SmartList.TOP -> R.string.discovery_top
                            SmartList.RECENT -> R.string.discovery_recent
                            SmartList.SAMPLE_NAMES -> R.string.discovery_similar_samples
                            SmartList.RECOMMENDED -> R.string.discovery_recommended
                            SmartList.UNPLAYED -> R.string.discovery_unplayed
                            SmartList.REDISCOVER -> R.string.discovery_rediscover
                            SmartList.DUPLICATES -> R.string.discovery_duplicates
                        },
                    )
                }

                else -> UiText.Res(title, query)
            },
            activeType = if (artists) SearchResultType.ARTISTS else SearchResultType.MODULES,
        )
        activeRequest.value = request
    }

    private fun handleFailure(t: Throwable) {
        Timber.e(t)
        moduleResultState.update { it.copy(softError = t.message, isLoading = false) }
    }

    private suspend fun checkExists(module: Module) = findModuleUri(module) != null

    /** SAF queries: keep off the main thread. */
    private suspend fun findModuleUri(module: Module): Uri? = withContext(Dispatchers.IO) {
        val rootUri = (lastDirectory.firstOrNull() ?: return@withContext null).toUri()
        try {
            saf.findDownloadedModule(
                rootUri = rootUri,
                artist = module.artist,
                filename = module.downloadFilename,
                downloadRoot = module.downloadRoot,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
