package com.lossydragon.modplayer.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrackerBlockTest {
    @Test
    fun copyPastePreservesNotesInstrumentsAndEffectsAcrossChannels() {
        val source = TrackerPattern().withNote(1, 0, 12)
            .withEffect(1, 0, 0x447).withNote(2, 1, HOLD_NOTE)
        val range = TrackerRange.between(2, 1, 1, 0)
        val block = source.copyBlock(range)
        val pasted = source.pasteBlock(5, 2, block, 4)
        assertEquals(12, pasted.note(5, 2))
        assertEquals(1, pasted.sample(5, 2))
        assertEquals(0x447, pasted.effect(5, 2))
        assertEquals(HOLD_NOTE, pasted.note(6, 3))
        assertEquals(EMPTY_NOTE, pasted.note(5, 3))
        assertEquals(12, pasted.note(1, 0))
    }

    @Test
    fun copyCutKeepsOtherCellsAndNeverTruncatesPaste() {
        val pattern = TrackerPattern().withNote(1, 0, 12, sample = 4)
            .withEffect(1, 0, 0xc20).withNote(2, 2, 10)
        val range = TrackerRange.between(1, 0, 2, 1)
        val block = pattern.copyBlock(range)
        val cleared = pattern.clearBlock(range)
        assertEquals(EMPTY_NOTE, cleared.note(1, 0))
        assertEquals(NO_EFFECT, cleared.effect(1, 0))
        assertEquals(10, cleared.note(2, 2))
        assertFalse(block.fits(63, 0, 4))
        assertFalse(block.fits(0, 3, 4))
        assertFalse(block.fits(0, 0, 3))
        assertThrows(IllegalArgumentException::class.java) {
            cleared.pasteBlock(63, 0, block, 4)
        }
        assertEquals(12, cleared.pasteBlock(1, 0, block, 4).note(1, 0))
    }

    @Test
    fun transposePreservesSustainEffectsAndRejectsOutOfRangeNotes() {
        val pattern = TrackerPattern().withNote(0, 0, 12, sample = 2)
            .withEffect(0, 0, 0x123).withNote(1, 0, HOLD_NOTE)
            .withNote(0, 1, 35)
        val range = TrackerRange.between(0, 0, 1, 0)
        assertTrue(pattern.canTranspose(range, 12))
        val transposed = pattern.transpose(range, 12)
        assertEquals(24, transposed.note(0, 0))
        assertEquals(2, transposed.sample(0, 0))
        assertEquals(0x123, transposed.effect(0, 0))
        assertEquals(HOLD_NOTE, transposed.note(1, 0))
        assertEquals(35, transposed.note(0, 1))
        assertFalse(transposed.canTranspose(range, 12))
    }
}
