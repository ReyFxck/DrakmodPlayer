package com.lossydragon.modplayer.data

import android.os.SystemClock
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.Artist
import com.lossydragon.modplayer.model.ArtistInfo
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.util.catalogueQueryVariants
import com.lossydragon.modplayer.util.decodeCatalogueText
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.net.URI
import java.time.YearMonth
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Demozoo's official v1 production filters and field projection; no scraping. */
class DemozooService(private val client: HttpClient, private val prefs: AppPreferences) {
    private val requestLock = Mutex()
    private var lastRequest = 0L
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(
        query: String,
        page: Int,
        author: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = request {
        val title = decodeCatalogueText(query).trim()
        val year = title.toIntOrNull()?.takeIf { it in 1987..2100 }
        val response = fetch(page, year, title.takeIf { year == null }, author, filter)
        val exact = response.toResult(year, filter, page)
        if (page == 1 && year == null && author == null && title.isNotBlank() &&
            exact.module.isEmpty() && response.next == null
        ) {
            // The v1 title filter is exact. Public live suggestions expose at most ten
            // production IDs per query. Retry spelling variants only on a successful empty result.
            var modules = emptyList<Module>()
            val seen = mutableSetOf<Int>()
            val variants = catalogueQueryVariants(title)
                .filter { decodeCatalogueText(it) == it }.take(3)
            for (variant in variants) {
                modules = prefixCandidates(variant, seen).filter(filter::accepts)
                if (modules.isNotEmpty() || seen.size >= 10) break
            }
            SearchListResult(module = modules, results = modules.size, totalpages = 1)
        } else {
            exact
        }
    }

    suspend fun randomCandidates(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter(),
        author: Int? = null
    ): Result<List<Module>> = request {
        val first = fetch(1, year, author = author, filter = filter)
        val pageSize = first.results.size.coerceAtLeast(1)
        val pageCount = ((first.count + pageSize - 1) / pageSize).coerceAtLeast(1)
        // Random pages first: the previous implementation always returned page one
        // as soon as it had twelve results, making every station repeat latest uploads.
        val pages = List(12) { Random.nextInt(1, pageCount + 1) }.distinct()
        val candidates = mutableListOf<Module>()
        for (page in pages) {
            if (page == 1) {
                candidates.addAll(first.toResult(year, filter).module)
                continue
            }
            try {
                withTimeoutOrNull(8_000) {
                    fetch(
                        page,
                        year,
                        author = author,
                        filter = filter
                    ).toResult(year, filter).module
                }?.let(candidates::addAll)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep already discovered playable links if another page fails.
            }
            if (candidates.size >= 48) break
        }
        if (candidates.isEmpty()) candidates.addAll(first.toResult(year, filter).module)
        candidates.distinctBy { it.downloadUrl.substringBefore('#') }.shuffled()
    }

    suspend fun random(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = randomCandidates(year, filter).map {
        val module = it.randomOrNull()
        SearchListResult(module = listOfNotNull(module), results = if (module == null) 0 else 1)
    }

    suspend fun releases(month: YearMonth, page: Int): Result<SearchListResult> = request {
        val response = fetch(page, month = month).toResult(page = page)
        response.copy(module = response.module.filter { it.date.take(7) == month.toString() })
    }

    private suspend fun fetch(
        page: Int,
        year: Int? = null,
        title: String? = null,
        author: Int? = null,
        filter: CatalogueFilter = CatalogueFilter(),
        month: YearMonth? = null
    ): DemozooPage = json.decodeFromString(
        requestBytes("https://demozoo.org/api/v1/productions/", authenticated = true) {
            parameter("supertype", "music")
            parameter("ordering", "-release_date_date")
            parameter("fields", FIELDS)
            parameter("page", page.coerceAtLeast(1))
            val firstYear = year ?: filter.fromYear
            val lastYear = year ?: filter.toYear
            if (month != null) {
                parameter("released_since", month.atDay(1).toString())
                parameter("released_before", month.plusMonths(1).atDay(1).toString())
            } else {
                if (firstYear != null) parameter("released_since", "$firstYear-01-01")
                if (lastYear != null) parameter("released_before", "${lastYear + 1}-01-01")
            }
            if (!title.isNullOrBlank()) parameter("title", title.trim())
            if (author != null) parameter("author", author)
            if (filter.podiumOnly) parameter("competition_placing_min", 3)
        },
    )

    private suspend fun prefixCandidates(query: String, seen: MutableSet<Int>): List<Module> {
        val suggestions = json.decodeFromString<List<DemozooSuggestion>>(
            requestBytes("https://demozoo.org/search/live/", authenticated = false) {
                parameter("q", query.trim().take(120))
                parameter("category", "music")
            },
        )
        val tracks = mutableListOf<Module>()
        for (id in musicSuggestionIds(suggestions)) {
            if (seen.size >= 10) break
            if (!seen.add(id)) continue
            try {
                val production = json.decodeFromString<DemozooProduction>(
                    requestBytes(
                        "https://demozoo.org/api/v1/productions/$id/",
                        authenticated = true
                    ) {
                        parameter("fields", FIELDS)
                    },
                )
                tracks.addAll(production.toModules())
            } catch (e: CancellationException) {
                throw e
            } catch (e: DemozooFailure) {
                // An obsolete suggestion must not hide the remaining productions.
                if (e.message != "Demozoo HTTP 404") throw e
            }
        }
        return tracks.distinctBy { it.url }
    }

    /** Rate limit both API and public suggestions; never put a credential in the URL or logs. */
    private suspend fun requestBytes(
        url: String,
        authenticated: Boolean,
        configure: HttpRequestBuilder.() -> Unit
    ): String = requestLock.withLock {
        val key = if (authenticated) {
            prefs.getDemozooKey().also {
                if (it.isBlank()) {
                    throw DemozooFailure(
                        "Configure the Demozoo key in Downloads settings"
                    )
                }
            }
        } else {
            ""
        }
        val wait = 1100L - (SystemClock.elapsedRealtime() - lastRequest)
        if (wait > 0) delay(wait)
        lastRequest = SystemClock.elapsedRealtime()
        client.prepareGet(url) {
            if (authenticated) header("Authorization", "Api-Key $key")
            header("Accept", "application/json")
            configure()
        }.execute { response ->
            if (response.status.value != 200) {
                throw DemozooFailure(
                    when (response.status.value) {
                        401, 403 -> "Demozoo rejected the API key (HTTP ${response.status.value})"
                        429 -> "Demozoo request limit reached; try again later"
                        else -> "Demozoo HTTP ${response.status.value}"
                    },
                )
            }
            val stream = response.bodyAsChannel()
            val buffer = ByteArray(16 * 1024)
            val bytes = ByteArrayOutputStream()
            while (!stream.isClosedForRead) {
                val read = stream.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                require(bytes.size() + read <= 4 * 1024 * 1024) {
                    "Demozoo response too large"
                }
                bytes.write(buffer, 0, read)
            }
            bytes.toString(Charsets.UTF_8.name())
        }
    }

    private companion object {
        const val FIELDS = "id,title,release_date,author_nicks,download_links,demozoo_url"
    }

    private suspend fun <T> request(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: DemozooFailure) {
                Result.failure(e)
            } catch (_: Exception) {
                // Never pass HTTP request or authentication details to a log or snackbar.
                Result.failure(IllegalStateException("Demozoo unavailable; verify your key"))
            }
        }
}

private class DemozooFailure(message: String) : IllegalStateException(message)

@Serializable
internal data class DemozooSuggestion(val type: String = "", val url: String = "")

internal fun musicSuggestionIds(suggestions: List<DemozooSuggestion>): List<Int> =
    suggestions.asSequence()
        .filter { it.type == "music" }
        .mapNotNull {
            Regex("^/productions/([0-9]+)/?$").matchEntire(it.url)
                ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { id -> id > 0 }
        }
        .distinct().take(10).toList()

@Serializable
internal data class DemozooPage(
    val count: Int = 0,
    val next: String? = null,
    val results: List<DemozooProduction> = emptyList()
) {
    fun toResult(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter(),
        page: Int = 1
    ) = SearchListResult(
        results = count,
        totalpages = if (next == null) {
            page.coerceAtLeast(1)
        } else {
            val pageSize = results.size.coerceAtLeast(1)
            maxOf(page + 1, ((count.toLong() + pageSize - 1) / pageSize).toInt())
        },
        module = results.flatMap(DemozooProduction::toModules)
            .filter { year == null || it.date.take(4).toIntOrNull() == year }
            .filter(filter::accepts)
            .distinctBy { it.url },
    )
}

@Serializable
internal data class DemozooProduction(
    val id: Int = 0,
    val title: String = "",
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("author_nicks") val authors: List<DemozooNick> = emptyList(),
    @SerialName("download_links") val links: List<DemozooLink> = emptyList()
) {
    fun toModules(): List<Module> = links.mapNotNull { link ->
        demozooModuleLink(link.url)?.let { (url, filename, format) ->
            Module(
                id = url.hashCode(),
                catalogue = "Demozoo",
                songtitle = decodeCatalogueText(title).ifBlank { filename },
                filename = filename,
                format = format,
                date = releaseDate.orEmpty(),
                url = url,
                infopage = "https://demozoo.org/productions/$id/",
                artistInfo = ArtistInfo(
                    artist = authors.map {
                        Artist(alias = decodeCatalogueText(it.name), id = it.releaser?.id ?: 0)
                    },
                ),
            )
        }
    }.distinctBy { it.url }
}

@Serializable
internal data class DemozooNick(val name: String = "", val releaser: DemozooReleaser? = null)

@Serializable
internal data class DemozooReleaser(val id: Int = 0)

@Serializable
internal data class DemozooLink(val url: String = "")

/** Accept only standalone tracked files on known public archive hosts. */
internal fun demozooModuleLink(raw: String): Triple<String, String, String>? = runCatching {
    val uri = moduleDownloadUri(raw)
    val host = uri.host.lowercase()
    if (uri.port != -1 || host !in setOf(
            "files.scene.org",
            "archive.scene.org",
            "modland.com",
            "ftp.modland.com",
            "demozoo.org",
            "api.modarchive.org",
            "modarchive.org",
        )
    ) {
        return@runCatching null
    }
    val path = uri.path
    val file = if (host.endsWith("modarchive.org") && '#' in raw) {
        val fragment = raw.substringAfter('#')
        runCatching {
            java.net.URLDecoder.decode(fragment.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(fragment)
    } else {
        path.substringAfterLast('/')
    }
    if (file.isBlank() || file.length > 200 || file.any { it.isISOControl() || it == '/' }) {
        return@runCatching null
    }
    val extension = file.substringAfterLast('.', "").lowercase()
    if (extension !in trackerExtensions) return@runCatching null
    val url = if (host == "files.scene.org" && path.startsWith("/view/")) {
        URI("https", host, "/get/" + path.removePrefix("/view/"), null).toASCIIString()
    } else {
        uri.toASCIIString()
    }
    Triple(url, file, extension.uppercase())
}.getOrNull()
