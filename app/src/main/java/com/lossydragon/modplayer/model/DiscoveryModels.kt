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
    val lastPlayedAt: Long = 0L
)

internal fun Module.discoveryMetadata() = copy(
    comment = "",
    instruments = instruments.take(4096),
)

internal fun Module.sampleNames(): Set<String> = instruments
    .replace(Regex("<[^>]+>"), "\n")
    .lineSequence()
    .map { catalogueSearchKey(it.replace(Regex("^\\s*\\d+[.:) -]+"), "").trim()) }
    .filter { it.length in 4..100 && !it.matches(Regex("(sample|instrument)\\s*\\d*")) }
    .filter { it.any(Char::isLetter) }
    .toSet()

internal fun similarSampleNames(seed: Module, candidates: List<Module>): List<Module> {
    val names = seed.sampleNames()
    if (names.isEmpty()) return emptyList()
    return candidates.distinctBy { it.discoveryKey }
        .filterNot { it.discoveryKey == seed.discoveryKey }
        .map { it to it.sampleNames().intersect(names).size }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
}
