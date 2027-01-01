package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Artist
import com.lossydragon.modplayer.model.ArtistInfo
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ModuleResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ModArchiveChartTest {
    private fun row(id: Int, title: String, file: String, counter: String): String =
        """
        <table><tr><td><h1 class="chart-listing-title">#1</h1></td>
        <td><a class="chart-listing-title" href="module.php?$id">$title</a>
        <br><span class="chart-listing">$file</span></td>
        <td><ul><li><a class="standard-link">$counter</a></li></ul></td>
        </tr></table>
        """.trimIndent()

    @Test
    fun officialChartUsesRealCountersAndPageOrder() {
        val html = row(101, "A &amp; B", "a.it", "Downloaded 123,456 times!") +
            row(102, "Can&amp;#039;t", "b.XM", "Downloaded 99,999 times!") +
            """<a href="index.php?request=view_chart&amp;query=tophits&amp;page=25#mods">&gt;&gt;</a>"""
        val result = parseModArchiveChart(html, page = 1, favorites = false)
        assertEquals(listOf(101, 102), result.module.map { it.id })
        assertEquals(listOf(123456, 99999), result.module.map { it.hits })
        assertEquals(listOf("A & B", "Can't"), result.module.map { it.songtitle })
        assertEquals(25, result.totalpages)
        val filtered = parseModArchiveChart(html, 1, favorites = false, format = "S3M")
        assertEquals(emptyList<Module>(), filtered.module)
        assertEquals(25, filtered.totalpages)
    }

    @Test
    fun memberFavoritesAreNotDownloads() {
        val result = parseModArchiveChart(
            row(10, "Artist song", "test.mod", "A favourite of 240 members!"),
            page = 1,
            favorites = true
        )
        assertEquals(240, result.module.single().favourites.favoured)
        assertEquals(0, result.module.single().hits)
    }

    @Test
    fun incompatiblePageIsAnErrorNotAnEmptyChart() {
        assertThrows(IllegalArgumentException::class.java) {
            parseModArchiveChart("<html>Temporary error</html>", 1, favorites = false)
        }
    }

    @Test
    fun archiveXmlDisplayFieldsAreDecodedWithoutChangingUrls() {
        val module = Module(
            id = 123,
            songtitle = "Can&#039;t",
            filename = "Jo&atilde;o.it",
            url = "https://api.modarchive.org/downloads.php?moduleid=123#Jo%20ao.it",
            artistInfo = ArtistInfo(artist = listOf(Artist(alias = "Jo&atilde;o")))
        )
        val decoded = ModuleResult(module = module).decodedArchiveResult().module
        assertEquals("Can't", decoded.songtitle)
        assertEquals("João", decoded.artist)
        assertEquals("João.it", decoded.downloadFilename)
        assertEquals(module.url, decoded.url)
    }
}
