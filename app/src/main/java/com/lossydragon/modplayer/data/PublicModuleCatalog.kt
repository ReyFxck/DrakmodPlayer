package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.core.Constants
import com.lossydragon.modplayer.model.ArtistInfo
import com.lossydragon.modplayer.model.GuessedArtists
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.util.catalogueSearchKey
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Public, token-free catalogues also used by Aura Player. No audio conversion. */
class PublicModuleCatalog(private val client: HttpClient, cacheDir: File) {
    init {
        cacheDir.mkdirs()
    }
    private val index = File(cacheDir, "modland-allmods.zip")
    private val indexLock = Mutex()
    private val sceneIndex = File(cacheDir, "scene-ls-lR.gz")
    private val sceneLock = Mutex()
    private var cachedSceneIndex: List<Module>? = null
    private var cachedSceneAt = 0L
    private val sceneJson = Json { ignoreUnknownKeys = true }

    suspend fun searchModland(
        query: String,
        page: Int,
        artistOnly: Boolean = false,
        offlineOnly: Boolean = false
    ): Result<SearchListResult> = search {
        indexLock.withLock {
            if (offlineOnly) {
                check(index.isFile) { "Download the Modland catalogue first" }
            } else {
                refreshIndex()
            }
            ZipFile(index).use { zip ->
                val entry = zip.entries().asSequence().firstOrNull {
                    !it.isDirectory && it.name.substringAfterLast('/').equals("allmods.txt", true)
                } ?: error("Modland catalogue has no allmods.txt")
                require(entry.size in 1..MAX_TEXT_BYTES) { "Modland catalogue is too large" }
                zip.getInputStream(entry).bufferedReader().use { reader ->
                    val matches = mutableListOf<Module>()
                    val terms = catalogueSearchKey(query).split(Regex("\\s+"))
                        .filter { it.isNotBlank() }
                    var total = 0
                    var readChars = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = reader.readLine() ?: break
                        readChars += line.length + 1
                        require(readChars <= MAX_TEXT_BYTES) { "Modland catalogue is too large" }
                        val path = line.substringAfter('\t', "")
                        val searchPath = catalogueSearchKey(path)
                        if (!terms.all { searchPath.contains(it) }) continue
                        val module = modlandModule(line) ?: continue
                        val exactArtist = catalogueSearchKey(module.artist)
                        if (artistOnly && exactArtist != catalogueSearchKey(query)) continue
                        if (total / PAGE_SIZE + 1 == page) matches.add(module)
                        total++
                    }
                    pageResult(matches, total)
                }
            }
        }
    }

    suspend fun searchScene(
        query: String,
        page: Int,
        offlineOnly: Boolean = false
    ): Result<SearchListResult> = search {
        val matches = if (offlineOnly) {
            searchSceneIndex(query)
        } else {
            try {
                fetchSceneModules(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!sceneIndex.isFile) throw e
                searchSceneIndex(query)
            }
        }
        val offset = ((page - 1) * PAGE_SIZE).coerceAtLeast(0)
        pageResult(matches.drop(offset).take(PAGE_SIZE), matches.size)
    }

    private suspend fun searchSceneIndex(query: String): List<Module> {
        val modules = sceneLock.withLock {
            cachedSceneIndex ?: readSceneFile(sceneIndex).also {
                cachedSceneIndex = it
                cachedSceneAt = sceneIndex.lastModified()
            }
        }
        val terms = catalogueSearchKey(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        return modules.filter { module ->
            val searchable =
                catalogueSearchKey("${module.filename} ${module.songtitle} ${module.url}")
            terms.all { searchable.contains(it) }
        }
    }

    /** Persist indexes, not the audio files themselves. */
    suspend fun prepareOfflineCatalogues(): Result<Pair<Int, Long>> = search {
        indexLock.withLock { refreshIndex() }
        val sceneCount = sceneModules().size
        sceneCount to (index.length() + sceneIndex.length())
    }

    private suspend fun fetchSceneModules(query: String): List<Module> {
        val bytes = fetchBytes("https://files.scene.org/api/search/", MAX_JSON_BYTES) {
            parameter("q", query.take(90))
        }
        val response = sceneJson.decodeFromString<SceneResponse>(
            bytes.decodeToString(),
        )
        check(response.success) { "Scene.org search unavailable" }
        return response.files.take(1500).mapNotNull {
            sceneModule(it.fullPath, it.size)
        }.distinctBy { it.url }
    }

    /** An event's archive year is not necessarily the exact composition date. */
    suspend fun searchSceneYear(
        year: Int,
        page: Int,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = search {
        val matches = sceneYearModules(year, filter)
        val offset = ((page - 1) * PAGE_SIZE).coerceAtLeast(0)
        pageResult(matches.drop(offset).take(PAGE_SIZE), matches.size)
    }

    suspend fun randomSceneYear(
        year: Int,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = search {
        val module = sceneYearModules(year, filter).randomOrNull()
        pageResult(listOfNotNull(module), if (module == null) 0 else 1)
    }

    /** One refresh serves all years, random queues and formats without repeated API queries. */
    private suspend fun sceneModules(): List<Module> = sceneLock.withLock {
        val now = System.currentTimeMillis()
        val cached = cachedSceneIndex
        if (cached != null && now - cachedSceneAt in 0L until SCENE_CACHE_MS) {
            return@withLock cached
        }
        val pending = File(sceneIndex.parentFile, "scene-ls-lR.pending")
        val fresh = sceneIndex.isFile && now - sceneIndex.lastModified() in 0L until SCENE_CACHE_MS
        val disk = if (fresh) {
            try {
                readSceneFile(sceneIndex).takeIf { it.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                sceneIndex.delete()
                null
            }
        } else {
            null
        }
        val modules = try {
            disk ?: run {
                val bytes = fetchBytes(
                    "https://archive.scene.org/ls-lR.gz",
                    MAX_ZIP_BYTES,
                    requestTimeout = 120_000,
                )
                pending.writeBytes(bytes)
                val parsed = readSceneFile(pending)
                check(parsed.isNotEmpty()) { "Scene.org index contains no supported modules" }
                check(pending.renameTo(sceneIndex)) { "Could not save Scene.org index" }
                parsed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cached ?: if (sceneIndex.isFile && !fresh) readSceneFile(sceneIndex) else throw e
        } finally {
            pending.delete()
        }
        check(modules.isNotEmpty()) { "Scene.org index contains no supported modules" }
        cachedSceneIndex = modules
        cachedSceneAt = now
        modules
    }

    private suspend fun readSceneFile(file: File): List<Module> {
        val context = kotlinx.coroutines.currentCoroutineContext()
        return GZIPInputStream(file.inputStream().buffered()).bufferedReader().use { reader ->
            readSceneArchive(reader) { context.ensureActive() }
        }
    }

    private suspend fun sceneYearModules(year: Int, filter: CatalogueFilter): List<Module> {
        require(year in 1987..2100)
        return sceneModules().filter { it.date == year.toString() && filter.accepts(it) }
    }

    /** Random candidates are unique so a station need not keep repeating the same song. */
    suspend fun sceneRadioCandidates(
        year: Int? = null,
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<List<Module>> = withContext(Dispatchers.IO) {
        try {
            val tracks = if (year != null) {
                sceneYearModules(year, filter)
            } else {
                sceneModules().filter(filter::accepts)
            }
            Result.success(tracks.shuffled())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** A bounded reservoir from the complete Modland catalogue for radio stations. */
    suspend fun modlandRadioCandidates(filter: CatalogueFilter): Result<List<Module>> =
        withContext(Dispatchers.IO) {
            try {
                val candidates = indexLock.withLock {
                    refreshIndex()
                    ZipFile(index).use { zip ->
                        val entry = zip.entries().asSequence().first {
                            !it.isDirectory && it.name.substringAfterLast('/') == "allmods.txt"
                        }
                        require(entry.size in 1..MAX_TEXT_BYTES)
                        zip.getInputStream(entry).bufferedReader().use { reader ->
                            val pool = mutableListOf<Module>()
                            var count = 0
                            var chars = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val line = reader.readLine() ?: break
                                chars += line.length + 1
                                require(chars <= MAX_TEXT_BYTES)
                                val module = modlandModule(line) ?: continue
                                if (!filter.accepts(module)) continue
                                count++
                                if (pool.size < 96) {
                                    pool.add(module)
                                } else {
                                    val slot = Random.nextInt(count)
                                    if (slot < pool.size) pool[slot] = module
                                }
                            }
                            pool.distinctBy { it.url }.shuffled()
                        }
                    }
                }
                Result.success(candidates)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun randomModland(
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = search {
        indexLock.withLock {
            refreshIndex()
            ZipFile(index).use { zip ->
                val entry = zip.entries().asSequence().first { item ->
                    !item.isDirectory &&
                        item.name.substringAfterLast('/').equals("allmods.txt", true)
                }
                require(entry.size in 1..MAX_TEXT_BYTES)
                zip.getInputStream(entry).bufferedReader().use { reader ->
                    var selected: Module? = null
                    var count = 0
                    var readChars = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = reader.readLine() ?: break
                        readChars += line.length + 1
                        require(readChars <= MAX_TEXT_BYTES)
                        val module = modlandModule(line) ?: continue
                        if (filter.accepts(module) &&
                            Random.nextInt(++count) == 0
                        ) {
                            selected = module
                        }
                    }
                    pageResult(listOfNotNull(selected), if (selected == null) 0 else 1)
                }
            }
        }
    }

    suspend fun randomScene(
        filter: CatalogueFilter = CatalogueFilter()
    ): Result<SearchListResult> = search {
        val module = sceneModules().filter(filter::accepts).randomOrNull()
        pageResult(listOfNotNull(module), if (module == null) 0 else 1)
    }

    private suspend fun refreshIndex() {
        if (index.isFile && System.currentTimeMillis() - index.lastModified() < WEEK_MS) return
        val pending = File(index.parentFile, "modland-allmods.pending")
        try {
            val bytes = fetchBytes("https://modland.com/allmods.zip", MAX_ZIP_BYTES)
            pending.writeBytes(bytes)
            ZipFile(pending).use { zip ->
                require(
                    zip.entries().asSequence().any {
                        !it.isDirectory &&
                            it.name.substringAfterLast('/').equals("allmods.txt", true) &&
                            it.size in 1..MAX_TEXT_BYTES
                    }
                ) { "Invalid Modland catalogue" }
            }
            check(pending.renameTo(index)) { "Could not save Modland catalogue" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!index.isFile) throw e
            // Keep the previous valid index when an update is unavailable.
        } finally {
            pending.delete()
        }
    }

    private suspend fun fetchBytes(
        url: String,
        maxBytes: Int,
        requestTimeout: Long = 30_000,
        configure: HttpRequestBuilder.() -> Unit = {}
    ): ByteArray = client.withModuleResponse(
        url,
        requestTimeout = requestTimeout,
        configure = configure,
    ) { response ->
        val channel = response.bodyAsChannel()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (!channel.isClosedForRead) {
            val count = channel.readAvailable(buffer, 0, buffer.size)
            if (count < 0) break
            require(output.size() + count <= maxBytes) { "Catalogue response too large" }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }

    private suspend fun <T> search(
        block: suspend CoroutineScope.() -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

@Serializable
private data class SceneResponse(
    val success: Boolean = false,
    val files: List<SceneFile> = emptyList()
)

@Serializable
private data class SceneFile(val fullPath: String = "", val size: Long = 0)

private const val PAGE_SIZE = 25
private const val MAX_ZIP_BYTES = 16 * 1024 * 1024
private const val MAX_TEXT_BYTES = 130L * 1024 * 1024
private const val MAX_JSON_BYTES = 2 * 1024 * 1024
private const val MAX_MODULE_BYTES = 20L * 1024 * 1024
private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
private const val SCENE_CACHE_MS = 24L * 60 * 60 * 1000

internal val trackerExtensions = setOf(
    "mod", "xm", "s3m", "it", "mptm", "669", "stm", "med", "mtm", "okt",
    "amf", "ams", "dbm", "digi", "dmf", "dsm", "dtm", "far", "imf", "m15",
    "mdl", "mt2", "nst", "psm", "ptm", "stx", "ult", "wow", "umx", "gdm",
    "667", "c67", "dsym", "fmt", "fst", "ice", "j2b", "mms", "mus", "plm",
    "pt36", "sfx", "sfx2", "st26", "stk", "stp", "symmod", "gtk", "gt2",
    "xmf", "mo3", "oxm", "xpk", "ppm", "mmcmp", "ahx", "hvl",
)

private fun safePath(path: String): Boolean = path.length in 1..1000 &&
    '\\' !in path && ':' !in path && path.none { it.isISOControl() } &&
    path.split('/').none { it.isEmpty() || it == "." || it == ".." }

internal fun modlandModule(line: String): Module? {
    if (line.length > 4096) return null
    val size = line.substringBefore('\t').toLongOrNull() ?: return null
    val path = line.substringAfter('\t', "")
    val parts = path.split('/')
    if (parts.size < 3 || !safePath(path)) return null
    val artist = parts.drop(1).dropLast(1).joinToString(" - ")
    return publicModule("modland.com", "/pub/modules/$path", parts.last(), artist, size)
}

internal fun sceneModule(rawPath: String, size: Long): Module? {
    val path = rawPath.removePrefix("/")
    if (!safePath(path)) return null
    return publicModule(
        "files.scene.org",
        "/get/$path",
        path.substringAfterLast('/'),
        "Scene.org",
        size,
    )?.copy(
        date = scenePartyYear(path)?.toString().orEmpty(),
        infopage = URI("https", "files.scene.org", "/view/$path", null).toASCIIString(),
    )
}

internal fun scenePartyYear(path: String): Int? {
    val parts = path.removePrefix("/").split('/')
    if (parts.size < 4 || parts.first() != "parties") return null
    return parts[1].toIntOrNull()?.takeIf { it in 1987..2100 && parts[1].length == 4 }
}

private fun publicModule(
    host: String,
    path: String,
    filename: String,
    artist: String,
    size: Long
): Module? {
    val suffix = filename.substringAfterLast('.', "").lowercase()
    val prefix = filename.substringBefore('.', "").lowercase()
    val format = when {
        suffix in trackerExtensions -> suffix

        host == "modland.com" && prefix in trackerExtensions &&
            suffix !in Constants.SKIP_EXTENSIONS -> prefix

        else -> return null
    }
    if (size !in 100..MAX_MODULE_BYTES) return null
    val url = URI("https", host, path, null).toASCIIString()
    return Module(
        id = url.hashCode(),
        filename = filename,
        format = format.uppercase(),
        songtitle = filename.substringBeforeLast('.'),
        bytes = size.toInt(),
        url = url,
        infopage = URI("https", host, "/", null).toASCIIString(),
        artistInfo = ArtistInfo(guessed_artist = GuessedArtists(listOf(artist))),
    )
}

private fun pageResult(modules: List<Module>, total: Int) = SearchListResult(
    module = modules,
    results = total,
    totalpages = (total + PAGE_SIZE - 1) / PAGE_SIZE,
)
