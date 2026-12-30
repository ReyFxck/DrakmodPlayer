package com.lossydragon.modplayer.player

import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.model.Module
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerDiscoveryToolsTest {
    @Test
    fun rangeRejectsReversedTinyAndEndOfTrack() {
        assertTrue(validPlaybackRange(1000, 2000, 4000))
        assertFalse(validPlaybackRange(2000, 1000, 4000))
        assertFalse(validPlaybackRange(1000, 1010, 4000))
        assertFalse(validPlaybackRange(1000, 4000, 4000))
        assertFalse(validPlaybackRange(1000, 3900, 4000))
    }

    @Test
    fun namedSamplesUseActualHeaders() {
        val bytes = ByteArray(1084)
        "M.K.".toByteArray().copyInto(bytes, 1080)
        "Synthetic fixture".toByteArray().copyInto(bytes, 20)
        assertEquals(listOf("Synthetic fixture"), localSampleNames(bytes.inputStream()))
        assertEquals(emptyList<String>(), localSampleNames(byteArrayOf(1, 2, 3).inputStream()))
    }

    @Test
    fun filtersDoNotGuessUnknownMetadata() {
        val filter = CatalogueFilter(
            minChannels = 8,
            maxChannels = 32,
            minDurationSeconds = 30,
            maxDurationSeconds = 300,
            minInstruments = 3
        )
        val known = Module(channels = 16, durationMs = 60_000, instrumentCount = 5)
        assertTrue(filter.accepts(known))
        assertFalse(filter.accepts(known.copy(durationMs = 0)))
        assertFalse(filter.accepts(known.copy(instrumentCount = 0)))
        assertFalse(filter.accepts(known.copy(channels = 0)))
        assertFalse(filter.accepts(known.copy(channels = 64)))
    }
}
