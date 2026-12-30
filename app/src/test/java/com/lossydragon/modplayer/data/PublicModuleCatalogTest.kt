package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Artist
import com.lossydragon.modplayer.model.ArtistInfo
import com.lossydragon.modplayer.model.Module
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PublicModuleCatalogTest {

    @Test
    fun hivelyAndAhxModulesAreEligibleForOnlinePlayback() {
        assertEquals("HVL", sceneModule("/parties/2026/event/song.hvl", 1234)?.format)
        assertEquals("AHX", modlandModule("1234\tAHX/Artist/ahx.song")?.format)
    }

    @Test
    fun modlandEntriesKeepOriginalNameAndEncodePath() {
        val module = modlandModule("1234\tFasttracker 2/Artist/My # Song.xm")!!
        assertEquals("My # Song.xm", module.downloadFilename)
        assertEquals("Artist", module.artist)
        assertEquals("XM", module.format)
        assertEquals(
            "https://modland.com/pub/modules/Fasttracker%202/Artist/My%20%23%20Song.xm",
            module.url,
        )
        assertEquals("Modland", module.downloadRoot)
    }

    @Test
    fun sceneResultsUseBinaryDownloadEndpoint() {
        val module = sceneModule("/music/artist/song.it", 1234)!!
        assertEquals("https://files.scene.org/get/music/artist/song.it", module.url)
        assertEquals(
            "https://archive.scene.org/pub/music/artist/song.it",
            module.downloadUrl,
        )
        assertEquals("song.it", module.downloadFilename)
        assertEquals("Scene.org", module.downloadRoot)
        assertNotNull(sceneModule("/music/artist/song.s3m", 1234))
    }

    @Test
    fun scenePartyYearsComeOnlyFromTheEventPath() {
        val track = sceneModule("/parties/2026/event/tracked_music/song.xm", 1234)!!
        assertEquals("2026", track.date)
        assertEquals(
            "https://files.scene.org/view/parties/2026/event/tracked_music/song.xm",
            track.infopage,
        )
        assertEquals(1997, scenePartyYear("/parties/1997/event/song.mod"))
        assertNull(scenePartyYear("/music/2026/song.it"))
        assertNull(scenePartyYear("/parties/20260/event/song.it"))
        assertNull(scenePartyYear("/parties/banana/event/song.it"))
        assertEquals("", sceneModule("/music/artist/2025.it", 1234)!!.date)
    }

    @Test
    fun archiveIndexIncludesActualYearPathsNotJustFilenames() {
        val sample = """
            pub/parties/2026/example/tracked_music:
            total 123
            -rw-rw-r-- 1 ftp ftpadmins 12345 Aug  1 2026 Not named after year.xm
            -rw-rw-r-- 1 ftp ftpadmins 567890 Aug  1 2026 larger.it
            lrwxrwxrwx 1 ftp ftpadmins 123 Aug  1 2026 link.mod -> real.mod
            -rw-rw-r-- 1 ftp ftpadmins 5678 Aug  1 2026 package.zip

            pub/music/artists/example:
            -rw-rw-r-- 1 ftp ftpadmins 8888 Jan  1 1999 2026.mod

            mirrors/parties/2026:
            -rw-rw-r-- 1 ftp ftpadmins 4444 Aug  1 2026 ignored.mod
        """.trimIndent()
        val tracks = readSceneArchive(sample.reader().buffered())
        assertEquals(3, tracks.size)
        assertEquals(2, tracks.count { it.date == "2026" })
        assertEquals("Not named after year.xm", tracks.first().filename)
        assertEquals(
            listOf("Not named after year.xm"),
            tracks.filter(CatalogueFilter("XM", 256)::accepts).map { it.filename },
        )
        assertEquals(2, tracks.count(CatalogueFilter(maxKiB = 256)::accepts))
    }

    @Test
    fun extendedTrackerFormatsAndAmigaPrefixNamesAreDiscovered() {
        for (format in listOf("mo3", "oxm", "667", "j2b", "sfx", "dsym", "gtk", "xmf")) {
            val module = sceneModule("/music/artist/song.$format", 1234)!!
            assertEquals(format.uppercase(), module.format)
        }
        val amiga = modlandModule("1234\tProtracker/Artist/mod.Example")!!
        assertEquals("MOD", amiga.format)
        assertEquals("mod.Example", amiga.downloadFilename)
        assertNull(modlandModule("1234\tProtracker/Artist/mod.example.zip"))
    }

    @Test
    fun unfilteredCatalogueAcceptsRareFormatsAndLargerModules() {
        val track = sceneModule("/music/artist/song.med", 12L * 1024 * 1024)!!
        assertEquals(true, CatalogueFilter().accepts(track))
        assertEquals(false, CatalogueFilter("XM").accepts(track))
        assertEquals(false, CatalogueFilter(maxKiB = 5120).accepts(track))
        assertNull(sceneModule("/music/artist/song.med", 21L * 1024 * 1024))
    }

    @Test
    fun invalidPathsAndNonModulesAreExcluded() {
        assertNull(modlandModule("1234\tFT2/../song.xm"))
        assertNull(modlandModule("1234\tFT2/artist/song.zip"))
        assertNull(sceneModule("//other.example/song.xm", 1234))
        assertNull(sceneModule("/music/../song.xm", 1234))
        assertNull(sceneModule("/music/song.mod", 1))
    }

    @Test
    fun requestedYearRangeExcludesUnknownDatesAndAcceptsKnownDateFormats() {
        val filter = CatalogueFilter().forYear(2026)
        assertEquals(true, filter.accepts(Module(date = "2026-12-03")))
        assertEquals(true, filter.accepts(Module(date = "05/03/2026")))
        assertEquals(false, filter.accepts(Module(date = "2025")))
        assertEquals(false, filter.accepts(Module(date = "")))
        assertEquals(false, CatalogueFilter(toYear = 2026).accepts(Module(date = "unknown")))
        assertEquals(true, CatalogueFilter().accepts(Module(date = "")))
    }

    @Test
    fun filtersMatchAccentedArtistAliasesAndRequireKnownSizes() {
        val module = Module(
            artistInfo = ArtistInfo(
                artist = listOf(Artist(alias = "Álpha"), Artist(alias = "Béla"))
            ),
            genretext = "Électronic",
            format = "IT",
            bytes = 1024,
        )
        assertEquals(
            true,
            CatalogueFilter(
                artist = "bela",
                genre = "electronic",
                format = "it",
                maxKiB = 1
            ).accepts(module)
        )
        assertEquals(false, CatalogueFilter(maxKiB = 1).accepts(module.copy(bytes = 0)))
    }
}
