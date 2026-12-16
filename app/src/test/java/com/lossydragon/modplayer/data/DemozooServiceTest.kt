package com.lossydragon.modplayer.data

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DemozooServiceTest {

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
}
