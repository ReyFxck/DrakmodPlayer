package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Module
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
    val artist: String = ""
) {
    fun accepts(module: Module): Boolean =
        (artist.isBlank() || module.artist.contains(artist, ignoreCase = true)) &&
            (genre.isBlank() || module.genretext.trim().equals(genre, ignoreCase = true)) &&
            (fromYear == null || (module.date.take(4).toIntOrNull() ?: 0) >= fromYear) &&
            (toYear == null || (module.date.take(4).toIntOrNull() ?: Int.MAX_VALUE) <= toYear) &&
            (format.isBlank() || module.format.equals(format, ignoreCase = true)) &&
            (maxKiB <= 0 || (module.bytes > 0 && module.bytes.toLong() <= maxKiB.toLong() * 1024L))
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
