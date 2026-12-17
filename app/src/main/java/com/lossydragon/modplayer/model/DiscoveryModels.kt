package com.lossydragon.modplayer.model

import com.lossydragon.modplayer.util.catalogueSearchKey
import kotlinx.serialization.Serializable

@Serializable
data class DiscoveryArtist(val source: String, val id: Int, val alias: String) {
    val key: String
        get() = "$source:" + if (id > 0) id.toString() else catalogueSearchKey(alias)
}

internal fun Module.discoveryArtist(): DiscoveryArtist? {
    val artist = artistInfo.artist.firstOrNull { it.id > 0 }
    return when {
        artist != null && downloadRoot in setOf("Demozoo", "TheModArchive") ->
            DiscoveryArtist(downloadRoot, artist.id, artist.alias)

        downloadRoot == "Modland" && this.artist.isNotBlank() ->
            DiscoveryArtist(downloadRoot, 0, this.artist)

        else -> null
    }
}

@Serializable
data class DiscoveryPlay(
    val module: Module,
    val starts: Int = 1,
    val lastPlayedAt: Long = 0L,
    val sampleHashes: List<String> = emptyList(),
    val sampleScanDone: Boolean = false
)

internal fun Module.discoveryMetadata() = copy(
    comment = "",
    instruments = instruments.take(4096),
)

/** Keep Navigation3's saved state small even for giant catalogue descriptions. */
internal fun Module.sampleSeed(): Module = Module(
    id = id,
    url = url,
    catalogue = catalogue,
    filename = filename,
    songtitle = songtitle,
    format = format,
    instruments = instruments.take(4096),
)

internal fun Module.sampleNames(): Set<String> = instruments.take(16_384)
    .replace(Regex("<[^>]+>"), "\n")
    .lineSequence()
    .map { catalogueSearchKey(it.replace(Regex("^\\s*\\d+[.:) -]+"), "").trim()) }
    .filter { it.length in 4..100 && !it.matches(Regex("(sample|instrument)\\s*\\d*")) }
    .filter { it.any(Char::isLetter) }
    .toSet()

internal fun Module.canIndexSamples(): Boolean =
    format.lowercase() in setOf("mod", "xm", "s3m", "it") ||
        downloadFilename.substringAfterLast('.').lowercase() in setOf("mod", "xm", "s3m", "it")

/** Exact PCM matches rank first; unindexed favorites can still match by sample name. */
internal fun relatedSamples(
    seed: Module,
    records: List<DiscoveryPlay>,
    favorites: List<Module>
): List<Module> {
    val hashesByModule = records.take(500).associate {
        it.module.discoveryKey to
            it.sampleHashes.toSet()
    }
    val hashes = hashesByModule[seed.discoveryKey].orEmpty()
    val seedNames = seed.sampleNames() + records.firstOrNull {
        it.module.discoveryKey == seed.discoveryKey
    }?.module?.sampleNames().orEmpty()
    return (records.map { it.module } + favorites)
        .distinctBy { it.discoveryKey }
        .filterNot { it.discoveryKey == seed.discoveryKey }
        .take(1500)
        .map { module ->
            val shared = hashes.intersect(hashesByModule[module.discoveryKey].orEmpty()).size
            val names = seedNames.intersect(module.sampleNames()).size
            Triple(module, shared, names)
        }
        .filter { it.second > 0 || it.third > 0 }
        .sortedWith(
            compareByDescending<Triple<Module, Int, Int>> {
                it.second
            }.thenByDescending { it.third }
        )
        .map { it.first }
}
