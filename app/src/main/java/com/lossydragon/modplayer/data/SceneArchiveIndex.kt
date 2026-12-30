package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.util.catalogueSearchKey
import java.io.BufferedReader
import kotlinx.serialization.Serializable

/** Size and format filters use actual catalogue metadata, never guessed channel counts. */
@Serializable
data class CatalogueFilter(
    val format: String = "",
    val maxKiB: Int = 0,
    val fromYear: Int? = null,
    val toYear: Int? = null,
    val podiumOnly: Boolean = false,
    val genre: String = "",
    val artist: String = "",
    val minChannels: Int = 0,
    val maxChannels: Int = 0,
    val minDurationSeconds: Int = 0,
    val maxDurationSeconds: Int = 0,
    val minInstruments: Int = 0
) {
    fun accepts(module: Module): Boolean {
        val year = if (fromYear != null || toYear != null) catalogueYear(module.date) else null
        val artistMatches = artist.isBlank() || run {
            val key = catalogueSearchKey(artist)
            val artists = module.artistInfo.artist.map { it.alias } +
                module.artistInfo.guessedArtistList + module.artist
            artists.any { catalogueSearchKey(it).contains(key) }
        }
        return artistMatches &&
            (minChannels <= 0 || module.channels >= minChannels) &&
            (maxChannels <= 0 || module.channels in 1..maxChannels) &&
            (minDurationSeconds <= 0 || module.durationMs.toLong() >= minDurationSeconds * 1000L) &&
            (
                maxDurationSeconds <= 0 ||
                    module.durationMs.toLong() in 1L..maxDurationSeconds * 1000L
                ) &&
            (minInstruments <= 0 || module.instrumentCount >= minInstruments) &&
            (
                genre.isBlank() ||
                    catalogueSearchKey(module.genretext) == catalogueSearchKey(genre) ||
                    (module.genreid > 0 && module.genreid == archiveGenreId(genre))
                ) &&
            (fromYear == null || (year != null && year >= fromYear)) &&
            (toYear == null || (year != null && year <= toYear)) &&
            (format.isBlank() || module.format.equals(format, ignoreCase = true)) &&
            (maxKiB <= 0 || (module.bytes > 0 && module.bytes.toLong() <= maxKiB.toLong() * 1024L))
    }

    fun forYear(year: Int?): CatalogueFilter =
        if (year == null) this else copy(fromYear = year, toYear = year)
}

private val leadingYear = Regex("[0-9]{4}([-/].*)?")
private val trailingYear = Regex("[0-9]{1,2}[-/][0-9]{1,2}[-/][0-9]{4}")

private val archiveWrittenDate = Regex(
    """(?:[A-Za-z]{3} )?\d{1,2}(?:st|nd|rd|th)? (?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) (\d{4})""",
    RegexOption.IGNORE_CASE
)

/** Accept an explicit catalogue/event year, never a guessed year from a filename. */
internal fun catalogueYear(date: String): Int? {
    val text = date.trim()
    val year = when {
        text.matches(leadingYear) -> text.take(4).toIntOrNull()

        text.matches(trailingYear) ->
            text.takeLast(4).toIntOrNull()

        else -> archiveWrittenDate.matchEntire(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
    return year?.takeIf { it in 1987..2100 }
}

private const val MAX_INDEX_CHARS = 64L * 1024 * 1024
private const val MAX_MODULES = 100_000
private val fileLine = Regex(
    """^-\S+\s+\d+\s+\S+\s+\S+\s+(\d+)\s+\S+\s+\d+\s+\S+\s+(.+)$""",
)

/**
 * Scene.org publishes an ls -lR archive index. Directory headings start with pub/;
 * the actual file rows contain permissions, owner/group, byte length, date and filename.
 * Do not follow symlinks, crawl mirrors, or infer a composition date from file timestamps.
 */
internal fun readSceneArchive(
    reader: BufferedReader,
    checkCancelled: () -> Unit = {}
): List<Module> {
    var directory: String? = null
    var chars = 0L
    val modules = linkedMapOf<String, Module>()
    while (true) {
        checkCancelled()
        val line = reader.readLine() ?: break
        chars += line.length + 1
        require(chars <= MAX_INDEX_CHARS) { "Scene.org index exceeds size limit" }
        if (line.endsWith(':') && !line.startsWith('-') && !line.startsWith('l')) {
            val heading = line.removeSuffix(":").removePrefix("./")
            directory = heading.takeIf { it.startsWith("pub/") }?.removePrefix("pub/")
            continue
        }
        val parent = directory ?: continue
        if (!line.startsWith('-') || line.length > 4096) continue
        val row = fileLine.matchEntire(line) ?: continue
        val size = row.groupValues[1].toLongOrNull() ?: continue
        val name = row.groupValues[2]
        if ('/' in name) continue
        val module = sceneModule("$parent/$name", size) ?: continue
        modules[module.url] = module
        require(modules.size <= MAX_MODULES) { "Scene.org index has too many modules" }
    }
    return modules.values.toList()
}
