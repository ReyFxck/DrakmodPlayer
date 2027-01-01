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
import com.lossydragon.modplayer.data.archiveGenreId
import com.lossydragon.modplayer.data.archiveGenres
import com.lossydragon.modplayer.data.catalogueYear
import com.lossydragon.modplayer.data.decodedArchiveMetadata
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
import com.lossydragon.modplayer.model.discoveryArtist
import com.lossydragon.modplayer.model.discoveryIdentity
import com.lossydragon.modplayer.model.discoveryKey
import com.lossydragon.modplayer.model.duplicateModules
import com.lossydragon.modplayer.model.listeningStats
import com.lossydragon.modplayer.model.newRecommendations
import com.lossydragon.modplayer.model.onlineSampleQueries
import com.lossydragon.modplayer.model.recommendedModules
import com.lossydragon.modplayer.model.rediscoverModules
import com.lossydragon.modplayer.model.relatedSamples
import com.lossydragon.modplayer.model.unplayedFavorites
import com.lossydragon.modplayer.player.DiscoveryListeningHistory
import com.lossydragon.modplayer.player.DiscoveryRadio
import com.lossydragon.modplayer.player.ModPlayer
import com.lossydragon.modplayer.player.RadioStatus
import com.lossydragon.modplayer.player.interleaveRadioSources
import com.lossydragon.modplayer.util.UiText
import com.lossydragon.modplayer.util.catalogueSearchKey
import com.lossydragon.renderer.model.ModInfo
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlin.random.Random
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
import kotlinx.coroutines.ensureActive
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
    RECOMMENDED_ONLINE,
    COMMUNITY_RATED,
    REVIEWER_RATED,
    POPULAR_RATED,
    FAVORITED_RATED,
    COMPETITIONS,
    NEW_RELEASES,
    UNPLAYED,
    REDISCOVER
}

