package com.lossydragon.modplayer.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PublicModuleCatalogTest {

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
            "https://files.scene.org/get:fi-https/music/artist/song.it",
            module.downloadUrl,
        )
        assertEquals("song.it", module.downloadFilename)
        assertEquals("Scene.org", module.downloadRoot)
        assertNotNull(sceneModule("/music/artist/song.s3m", 1234))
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
    fun invalidPathsAndNonModulesAreExcluded() {
        assertNull(modlandModule("1234\tFT2/../song.xm"))
        assertNull(modlandModule("1234\tFT2/artist/song.zip"))
        assertNull(sceneModule("//other.example/song.xm", 1234))
        assertNull(sceneModule("/music/../song.xm", 1234))
        assertNull(sceneModule("/music/song.mod", 1))
    }
}
