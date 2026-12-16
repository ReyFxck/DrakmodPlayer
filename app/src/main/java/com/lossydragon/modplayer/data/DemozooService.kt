package com.lossydragon.modplayer.data

import android.os.SystemClock
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.Artist
import com.lossydragon.modplayer.model.ArtistInfo
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.SearchListResult
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.net.URI
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
        val year = query.toIntOrNull()?.takeIf { it in 1987..2100 }
        val response = fetch(page, year, query.takeIf { year == null }, author)
        response.toResult(year, filter)
    }

    suspend fun randomCandidates(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<List<Module>> = request {
        val first = fetch(1, year)
        val pageCount = ((first.count + 99) / 100).coerceAtLeast(1)
        val pages = (listOf(1) + List(3) { Random.nextInt(1, pageCount + 1) }).distinct()
        val candidates = first.toResult(year, filter).module.toMutableList()
        for (page in pages.drop(1)) {
            candidates.addAll(fetch(page, year).toResult(year, filter).module)
        }
        candidates.distinctBy { it.url }.shuffled()
    }

    suspend fun random(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = randomCandidates(year, filter).map {
        val module = it.randomOrNull()
        SearchListResult(module = listOfNotNull(module), results = if (module == null) 0 else 1)
    }

    private suspend fun fetch(
        page: Int,
        year: Int? = null,
        title: String? = null,
        author: Int? = null
    ): DemozooPage = requestLock.withLock {
        val key = prefs.getDemozooKey()
        require(key.isNotBlank()) { "Configure your Demozoo API key in Downloads settings" }
        val wait = 1100L - (SystemClock.elapsedRealtime() - lastRequest)
        if (wait > 0) delay(wait)
        lastRequest = SystemClock.elapsedRealtime()
        client.prepareGet("https://demozoo.org/api/v1/productions/") {
            header("Authorization", "Api-Key $key")
            header("Accept", "application/json")
            parameter("supertype", "music")
            parameter("ordering", "-release_date_date")
            parameter("fields", "id,title,release_date,author_nicks,download_links,demozoo_url")
            parameter("page", page.coerceAtLeast(1))
            if (year != null) {
                parameter("released_since", "$year-01-01")
                parameter("released_before", "${year + 1}-01-01")
            }
            if (!title.isNullOrBlank()) parameter("title", title.trim())
            if (author != null) parameter("author", author)
        }.execute { response ->
            require(response.status.value == 200) {
                "Demozoo HTTP ${response.status.value}"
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
            json.decodeFromString<DemozooPage>(bytes.toString(Charsets.UTF_8.name()))
        }
    }

    private suspend fun <T> request(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never pass HTTP request or authentication details to a log or snackbar.
                Result.failure(IllegalStateException("Demozoo unavailable; verify your key"))
            }
        }
}

@Serializable
internal data class DemozooPage(
    val count: Int = 0,
    val next: String? = null,
    val results: List<DemozooProduction> = emptyList()
) {
    fun toResult(year: Int? = null, filter: CatalogueFilter = CatalogueFilter()) = SearchListResult(
        results = count,
        totalpages = ((count + 99) / 100).coerceAtLeast(1),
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
                songtitle = title.ifBlank { filename },
                filename = filename,
                format = format,
                date = releaseDate.orEmpty(),
                url = url,
                infopage = "https://demozoo.org/productions/$id/",
                artistInfo = ArtistInfo(
                    artist = authors.map {
                        Artist(alias = it.name, id = it.releaser?.id ?: 0)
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
        raw.substringAfterLast('#')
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