enum class SmartList {
    TOP,
    RECENT,
    SAMPLE_NAMES,
    RECOMMENDED,
    UNPLAYED,
    REDISCOVER,
    DUPLICATES,
    ONLINE_SAMPLES
}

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
        ((records.map { it.module } + saved).map { it.genretext.trim() } + archiveGenres.values)
            .filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sorted()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val listeningSummary = plays.map { records ->
        listeningStats(records, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ListeningStats())

    fun currentMetadata(path: String): Module? = listeningHistory.metadata(path)

    fun metadataByFingerprint(sha256: String, md5: String): Module? =
        (
            plays.value.firstOrNull {
                (sha256.isNotEmpty() && it.fileSha256.equals(sha256, true)) ||
                    (md5.isNotEmpty() && it.fileMd5.equals(md5, true))
            }?.module ?: knownModules.firstOrNull {
                it.hash.isNotBlank() && (it.hash.equals(sha256, true) || it.hash.equals(md5, true))
            }
            )

    suspend fun completeMetadata(module: Module): Module =
        if (module.downloadRoot == "TheModArchive" && module.id > 0) {
            service.getModuleById(module.id).getOrNull()?.module ?: module
        } else {
            module
        }

    fun artistGraphTracks(): List<Module> = knownModules.distinctBy { it.discoveryKey }

    fun localSamples(): List<Module> = knownModules.distinctBy { it.discoveryKey }
        .filter { it.instruments.isNotBlank() }

    suspend fun indexedFiles(): List<ModuleEntity> = moduleRepo.getAllValidModules()

    fun recapYears(): List<Int> = (
        plays.value.flatMap { it.yearlyStarts.keys } +
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        ).distinct().sortedDescending()

    fun recap(year: Int): ListeningStats = listeningStats(plays.value, year)

    fun localRelated(module: Module): List<Module> = relatedSamples(
        module,
        plays.value,
        favorites.value
    )

    suspend fun onlineRelated(module: Module): List<Module> = onlineSampleMatches(module)

    suspend fun artistTimeline(artist: DiscoveryArtist, maxPages: Int = 5): List<Module> {
        val found = mutableListOf<Module>()
        for (page in 1..maxPages) {
            val response = when (artist.source) {
                "TheModArchive" -> service.getArtistById(artist.id, page)
                "Demozoo" -> demozoo.search("", page, author = artist.id)
                "Modland" -> publicCatalog.searchModland(artist.alias, page, artistOnly = true)
                else -> return emptyList()
            }.getOrThrow()
            found.addAll(response.module)
            if (page >= response.totalpages) break
        }
        return found.distinctBy { it.discoveryKey }.sortedWith(
            compareByDescending<Module> { catalogueYear(it.date) ?: 0 }.thenByDescending { it.date }
        )
    }

    suspend fun followedReleases(): List<Module> = supervisorScope {
        favoriteArtists.value.take(12).map { artist ->
            async {
                try {
                    withTimeoutOrNull(25_000) { artistTimeline(artist, 2) }.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll().flatten().filter { catalogueYear(it.date) != null }
            .distinctBy { it.discoveryKey }
            .sortedWith(
                compareByDescending<Module> { catalogueYear(it.date) ?: 0 }.thenByDescending {
                    it.date
                }
            )
    }

    suspend fun crossReferences(
        module: Module,
        sha256: String = "",
        md5: String = ""
    ): List<Module> {
        val query = module.filename.ifBlank { module.songtitle }.substringBeforeLast('.')
        if (query.length < 2) return emptyList()
        val hashes = setOf(module.hash, sha256, md5).filter { it.length in setOf(32, 64) }
            .map { it.lowercase() }.toSet()
        val candidates = searchAll(query, 1).getOrThrow().module + knownModules
        return candidates.filter {
            it.downloadRoot != module.downloadRoot &&
                (
                    it.hash.lowercase() in hashes ||
                        (
                            module.downloadUrl.startsWith("https://") &&
                                it.downloadUrl.substringBefore('#') ==
                                module.downloadUrl.substringBefore('#')
                            )
                    )
        }.distinctBy { it.discoveryKey }
    }

    suspend fun chart(station: DiscoveryStation, filter: CatalogueFilter): List<Module> =
        stationCandidates(station, null, filter).let { items ->
            when (station) {
                DiscoveryStation.COMMUNITY_RATED -> items.filter {
                    it.overallRatings.comment_total > 0
                }
                    .sortedWith(
                        compareByDescending<Module> { it.overallRatings.comment_rating }
                            .thenByDescending { it.overallRatings.comment_total }
                    )

                DiscoveryStation.REVIEWER_RATED -> items.filter {
                    it.overallRatings.review_total > 0
                }
                    .sortedWith(
                        compareByDescending<Module> { it.overallRatings.review_rating }
                            .thenByDescending { it.overallRatings.review_total }
                    )

                else -> items
            }
        }

    /** The public Mod Archive chart keeps the website's order and real counters. */
    suspend fun officialArchiveChart(
        favorites: Boolean,
        filter: CatalogueFilter,
        page: Int
    ): SearchListResult = service.officialChart(favorites, page, filter.format).getOrThrow()

    /** Demozoo provides release dates and competition placings, not global play counts. */
    suspend fun demozooChart(
        filter: CatalogueFilter,
        podiumOnly: Boolean,
        page: Int
    ): SearchListResult =
        demozoo.search("", page, filter = filter.copy(podiumOnly = podiumOnly)).getOrThrow()

    suspend fun releaseCalendar(month: java.time.YearMonth): List<Module> {
        val items = mutableListOf<Module>()
        for (page in 1..5) {
            val result = demozoo.releases(month, page).getOrThrow()
            items.addAll(result.module)
            if (page >= result.totalpages) break
        }
        return items.distinctBy { it.discoveryKey }.sortedByDescending { it.date }
    }

    suspend fun advancedDiscovery(filter: CatalogueFilter): List<Module> {
        val broad = filter.copy(
            minChannels = 0,
            maxChannels = 0,
            minDurationSeconds = 0,
            maxDurationSeconds = 0,
            minInstruments = 0
        )
        val indexed = knownModules.associateBy { it.discoveryKey }
        val remote = mixedCandidates(null, broad)
        return (
            remote.map { item ->
                indexed[item.discoveryKey]?.let { known ->
                    item.copy(
                        channels = item.channels.takeIf { it > 0 } ?: known.channels,
                        durationMs = known.durationMs,
                        instrumentCount = known.instrumentCount,
                    )
                } ?: item
            } + indexed.values
            ).distinctBy { it.discoveryKey }.filter(filter::accepts)
    }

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
        refreshCandidates = station in onlineStations,
        onStarted = onStarted,
        onError = onError,
    )

    private suspend fun stationCandidates(
        station: DiscoveryStation,
        year: Int?,
        filter: CatalogueFilter
    ): List<Module> {
        val requested = stationFilter(station, year, filter)
        return when (station) {
            DiscoveryStation.SCENE -> publicCatalog.sceneRadioCandidates(
                year,
                requested
            ).getOrThrow()

            DiscoveryStation.MODLAND -> publicCatalog.modlandRadioCandidates(requested).getOrThrow()

            DiscoveryStation.MODARCHIVE -> archiveCandidates(requested)

            DiscoveryStation.DEMOZOO, DiscoveryStation.COMPETITIONS -> demozooCandidates(
                year,
                requested
            )

            DiscoveryStation.NEW_RELEASES -> demozoo.search(
                year?.toString().orEmpty(),
                1,
                filter = requested,
            ).getOrThrow().module.shuffled()

            DiscoveryStation.POPULAR_RATED, DiscoveryStation.FAVORITED_RATED -> {
                val items = buildList {
                    for (rating in 10 downTo 5) {
                        val first = service.ratedModules(false, 1, requested.format, rating)
                        if (rating == 10) first.getOrThrow()
                        val result = first.getOrNull() ?: continue
                        addAll(result.module)
                        if (result.totalpages > 1) {
                            service.ratedModules(
                                false,
                                Random.nextInt(2, result.totalpages.coerceIn(2, 100_000) + 1),
                                requested.format,
                                rating
                            ).getOrNull()?.let { addAll(it.module) }
                        }
                    }
                }.distinctBy(::discoveryIdentity).filter(requested::accepts)
                if (station == DiscoveryStation.POPULAR_RATED) {
                    items.filter { it.hits > 0 }.sortedByDescending { it.hits }
                } else {
                    items.filter {
                        it.favourites.favoured > 0
                    }.sortedByDescending { it.favourites.favoured }
                }
            }

            DiscoveryStation.COMMUNITY_RATED, DiscoveryStation.REVIEWER_RATED ->
                archivePages(requested) { page ->
                    service.ratedModules(
                        station == DiscoveryStation.REVIEWER_RATED,
                        page,
                        requested.format
                    )
                }

            DiscoveryStation.FAVORITES -> favorites.value.filter(requested::accepts).shuffled()

            DiscoveryStation.TOP -> topPlayed(
                plays.value
            ).take(50).filter(requested::accepts).shuffled()

            DiscoveryStation.RECENT -> plays.value.map {
                it.module
            }.filter(requested::accepts).shuffled()

            DiscoveryStation.MIXED -> mixedCandidates(year, requested)

            DiscoveryStation.RECOMMENDED_ONLINE -> onlineRecommendations(year, requested)

            DiscoveryStation.RECOMMENDED -> recommendedModules(
                plays.value,
                favorites.value
            ).filter(requested::accepts).shuffled()

            DiscoveryStation.LOCAL_GENRE -> (plays.value.map { it.module } + favorites.value)
                .distinctBy { it.discoveryKey }.filter(requested::accepts).shuffled()

            DiscoveryStation.UNPLAYED -> unplayedFavorites(plays.value, favorites.value)
                .filter(requested::accepts).shuffled()

            DiscoveryStation.REDISCOVER -> rediscoverModules(
                plays.value,
                System.currentTimeMillis()
            )
                .filter(requested::accepts)
        }
    }

    private suspend fun onlineSampleMatches(seed: Module): List<Module> {
        val metadata = if (seed.onlineSampleQueries().isEmpty() &&
            seed.id > 0 && seed.downloadRoot == "TheModArchive"
        ) {
            service.getModuleById(seed.id).getOrNull()?.module ?: seed
        } else {
            seed
        }
        val local = knownModules.firstOrNull { it.discoveryKey == seed.discoveryKey }
        val queries = (metadata.onlineSampleQueries() + local?.onlineSampleQueries().orEmpty())
            .distinct().take(4)
        if (queries.isEmpty()) return emptyList()
        val matches = linkedMapOf<String, Pair<Module, Int>>()
        for (query in queries) {
            val response = service.searchInstruments(query).getOrThrow()
            for (item in response.module.distinctBy(::discoveryIdentity)) {
                if (item.discoveryKey == seed.discoveryKey ||
                    discoveryIdentity(item) == discoveryIdentity(seed)
                ) {
                    continue
                }
                val key = discoveryIdentity(item)
                val previous = matches[key]
                matches[key] = item to ((previous?.second ?: 0) + 1)
            }
        }
        return matches.values.sortedByDescending { it.second }.map { it.first }
    }

    private fun stationFilter(
        station: DiscoveryStation,
        year: Int?,
        filter: CatalogueFilter
    ): CatalogueFilter =
        filter.forYear(year).let {
            if (station == DiscoveryStation.COMPETITIONS) it.copy(podiumOnly = true) else it
        }

    private val knownModules: List<Module>
        get() = plays.value.map { it.module } + favorites.value

    /** Sample a few different result pages; avoid hammering a remote service or assuming all pages are available. */
    private suspend fun archivePages(
        filter: CatalogueFilter,
        fetch: suspend (Int) -> Result<SearchListResult>
    ): List<Module> {
        val first = fetch(1).getOrThrow()
        val pages = (2..first.totalpages.coerceIn(1, 100_000)).let { range ->
            if (range.isEmpty()) {
                emptyList()
            } else {
                List(4) {
                    Random.nextInt(
                        range.first,
                        range.last + 1
                    )
                }.distinct()
            }
        }
        val candidates = first.module.toMutableList()
        for (page in pages) {
            fetch(page).getOrNull()?.let { candidates.addAll(it.module) }
        }
        return candidates.distinctBy(::discoveryIdentity).filter(filter::accepts).shuffled()
    }

    private suspend fun archiveCandidates(filter: CatalogueFilter): List<Module> {
        val genreId = knownModules.firstOrNull {
            it.genreid > 0 && catalogueSearchKey(it.genretext) == catalogueSearchKey(filter.genre)
        }?.genreid ?: archiveGenreId(filter.genre)
        if (filter.artist.isNotBlank()) {
            val known = (favoriteArtists.value + knownModules.mapNotNull { it.discoveryArtist() })
                .firstOrNull {
                    it.source == "TheModArchive" && it.id > 0 &&
                        catalogueSearchKey(it.alias) == catalogueSearchKey(filter.artist)
                }
            val identified = known ?: service.getArtistSearch(filter.artist, 1).getOrNull()
                ?.listItems?.firstOrNull {
                    catalogueSearchKey(it.alias) == catalogueSearchKey(filter.artist)
                }?.let { DiscoveryArtist("TheModArchive", it.id, it.alias) }
            val items = if (identified != null && identified.id > 0) {
                archivePages(filter) { service.getArtistById(identified.id, it) }
            } else {
                archivePages(filter) { service.searchGuessedArtist(filter.artist, it) }
            }
            if (items.isNotEmpty()) return items
        }
        if (genreId > 0) {
            return archivePages(filter) { service.searchGenre(genreId, it, filter.format) }
        }
        val candidates = mutableListOf<Module>()
        var lastError: Throwable? = null
        repeat(8) {
            val response =
                withTimeoutOrNull(6_000) { service.getRandomModule(filter.format, genreId) }
            response?.fold(
                onSuccess = { if (filter.accepts(it.module)) candidates.add(it.module) },
                onFailure = {
                    if (it is CancellationException) throw it
                    lastError = it
                },
            )
            if (candidates.distinctBy { it.discoveryKey }.size >= 4) {
                return candidates.distinctBy { it.discoveryKey }
            }
        }
        if (candidates.isEmpty()) lastError?.let { throw it }
        return candidates.distinctBy { it.discoveryKey }
    }

    private suspend fun demozooCandidates(year: Int?, filter: CatalogueFilter): List<Module> {
        val author = (favoriteArtists.value + knownModules.mapNotNull { it.discoveryArtist() })
            .firstOrNull {
                it.source == "Demozoo" && it.id > 0 && filter.artist.isNotBlank() &&
                    catalogueSearchKey(it.alias) == catalogueSearchKey(filter.artist)
            }?.id
        return demozoo.randomCandidates(year, filter, author).getOrThrow()
    }

    /** Seed remote discovery with real listening preferences, then exclude everything already heard. */
    private suspend fun onlineRecommendations(year: Int?, filter: CatalogueFilter): List<Module> =
        supervisorScope {
            val anchors = (
                favorites.value +
                    plays.value.sortedByDescending { it.starts }.map { it.module }
                )
                .distinctBy { it.discoveryKey }
            val seed = anchors.filter { it.format.isNotBlank() }.randomOrNull()
            val preference = filter.copy(format = filter.format.ifBlank { seed?.format.orEmpty() })
            val broad = async { mixedCandidates(year, preference) }
            val focused = async {
                try {
                    withTimeoutOrNull(45_000) {
                        val artist = seed?.discoveryArtist()
                        when {
                            filter.artist.isNotBlank() || filter.genre.isNotBlank() -> emptyList()

                            artist?.source == "TheModArchive" && prefs.getApiKey().isNotBlank() ->
                                archiveCandidates(filter.copy(artist = artist.alias))

                            artist?.source == "Demozoo" && prefs.getDemozooKey().isNotBlank() ->
                                demozooCandidates(year, filter.copy(artist = artist.alias))

                            artist?.source == "Modland" ->
                                publicCatalog.modlandRadioCandidates(
                                    filter.copy(artist = artist.alias)
                                ).getOrThrow()

                            !seed?.genretext.isNullOrBlank() && prefs.getApiKey().isNotBlank() ->
                                archiveCandidates(filter.copy(genre = seed?.genretext.orEmpty()))

                            else -> emptyList()
                        }
                    }.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val candidates = broad.await() + focused.await()
            // No local fallback: a fresh-discovery list contains only remote candidates.
            newRecommendations(candidates.filter(filter::accepts), plays.value, favorites.value)
        }

    private suspend fun searchAll(
        query: String,
        page: Int
    ): Result<SearchListResult> = supervisorScope {
        val offline = prefs.getOfflineCatalogueFlow().first()
        suspend fun safe(fetch: suspend () -> Result<SearchListResult>): SearchListResult? =
            try {
                withTimeoutOrNull(35_000) { fetch().getOrNull() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        val results = listOf(
            async { safe { publicCatalog.searchModland(query, page, offlineOnly = offline) } },
            async { safe { publicCatalog.searchScene(query, page, offlineOnly = offline) } },
            async {
                if (!offline &&
                    prefs.getApiKey().isNotBlank()
                ) {
                    safe { service.searchByFileNameOrTitle(query, page) }
                } else {
                    null
                }
            },
            async {
                if (!offline &&
                    prefs.getDemozooKey().isNotBlank()
                ) {
                    safe { demozoo.search(query, page) }
                } else {
                    null
                }
            },
        ).awaitAll().filterNotNull()
        if (results.isEmpty()) {
            return@supervisorScope Result.failure(
                IllegalStateException("No catalogue is available")
            )
        }
        val modules = interleaveRadioSources(
            results.filter { page <= it.totalpages || page == 1 }.map { it.module }
        ).distinctBy { it.discoveryKey }
        Result.success(
            SearchListResult(
                module = modules,
                results = modules.size,
                totalpages = results.maxOf { it.totalpages },
            )
        )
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
            async {
                if (range.genre.isNotBlank() || range.artist.isNotBlank()) {
                    emptyList()
                } else {
                    safe { publicCatalog.sceneRadioCandidates(year, range).getOrThrow() }
                }
            },
            async {
                if (range.genre.isNotBlank() || range.fromYear != null || range.toYear != null) {
                    emptyList()
                } else {
                    safe { publicCatalog.modlandRadioCandidates(range).getOrThrow() }
                }
            },
            async {
                safe {
                    if (range.genre.isNotBlank() || range.maxKiB > 0 ||
                        prefs.getDemozooKey().isBlank()
                    ) {
                        emptyList()
                    } else {
                        demozooCandidates(year, range)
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

    fun playDiscoveredList(
        modules: List<Module>,
        onStarted: () -> Unit,
        onError: (String) -> Unit
    ) = radio.start(
        loadCandidates = { modules.distinctBy(::discoveryIdentity) },
        refreshCandidates = false,
        replayCandidates = false,
        onStarted = onStarted,
        onError = onError,
    )

    /** A read-only local scan, only hashing size-matched indexed files. */
    suspend fun scanLocalDuplicates(): List<List<ModuleEntity>> = withContext(Dispatchers.IO) {
        val candidates = moduleRepo.getAllValidModules()
            .filter { it.fileSize in 1..20L * 1024 * 1024 }
            .distinctBy { it.filePath }.groupBy { it.fileSize }.values.filter { it.size > 1 }
        val matches = linkedMapOf<String, MutableList<ModuleEntity>>()
        for (files in candidates) {
            for (file in files) {
                coroutineContext.ensureActive()
                val sha = try {
                    saf.fileFingerprint(file.uri)?.first
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (sha != null) matches.getOrPut(sha) { mutableListOf() }.add(file)
            }
        }
        matches.values.filter { it.size > 1 }.map { it.toList() }
    }

    fun toggleFavoriteArtist(artist: DiscoveryArtist) {
        viewModelScope.launch { prefs.toggleFavoriteArtist(artist) }
    }

    private fun topPlayed(records: List<DiscoveryPlay>): List<Module> =
        records.sortedByDescending { it.starts }.map { it.module.copy(localStarts = it.starts) }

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

                is ResultRequest.Smart if request.type == SmartList.ONLINE_SAMPLES ->
                    pager(SearchListResult::module) { page ->
                        try {
                            val items = if (page == 1) {
                                request.seed?.let {
                                    onlineSampleMatches(it)
                                }.orEmpty()
                            } else {
                                emptyList()
                            }
                            Result.success(
                                SearchListResult(
                                    module = items,
                                    results = items.size,
                                    totalpages = 1
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }

                is ResultRequest.Smart -> combine(plays, favorites) { records, saved ->
                    val modules = when (request.type) {
                        SmartList.TOP -> if (request.year == null) {
                            topPlayed(records)
                        } else {
                            records
                                .mapNotNull { record ->
                                    val count = record.yearlyStarts[request.year] ?: 0
                                    record.module.copy(localStarts = count).takeIf { count > 0 }
                                }.sortedByDescending { it.localStarts }
                        }

                        SmartList.RECENT -> records.map { it.module }

                        SmartList.RECOMMENDED -> recommendedModules(records, saved)

                        SmartList.UNPLAYED -> unplayedFavorites(records, saved)

                        SmartList.REDISCOVER -> rediscoverModules(
                            records,
                            System.currentTimeMillis()
                        )

                        SmartList.DUPLICATES -> duplicateModules(records, saved)

                        SmartList.ONLINE_SAMPLES -> emptyList()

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

                is ResultRequest.Station -> pager(SearchListResult::module) { page ->
                    val filter = stationFilter(request.station, request.year, request.filter)
                    when (request.station) {
                        DiscoveryStation.COMMUNITY_RATED, DiscoveryStation.REVIEWER_RATED ->
                            service.ratedModules(
                                request.station == DiscoveryStation.REVIEWER_RATED,
                                page,
                                filter.format
                            )
                                .map { result ->
                                    result.copy(module = result.module.filter(filter::accepts))
                                }

                        DiscoveryStation.COMPETITIONS, DiscoveryStation.NEW_RELEASES ->
                            demozoo.search(
                                request.year?.toString().orEmpty(),
                                page,
                                filter = filter
                            )

                        else -> try {
                            val items = stationCandidates(
                                request.station,
                                request.year,
                                request.filter
                            ).take(240)
                            Result.success(
                                SearchListResult(
                                    module = items,
                                    results = items.size,
                                    totalpages = 1
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }
                }

                is ResultRequest.Search if request.type == SearchType.ALL ->
                    pager(SearchListResult::module) { searchAll(request.query, it) }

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
            val metadata = if (module.downloadRoot == "TheModArchive") {
                module.decodedArchiveMetadata()
            } else {
                module
            }
            val exists = checkExists(metadata)
            moduleResultState.update {
                it.copy(
                    result = ModuleResult(module = metadata),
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
                type == SearchType.ALL -> try {
                    val source = mixedCandidates(year, effectiveFilter).randomOrNull()
                    Result.success(
                        SearchListResult(
                            module = listOfNotNull(source),
                            results = if (source ==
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
                            SmartList.ONLINE_SAMPLES -> R.string.discovery_online_samples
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
            val found = saf.findDownloadedModule(
                rootUri = rootUri,
                artist = module.artist,
                filename = module.downloadFilename,
                downloadRoot = module.downloadRoot,
            )
            val oldFilename = module.url.substringAfter('#', "")
            if (found == null && module.downloadRoot == "TheModArchive" &&
                oldFilename.isNotBlank() && oldFilename != module.downloadFilename
            ) {
                saf.findDownloadedModule(
                    rootUri = rootUri,
                    artist = module.artist,
                    filename = oldFilename,
                    downloadRoot = module.downloadRoot,
                )
            } else {
                found
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

private val onlineStations = setOf(
    DiscoveryStation.SCENE, DiscoveryStation.MODLAND, DiscoveryStation.MODARCHIVE,
    DiscoveryStation.DEMOZOO, DiscoveryStation.MIXED, DiscoveryStation.RECOMMENDED_ONLINE,
    DiscoveryStation.COMMUNITY_RATED, DiscoveryStation.REVIEWER_RATED,
    DiscoveryStation.POPULAR_RATED, DiscoveryStation.FAVORITED_RATED,
    DiscoveryStation.COMPETITIONS, DiscoveryStation.NEW_RELEASES,
)

@StringRes
internal fun stationTitle(station: DiscoveryStation): Int = when (station) {
    DiscoveryStation.SCENE -> R.string.discovery_scene_source
    DiscoveryStation.MODLAND -> R.string.discovery_modland_source
    DiscoveryStation.MODARCHIVE -> R.string.discovery_archive_source
    DiscoveryStation.DEMOZOO -> R.string.discovery_demozoo_source
    DiscoveryStation.MIXED -> R.string.discovery_mixed_radio
    DiscoveryStation.FAVORITES -> R.string.discovery_favorites
    DiscoveryStation.TOP -> R.string.discovery_top
    DiscoveryStation.RECENT -> R.string.discovery_recent
    DiscoveryStation.LOCAL_GENRE -> R.string.discovery_local_genres
    DiscoveryStation.RECOMMENDED -> R.string.discovery_recommended
    DiscoveryStation.RECOMMENDED_ONLINE -> R.string.discovery_online_recommended
    DiscoveryStation.COMMUNITY_RATED -> R.string.discovery_community_rated
    DiscoveryStation.REVIEWER_RATED -> R.string.discovery_reviewer_rated
    DiscoveryStation.POPULAR_RATED -> R.string.discovery_popular_sample
    DiscoveryStation.FAVORITED_RATED -> R.string.discovery_favorited_sample
    DiscoveryStation.COMPETITIONS -> R.string.discovery_competitions
    DiscoveryStation.NEW_RELEASES -> R.string.discovery_latest
    DiscoveryStation.UNPLAYED -> R.string.discovery_unplayed
    DiscoveryStation.REDISCOVER -> R.string.discovery_rediscover
}
