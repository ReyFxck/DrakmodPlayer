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
    fun fitsAllChannelsWithUniformScale() {
        for (channels in listOf(4, 8, 16, 32, 64)) {
            for (cellWidth in listOf(32f, 112f)) {
                val total = 26f + channels * cellWidth
                val scale = PatternViewport.uniformScale(720f, total)
                assertTrue(scale > 0f && scale <= 1f)
                assertTrue(total * scale <= 720.001f)
            }
        }
    }

    @Test
    fun cursorStaysCenteredAtEveryRowAndZoom() {
        for (row in listOf(0, 1, 32, 63, 127, 255)) {
            for (rowHeight in listOf(3f, 10f, 30f)) {
                for (height in listOf(100f, 260f, 600f)) {
                    val offset = PatternViewport.rowOffset(row, rowHeight, height)
                    assertEquals(height / 2f, offset + (row + 0.5f) * rowHeight, 0.001f)
                }
            }
        }
        assertEquals("---", NoteCell(-1, -1, -1, -1).noteStr)
    }
}
