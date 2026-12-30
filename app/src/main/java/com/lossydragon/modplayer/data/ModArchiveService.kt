package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.BuildConfig
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.ArtistResult
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.model.TypeResult
import com.lossydragon.modplayer.util.artistSearchFallback
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import nl.adaptivity.xmlutil.serialization.XML
import timber.log.Timber

class ModArchiveService(private val client: HttpClient, private val prefs: AppPreferences) {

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
            val response = client.get("/xml-tools.php") {
                accept(ContentType.Application.Xml)
                parameter("key", apiKey)
                parameter("request", request)
                params.forEach { (key, value) -> if (value != null) parameter(key, value) }
            }.bodyAsText()

            val data: T = XML.decodeFromString(response)
            val apiError = data.error
            if (!apiError.isNullOrEmpty()) {
                Result.failure(IllegalStateException(apiError.replace(apiKey, "[redacted]")))
            } else {
                Result.success(data)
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

    suspend fun getArtistSearch(query: String, page: Int? = null): Result<ArtistResult> {
        val exact = executeRequest<ArtistResult>("search_artist", "query" to query, "page" to page)
        val fallback = artistSearchFallback(query)
        val artistResult = exact.getOrNull()
        if (artistResult != null && artistResult.total_results == 0 &&
            artistResult.listItems.isEmpty() &&
            fallback.isNotBlank() && !fallback.equals(query, ignoreCase = true)
        ) {
            return executeRequest("search_artist", "query" to fallback, "page" to page)
        }
        return exact
    }

    suspend fun getModuleById(id: Int): Result<ModuleResult> =
        executeRequest("view_by_moduleid", "query" to id)

    suspend fun getRandomModule(): Result<ModuleResult> = executeRequest("random")

    suspend fun ratedModules(page: Int, reviews: Boolean = false): Result<SearchListResult> =
        executeRequest(
            if (reviews) "view_by_rating_reviews" else "view_by_rating_comments",
            "query" to 10,
            "page" to page,
        )

    suspend fun searchGenre(id: Int, page: Int = 1): Result<SearchListResult> =
        executeRequest("search", "type" to "genre", "query" to id, "page" to page)

    suspend fun guessedArtist(alias: String, page: Int = 1): Result<SearchListResult> =
        executeRequest("view_modules_by_guessed_artist", "query" to alias, "page" to page)

    suspend fun searchByFileNameOrTitle(
        query: String,
        page: Int? = null
    ): Result<SearchListResult> =
        executeRequest(
            "search",
            "type" to "filename_or_songtitle",
            "query" to query,
            "page" to page,
        )
}
