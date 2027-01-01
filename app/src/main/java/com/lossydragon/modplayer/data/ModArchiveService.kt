package com.lossydragon.modplayer.data

import android.os.SystemClock
import com.lossydragon.modplayer.BuildConfig
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.ArtistResult
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.model.TypeResult
import com.lossydragon.modplayer.util.catalogueQueryVariants
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.adaptivity.xmlutil.serialization.XML
import timber.log.Timber

class ModArchiveService(private val client: HttpClient, private val prefs: AppPreferences) {
    private val requestLock = Mutex()
    private var lastRequest = 0L
    private val searchLock = Mutex()
    private val selectedQueries = linkedMapOf<Pair<String, String>, String>()

    private suspend fun <T : TypeResult> searchVariants(
        kind: String,
        query: String,
        page: Int?,
        hasItems: (T) -> Boolean,
        fetch: suspend (String) -> Result<T>
    ): Result<T> {
        val variants = catalogueQueryVariants(query).ifEmpty { listOf(query.trim()) }
        val key = kind to query
        if ((page ?: 1) > 1) {
            val selected = searchLock.withLock { selectedQueries[key] } ?: variants.first()
            return fetch(selected)
        }
        // Keep later pages on the same query; do not jump to another spelling mid-list.
        var last: Result<T>? = null
        for (variant in variants) {
            val result = fetch(variant)
            if (result.isFailure) return result
            last = result
            if (result.getOrNull()?.let(hasItems) == true) {
                searchLock.withLock {
                    selectedQueries.remove(key)
                    selectedQueries[key] = variant
                    if (selectedQueries.size > 64) {
                        selectedQueries.remove(selectedQueries.keys.first())
                    }
                }
                return result
            }
        }
        searchLock.withLock { selectedQueries.remove(key) }
        return checkNotNull(last)
    }

    /** The site publishes its real download/favorite charts separately from the XML rating API. */
    suspend fun officialChart(
        favorites: Boolean,
        page: Int,
        format: String
    ): Result<SearchListResult> = try {
        val response = requestLock.withLock {
            val wait = 1100L - (SystemClock.elapsedRealtime() - lastRequest)
            if (wait > 0) delay(wait)
            lastRequest = SystemClock.elapsedRealtime()
            client.get("https://modarchive.org/index.php") {
                accept(ContentType.Text.Html)
                if (favorites) {
                    parameter("request", "view_top_favourites")
                } else {
                    parameter("request", "view_chart")
                    parameter("query", "tophits")
                }
                parameter("page", page.coerceAtLeast(1))
            }.bodyAsText()
        }
        require(response.length <= 2 * 1024 * 1024) { "Chart response too large" }
        Result.success(parseModArchiveChart(response, page, favorites, format))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ResponseException) {
        Result.failure(IllegalStateException("Mod Archive chart HTTP ${e.response.status.value}"))
    } catch (_: Exception) {
        Result.failure(IllegalStateException("Mod Archive chart unavailable; try again later"))
    }

    private suspend inline fun <reified T : TypeResult> executeRequest(
        request: String,
        vararg params: Pair<String, Any?>
    ): Result<T> {
        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) {
            return Result.failure(
                IllegalStateException("Configure your Mod Archive API key in Downloads settings"),
            )
        }
        return try {
            if (BuildConfig.DEBUG) Timber.d("request=$request ${params.toList()}")
            val response = requestLock.withLock {
                val wait = 1100L - (SystemClock.elapsedRealtime() - lastRequest)
                if (wait > 0) delay(wait)
                lastRequest = SystemClock.elapsedRealtime()
                client.get("/xml-tools.php") {
                    accept(ContentType.Application.Xml)
                    parameter("key", apiKey)
                    parameter("request", request)
                    params.forEach { (key, value) -> if (value != null) parameter(key, value) }
                }.bodyAsText()
            }

            val data: T = XML.decodeFromString(response)
            val apiError = data.error
            if (!apiError.isNullOrEmpty() && !isEmptySearchResponse(request, apiError)) {
                Result.failure(IllegalStateException(apiError.replace(apiKey, "[redacted]")))
            } else {
                Result.success(data.decodedArchiveResult())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            // Ktor's exception text includes the request URL, including the API key.
            Result.failure(IllegalStateException("Mod Archive HTTP ${e.response.status.value}"))
        } catch (_: Exception) {
            Result.failure(IllegalStateException("Could not complete the Mod Archive request"))
        }
    }

    suspend fun getArtistById(id: Int, page: Int? = null): Result<SearchListResult> =
        executeRequest("view_modules_by_artistid", "query" to id, "page" to page)

    suspend fun getArtistSearch(query: String, page: Int? = null): Result<ArtistResult> =
        searchVariants<ArtistResult>(
            "artist",
            query,
            page,
            { it.listItems.isNotEmpty() }
        ) { variant ->
            executeRequest("search_artist", "query" to variant, "page" to page)
        }

    suspend fun getModuleById(id: Int): Result<ModuleResult> =
        executeRequest("view_by_moduleid", "query" to id)

    suspend fun getRandomModule(format: String = "", genreId: Int = 0): Result<ModuleResult> =
        executeRequest(
            "random",
            "format" to format.takeIf { it in archiveFormats },
            "genreid" to genreId.takeIf { it > 0 },
        )

    suspend fun searchGenre(genreId: Int, page: Int, format: String): Result<SearchListResult> =
        executeRequest(
            "search",
            "type" to "genre",
            "query" to genreId,
            "page" to page,
            "format" to format.takeIf { it in archiveFormats },
        )

    suspend fun searchGuessedArtist(alias: String, page: Int): Result<SearchListResult> =
        searchVariants<SearchListResult>(
            "guessed-artist",
            alias,
            page,
            { it.module.isNotEmpty() }
        ) { variant ->
            executeRequest("view_modules_by_guessed_artist", "query" to variant, "page" to page)
        }

    /** The documented rating browse API is available separately from permission-limited charts. */
    suspend fun ratedModules(
        reviewer: Boolean,
        page: Int,
        format: String,
        rating: Int = 10
    ): Result<SearchListResult> =
        executeRequest(
            if (reviewer) "view_by_rating_reviews" else "view_by_rating_comments",
            "query" to rating.coerceIn(1, 10),
            "page" to page,
            "format" to format.takeIf { it in archiveFormats },
        )

    suspend fun searchInstruments(query: String, page: Int = 1): Result<SearchListResult> =
        executeRequest("search", "type" to "module_instruments", "query" to query, "page" to page)

    suspend fun searchByFileNameOrTitle(
        query: String,
        page: Int? = null
    ): Result<SearchListResult> =
        searchVariants<SearchListResult>(
            "title",
            query,
            page,
            { it.module.isNotEmpty() }
        ) { variant ->
            executeRequest(
                "search",
                "type" to "filename_or_songtitle",
                "query" to variant,
                "page" to page,
            )
        }
}

/** Some catalogue searches report zero matches as an error rather than an empty XML list. */
private fun isEmptySearchResponse(request: String, message: String): Boolean =
    request in setOf("search", "search_artist", "view_modules_by_guessed_artist") &&
        message.trim().trimEnd('.', '!').lowercase() in setOf(
            "no results",
            "no results found",
            "no matches found",
            "no modules found",
            "no artists found",
            "no matching modules found"
        )

private val archiveFormats = setOf(
    "669", "AHX", "DMF", "HVL", "IT", "MED", "MO3", "MOD", "MTM", "OCT", "OKT", "S3M", "STM", "XM"
)
