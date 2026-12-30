package com.lossydragon.modplayer.ui.screens.player.components.views

import com.lossydragon.modplayer.player.model.NoteCell
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PatternViewportTest {
    @Test
    fun fitsAllThirtyTwoChannelsIntoLandscapeViewport() {
        for (channels in listOf(4, 8, 16, 32, 64)) {
            for (width in listOf(640f, 720f, 800f, 1000f)) {
                val cell = PatternViewport.channelWidth(width, 26f, channels)
                assertEquals(width, 26f + cell * channels, 0.001f)
            }
        }
        assertEquals(0f, PatternViewport.channelWidth(20f, 26f, 32))
        assertEquals(0f, PatternViewport.channelWidth(800f, 26f, 0))
    }

    @Test
    fun detailsReserveSpaceForBothEffectsEvenWithoutANote() {
        val cell = NoteCell(0x7D, 15, 0, 0, 0x40, 12)
        assertEquals("---", cell.noteStr)
        assertEquals("..", cell.instrumentStr)
        assertEquals("F7D", cell.effectText)
        assertEquals("C40", cell.effect2Text)
        val fields = PatternCellGeometry(20f, 10f, 15f, 2f, true)
        assertEquals(22f, fields.instrumentX)
        assertEquals(34f, fields.effectX)
        assertEquals(51f, fields.secondaryX)
        assertEquals(66f, fields.width)
    }

    @Test
    fun zoomingOutClampsOldScrollOffset() {
        assertEquals(-66f, PatternViewport.clampOffset(-500f, 600f, 26f, 20f, 32))
        assertEquals(0f, PatternViewport.clampOffset(-500f, 800f, 26f, 20f, 32))
        assertEquals(-80f, PatternViewport.clampOffset(-80f, 600f, 26f, 30f, 32))
    }

    @Test
    fun compactDetailsKeepStableRowGeometryWithoutSquashingGlyphs() {
        val channel = PatternViewport.channelWidth(720f, 26f, 32)
        val notes = PatternViewport.fitPlan(channel, false, 32f, 56f, 112f)
        val details = PatternViewport.fitPlan(channel, true, 32f, 56f, 112f)
        assertEquals(1, notes.lines)
        assertEquals(2, details.lines)
        assertTrue(details.scale * 56f <= channel)
        assertTrue(notes.scale * 32f <= channel)
        assertEquals(1, PatternViewport.fitPlan(120f, true, 32f, 56f, 112f).lines)
        assertEquals(1f, PatternViewport.fitPlan(120f, true, 32f, 56f, 112f).scale)
    }

    @Test
    fun patternEdgesDoNotLeaveEmptySpaceAboveOrBelowNotes() {
        assertEquals(0f, PatternViewport.rowOffset(0, 64, 10f, 100f, 0f))
        assertEquals(-540f, PatternViewport.rowOffset(63, 64, 10f, 100f, 0f))
        assertEquals(0f, PatternViewport.rowOffset(7, 8, 10f, 100f, 50f))
        assertEquals(-275f, PatternViewport.rowOffset(32, 64, 10f, 100f, 0f))
    }
}
