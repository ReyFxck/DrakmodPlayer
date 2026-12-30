package com.lossydragon.modplayer.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DiscoveryExpansionTest {
    @Test
    fun newTracksExcludeKnownIdsAndHashes() {
        val heard = Module(id = 1, hash = "aabb", url = "https://example.invalid/1", format = "XM")
        val copy = Module(id = 2, hash = "AABB", url = "https://example.invalid/2", format = "XM")
        val fresh = Module(id = 3, hash = "ccdd", url = "https://example.invalid/3", format = "XM")
        assertEquals(
            listOf(fresh),
            newRecommendations(listOf(heard, copy, fresh), listOf(DiscoveryPlay(heard)), emptyList()),
        )
    }

    @Test
    fun duplicateEvidenceIsNotTheSongTitle() {
        val one = Module(id = 1, hash = "aa", songtitle = "Same")
        val two = Module(id = 2, hash = "AA", songtitle = "Other")
        val three = Module(id = 3, hash = "bb", songtitle = "Same")
        val records = listOf(one, two, three).map { DiscoveryPlay(it) }
        assertEquals(listOf(one, two), discoveryDuplicates(records, emptyList()))
    }
}
