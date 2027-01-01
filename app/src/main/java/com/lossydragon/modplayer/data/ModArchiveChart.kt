package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Favourites
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.util.decodeCatalogueText

private val chartRow = Regex("""<tr\b[^>]*>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL)
private val chartTitle = Regex(
    """<a\b[^>]*class="chart-listing-title"[^>]*href="module\.php\?(\d+)"[^>]*>(.*?)</a>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val chartFile = Regex(
    """<span\b[^>]*class="chart-listing"[^>]*>(.*?)</span>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val hitCount = Regex("""Downloaded\s+([\d,]+)\s+times!""")
private val favoriteCount = Regex("""A favourite of\s+([\d,]+)\s+members?!""")
private val pageLink = Regex("""[?&;]page=(\d+)#mods""")

/** Read only public chart metadata; never fetch modules or crawl all chart pages. */
internal fun parseModArchiveChart(
    html: String,
    page: Int,
    favorites: Boolean,
    format: String = ""
): SearchListResult {
    val modules = chartRow.findAll(html).mapNotNull { row ->
        val title = chartTitle.find(row.value) ?: return@mapNotNull null
        val id = title.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
            ?: error("Invalid Mod Archive chart entry")
        val filename = chartFile.find(row.value)?.groupValues?.get(1)?.let(::decodeCatalogueText)
            ?.trim()?.takeIf { it.isNotBlank() }
            ?: error("Missing Mod Archive chart filename")
        val count = (if (favorites) favoriteCount else hitCount).find(row.value)
            ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
            ?: error("Missing Mod Archive chart counter")
        Module(
            id = id,
            songtitle = decodeCatalogueText(title.groupValues[2]).trim(),
            filename = filename,
            format = filename.substringAfterLast('.', "").uppercase(),
            hits = if (favorites) 0 else count,
            favourites = Favourites(favoured = if (favorites) count else 0),
            infopage = "https://modarchive.org/module.php?$id",
            url = "https://api.modarchive.org/downloads.php?moduleid=$id",
        )
    }.distinctBy { it.id }.toList()
    // An HTML error, login page or incompatible site layout must not look like an empty chart.
    require(modules.isNotEmpty()) { "Mod Archive chart is unavailable or has changed" }
    val lastPage = pageLink.findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }
        .maxOrNull()?.coerceAtLeast(page) ?: page
    val filtered = modules.filter { format.isBlank() || it.format.equals(format, true) }
    return SearchListResult(module = filtered, results = filtered.size, totalpages = lastPage)
}
