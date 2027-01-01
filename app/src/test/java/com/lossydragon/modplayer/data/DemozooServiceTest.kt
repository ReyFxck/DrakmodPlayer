package com.lossydragon.modplayer.data

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DemozooServiceTest {

    @Test
    fun suggestionsAcceptOnlyMusicProductionIds() {
        assertEquals(
            listOf(12, 13),
            musicSuggestionIds(
                listOf(
                    DemozooSuggestion("music", "/productions/12/"),
                    DemozooSuggestion("music", "/productions/12/"),
                    DemozooSuggestion("music", "/productions/13/"),
                    DemozooSuggestion("graphics", "/productions/14/"),
                    DemozooSuggestion("music", "https://example.org/productions/15/"),
                )
            )
        )
        val filter = CatalogueFilter(fromYear = 2020, toYear = 2029)
        val testModule = com.lossydragon.modplayer.model.Module(date = "2026-01-01")
        assertEquals(true, filter.accepts(testModule))
        assertEquals(false, filter.accepts(testModule.copy(date = "")))
        assertEquals(false, filter.accepts(testModule.copy(date = "2019")))
    }

    @Test
    fun directModuleLinksOnly() {
        val track = demozooModuleLink("https://files.scene.org/view/parties/a%20song.xm")!!
        assertEquals("https://files.scene.org/get/parties/a%20song.xm", track.first)
        assertEquals("a song.xm", track.second)
        assertEquals("XM", track.third)
        assertNull(demozooModuleLink("https://files.scene.org/view/parties/music.zip"))
        assertNull(demozooModuleLink("https://example.com/music.it"))
    }

    @Test
    fun yearAndFormatFiltersDoNotTreatUnknownSizesAsZero() {
        val page = DemozooPage(
            count = 3,
            results = listOf(
                DemozooProduction(
                    title = "This year",
                    releaseDate = "2026-12-01",
                    links = listOf(DemozooLink("https://files.scene.org/get/music/song.xm")),
                ),
                DemozooProduction(
                    title = "Next year",
                    releaseDate = "2027-01-01",
                    links = listOf(DemozooLink("https://files.scene.org/get/music/next.xm")),
                ),
                DemozooProduction(
                    title = "Other format",
                    releaseDate = "2026-05-01",
                    links = listOf(DemozooLink("https://files.scene.org/get/music/other.it")),
                ),
            ),
        )
        assertEquals(
            listOf("This year"),
            page.toResult(2026, CatalogueFilter(format = "XM")).module.map { it.songtitle },
        )
        assertEquals(
            emptyList<String>(),
            page.toResult(2026, CatalogueFilter(maxKiB = 256)).module.map {
                it.songtitle
            }
        )
    }

    @Test
    fun metadataPreservesSourcesAndAuthorIds() {
        val sample = """
            {"count":1,"results":[{"id":5,"title":"Song","release_date":"2026-01-02",
            "author_nicks":[{"name":"Artist","releaser":{"id":9}}],
            "download_links":[{"url":"https://files.scene.org/get/music/song.it"}]}]}
        """.trimIndent()
        val track = Json { ignoreUnknownKeys = true }
            .decodeFromString<DemozooPage>(sample).toResult().module.single()
        assertEquals("Demozoo", track.downloadRoot)
        assertEquals("2026-01-02", track.date)
        assertEquals(9, track.artistInfo.artist.single().id)
        assertEquals("IT", track.format)
        assertEquals(0, track.bytes)
    }

    @Test
    fun paginationAndWrittenArchiveDates() {
        val page = DemozooPage(
            count = 81,
            next = "next",
            results = List(20) { DemozooProduction() }
        )
        assertEquals(5, page.toResult(page = 1).totalpages)
        val last = page.copy(next = null, results = listOf(DemozooProduction()))
        assertEquals(5, last.toResult(page = 5).totalpages)
        assertEquals(2005, catalogueYear("Thu 8th Dec 2005"))
        assertEquals(1998, catalogueYear("Mon 26th Oct 1998"))
        assertNull(catalogueYear("random-file-2005"))
    }

    @Test
    fun emptyPlayablePageDoesNotEndPagination() {
        val page = DemozooPage(
            count = 80,
            next = "next",
            results = List(20) { DemozooProduction() }
        ).toResult(page = 2)
        assertEquals(emptyList<com.lossydragon.modplayer.model.Module>(), page.module)
        assertEquals(4, page.totalpages)
    }

    @Test
    fun decodedTitleAndAuthorKeepOriginalAddress() {
        val track = DemozooProduction(
            title = "A &amp; B",
            authors = listOf(DemozooNick("Jo&#227;o")),
            links = listOf(
                DemozooLink("https://files.scene.org/get/music/a%20b.it")
            )
        ).toModules().single()
        assertEquals("A & B", track.songtitle)
        assertEquals("João", track.artist)
        assertEquals("a b.it", track.filename)
        assertEquals("https://files.scene.org/get/music/a%20b.it", track.url)
    }
}
