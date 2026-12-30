package com.lossydragon.modplayer.player

import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.discoveryKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class DiscoveryRadioTest {

    @Test
    fun startsWithSmallTrackWithoutDiscardingOtherFormatsOrSizes() {
        val large = Module(url = "large", bytes = 8 * 1024 * 1024)
        val small = Module(url = "small", bytes = 1024)
        val unknown = Module(url = "unknown")
        assertEquals(
            listOf(small, large, unknown),
            prioritizeFirstRadioTrack(listOf(large, small, unknown))
        )
        assertEquals(listOf(large, unknown), prioritizeFirstRadioTrack(listOf(large, unknown)))
        assertEquals(false, RadioStatus(RadioPhase.ERROR).active)
        assertEquals(true, RadioStatus(RadioPhase.CATALOGUE).active)
    }

    @Test
    fun consecutiveStationCyclesDoNotStartWithTheLastTrack() {
        val a = Module(url = "https://files.scene.org/get/a.mod")
        val b = Module(url = "https://files.scene.org/get/b.xm")
        val c = Module(url = "https://files.scene.org/get/c.it")
        assertEquals(listOf(b, c, a), avoidImmediateRepeat(listOf(a, b, c), a.radioKey))
        assertEquals(listOf(a, b, c), avoidImmediateRepeat(listOf(a, b, c), c.radioKey))
        assertEquals(listOf(a), avoidImmediateRepeat(listOf(a), a.radioKey))
    }

    @Test
    fun favoritesAreUniqueAcrossCatalogues() {
        val archive = Module(id = 10, url = "https://modarchive.org/a.mod")
        val sameArchive = archive.copy(url = "https://modarchive.org/b.mod")
        val scene = Module(id = 10, url = "https://files.scene.org/get/a.mod")
        val modland = Module(id = 10, url = "https://modland.com/pub/a.mod")
        assertEquals(archive.discoveryKey, sameArchive.discoveryKey)
        assertNotEquals(scene.discoveryKey, modland.discoveryKey)
        assertNotEquals(archive.discoveryKey, scene.discoveryKey)
    }

    @Test
    fun mixedStationsAlternateSourcesAndDeduplicateCanonicalDownloads() {
        val scene = Module(url = "https://files.scene.org/get/a.mod")
        val mirror = Module(url = "https://archive.scene.org/pub/a.mod#name")
        val archive = Module(url = "https://modarchive.org/b.it")
        val second = Module(url = "https://files.scene.org/get/c.xm")
        assertEquals(
            listOf(scene, archive, second),
            interleaveRadioSources(listOf(listOf(scene, second), listOf(mirror, archive))),
        )
    }

    @Test
    fun aRefreshedStationPrefersNewTracksOverKnownOnes() {
        val a = Module(url = "https://modland.com/a.mod")
        val b = Module(url = "https://modland.com/b.mod")
        val c = Module(url = "https://modland.com/c.mod")
        assertEquals(
            listOf(c),
            preferNewRadioTracks(listOf(a, b, c), setOf(a.radioKey, b.radioKey), b.radioKey)
        )
        assertEquals(
            listOf(b, a),
            preferNewRadioTracks(listOf(a, b), setOf(a.radioKey, b.radioKey), a.radioKey)
        )
    }
}
