package com.lossydragon.modplayer.model

import com.lossydragon.modplayer.data.catalogueYear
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
    val sampleScanDone: Boolean = false,
    val yearlyStarts: Map<Int, Int> = emptyMap(),
    val monthlyStarts: Map<String, Int> = emptyMap(),
    val fileSha256: String = "",
    val fileMd5: String = ""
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

/** Only specific sample names are useful online; common descriptions yield noise. */
internal fun Module.onlineSampleQueries(): List<String> = sampleNames()
    .filter {
        it.length >= 6 &&
            it !in
            setOf(
                "bassdrum", "bass drum", "snaredrum", "snare drum", "strings", "guitar",
                "hi hat", "hihat", "synth bass", "piano", "untitled"
            )
    }
    .sortedByDescending { it.length }
    .take(4)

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

/** Local recommendations are based only on available metadata and exact indexed sample matches.
 * Avoid claiming acoustic similarity or access to catalogues that were not searched. */
internal fun recommendedModules(
    records: List<DiscoveryPlay>,
    favorites: List<Module>
): List<Module> {
    val anchors = (
        records.sortedByDescending { it.starts }.take(20).map { it.module } +
            favorites.take(20)
        ).distinctBy { it.discoveryKey }
    val artists = anchors.mapNotNull { it.discoveryArtist()?.key }.toSet()
    val genres = anchors.map { catalogueSearchKey(it.genretext) }.filter { it.isNotBlank() }.toSet()
    val formats = anchors.map { it.format.lowercase() }.filter { it.isNotBlank() }.toSet()
    val anchorKeys = anchors.map { it.discoveryKey }.toSet()
    val preferredSamples = records.filter { it.module.discoveryKey in anchorKeys }
        .flatMap { it.sampleHashes }.toSet()
    val hashes = records.associate { it.module.discoveryKey to it.sampleHashes }
    val counts = records.associate { it.module.discoveryKey to it.starts }
    return (records.map { it.module } + favorites).distinctBy { it.discoveryKey }
        .map { item ->
            val shared = hashes[item.discoveryKey].orEmpty().count { it in preferredSamples }
            val score = (if (item.discoveryArtist()?.key in artists) 8 else 0) +
                (if (catalogueSearchKey(item.genretext) in genres) 5 else 0) +
                (if (item.format.lowercase() in formats) 2 else 0) +
                shared.coerceAtMost(8) * 3
            item to (score * 10 - (counts[item.discoveryKey] ?: 0).coerceAtMost(50))
        }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
}

data class ListeningStats(
    val year: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR),
    val starts: Long = 0,
    val tracks: Int = 0,
    val formats: List<Pair<String, Long>> = emptyList(),
    val artists: List<Pair<String, Long>> = emptyList(),
    val genres: List<Pair<String, Long>> = emptyList(),
    val sources: List<Pair<String, Long>> = emptyList(),
    val decades: List<Pair<String, Long>> = emptyList(),
    val months: List<Pair<String, Long>> = emptyList()
)

internal fun listeningStats(records: List<DiscoveryPlay>, year: Int): ListeningStats {
    val counted = records.mapNotNull { record ->
        val count = record.yearlyStarts[year] ?: 0
        if (count > 0) record.module to count.toLong() else null
    }
    fun ranked(label: (Module) -> String): List<Pair<String, Long>> =
        counted.groupBy { label(it.first) }.filterKeys { it.isNotBlank() }
            .map { (name, items) -> name to items.sumOf { it.second } }
            .sortedByDescending { it.second }.take(5)
    return ListeningStats(
        year,
        counted.sumOf { it.second },
        counted.size,
        ranked { it.format.uppercase() },
        ranked { it.discoveryArtist()?.alias.orEmpty() },
        ranked { it.genretext.trim() },
        ranked { it.downloadRoot },
        ranked { catalogueYear(it.date)?.let { value -> "${value / 10 * 10}s" }.orEmpty() },
        records.flatMap { it.monthlyStarts.entries }
            .filter { it.key.startsWith("$year-") }
            .groupBy { it.key }
            .map { (month, entries) -> month to entries.sumOf { it.value.toLong() } }
            .sortedBy { it.first },
    )
}

