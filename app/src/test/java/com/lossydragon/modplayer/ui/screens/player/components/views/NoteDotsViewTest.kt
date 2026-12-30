package com.lossydragon.modplayer.ui.screens.player.components.views

import com.lossydragon.modplayer.player.model.NoteCell
import com.lossydragon.modplayer.player.model.PatternData
import kotlinx.collections.immutable.toImmutableList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NoteDotsViewTest {
    @Test
    fun patternNotesUseActualPitchAndCarryThroughEmptyRows() {
        val cells = listOf(listOf(49, 61), listOf(0, 0), listOf(53, 0)).map { row ->
            row.map { NoteCell(-1, -1, 1, it) }.toImmutableList()
        }.toImmutableList()
        val pitches = patternPitchMap(PatternData(cells, 2, 3, 0))
        assertEquals(listOf(48, 60), pitches[0].toList())
        assertEquals(listOf(48, 60), pitches[1].toList())
        assertEquals(listOf(52, 60), pitches[2].toList())
    }
}
