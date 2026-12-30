package com.lossydragon.modplayer.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DiscoveryExpansionTest {
    @Test
    fun newTracksExcludeKnownIdsAndHashes() {
        val heard =
            Module(id = 1, hash = "ab".repeat(16), url = "https://example.invalid/1", format = "XM")
        val copy =
            Module(id = 2, hash = "AB".repeat(16), url = "https://example.invalid/2", format = "XM")
        val fresh =
            Module(id = 3, hash = "cd".repeat(16), url = "https://example.invalid/3", format = "XM")
        assertEquals(
            listOf(fresh),
            newRecommendations(
                listOf(heard, copy, fresh),
                listOf(DiscoveryPlay(heard)),
                emptyList()
            ),
        )
    }

    @Test
    fun duplicateEvidenceIsNotTheSongTitle() {
        val one = Module(id = 1, hash = "aa".repeat(16), songtitle = "Same")
        val two = Module(id = 2, hash = "AA".repeat(16), songtitle = "Other")
        val three = Module(id = 3, hash = "bb".repeat(16), songtitle = "Same")
        val records = listOf(one, two, three).map { DiscoveryPlay(it) }
        assertEquals(listOf(one, two), duplicateModules(records, emptyList()))
    }

    @Test
    fun monthlyStatsDoNotInventDatesForOldPlays() {
        val module = Module(id = 1, format = "XM")
        val stats = listeningStats(
            listOf(
                DiscoveryPlay(
                    module = module,
                    yearlyStarts = mapOf(2026 to 5, 2025 to 2),
                    monthlyStarts = mapOf("2026-12" to 2, "2025-10" to 1),
                ),
            ),
            2026,
        )
        assertEquals(5L, stats.starts)
        assertEquals(listOf("2026-12" to 2L), stats.months)
    }

    @Test
    fun onlineSampleQueriesIgnoreGenericNames() {
        val item = Module(instruments = "01 Bass drum\n02 Custom oscillator 77\n03 piano")
        assertEquals(listOf("custom oscillator 77"), item.onlineSampleQueries())
    }
}