/** Locally known, byte-identical files or identical remote download URLs. No fuzzy title matches. */
internal fun discoveryIdentity(module: Module): String =
    module.downloadUrl.substringBefore('#').ifBlank { module.discoveryKey }

private val md5Pattern = Regex("[a-fA-F0-9]{32}")
private val sha256Pattern = Regex("[a-fA-F0-9]{64}")

internal fun duplicateModules(records: List<DiscoveryPlay>, favorites: List<Module>): List<Module> {
    val entries = (records.map { it.module } + favorites).distinctBy {
        it.downloadRoot to it.discoveryKey
    }
    val byRecord = records.associateBy { it.module.discoveryKey }
    val groups = linkedMapOf<String, MutableList<Module>>()
    for (module in entries) {
        val record = byRecord[module.discoveryKey]
        val keys = buildList {
            discoveryIdentity(module).takeIf { it.isNotBlank() }?.let { add("url:" + it) }
            listOf(module.hash, record?.fileMd5.orEmpty()).filter(md5Pattern::matches)
                .forEach { add("md5:" + it.lowercase()) }
            listOf(module.hash, record?.fileSha256.orEmpty()).filter(sha256Pattern::matches)
                .forEach { add("sha256:" + it.lowercase()) }
        }.distinct()
        keys.forEach { groups.getOrPut(it) { mutableListOf() }.add(module) }
    }
    return groups.values.filter { it.size > 1 }.flatten()
        .distinctBy { it.downloadRoot to it.discoveryKey }
}

internal fun unplayedFavorites(
    records: List<DiscoveryPlay>,
    favorites: List<Module>
): List<Module> {
    val heard = records.map { discoveryIdentity(it.module) }.toSet()
    return favorites.distinctBy(::discoveryIdentity)
        .filterNot { discoveryIdentity(it) in heard }
}

internal fun rediscoverModules(records: List<DiscoveryPlay>, now: Long): List<Module> =
    records.filter { it.lastPlayedAt > 0L && now - it.lastPlayedAt >= 30L * 24 * 60 * 60 * 1000 }
        .sortedBy { it.lastPlayedAt }.map { it.module }

/** Rank only new catalogue results by known author, format, genre, and era. */
internal fun newRecommendations(
    candidates: List<Module>,
    records: List<DiscoveryPlay>,
    favorites: List<Module>
): List<Module> {
    val anchors = (
        favorites.take(30) + records.sortedByDescending { it.starts }
            .take(30).map { it.module }
        ).distinctBy(::discoveryIdentity)
    val heard = records.map { discoveryIdentity(it.module) }.toSet()
    val heardHashes = records.flatMap { listOf(it.module.hash, it.fileMd5, it.fileSha256) }
        .filter { md5Pattern.matches(it) || sha256Pattern.matches(it) }
        .map { it.lowercase() }.toSet()
    val artists = anchors.mapNotNull { it.discoveryArtist()?.alias }
        .map(::catalogueSearchKey).filter { it.isNotBlank() }.toSet()
    val genres = anchors.map { catalogueSearchKey(it.genretext) }.filter { it.isNotBlank() }.toSet()
    val formats = anchors.map { it.format.uppercase() }.filter { it.isNotBlank() }.toSet()
    val decades = anchors.mapNotNull { catalogueYear(it.date)?.div(10) }.toSet()
    return candidates.distinctBy(::discoveryIdentity)
        .filterNot { discoveryIdentity(it) in heard || it.hash.lowercase() in heardHashes }
        .map { item ->
            val author = item.discoveryArtist()?.alias?.let(::catalogueSearchKey)
            val score = (if (author in artists) 10 else 0) +
                (if (catalogueSearchKey(item.genretext) in genres) 6 else 0) +
                (if (item.format.uppercase() in formats) 3 else 0) +
                (if (catalogueYear(item.date)?.div(10) in decades) 2 else 0)
            item to score
        }
        .sortedByDescending { it.second }.map { it.first }
}
