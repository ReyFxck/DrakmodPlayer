package com.lossydragon.modplayer.composer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteEntrySessionTest {
    @Test
    fun rapidRepeatedNotesAdvanceExactlyOnce() {
        val session = NoteEntrySession()
        var cursor = NoteEntrySession.Cursor(0, 0, 1, 0)
        repeat(8) {
            assertEquals(cursor, session.press(9, cursor, 4, true))
            assertNull(session.press(9, cursor, 4, true))
            cursor = cursor.copy(row = session.release(9, cursor, 1, 64)!!)
            assertNull(session.release(9, cursor, 1, 64))
        }
        assertEquals(8, cursor.row)
    }

    @Test
    fun chordUsesAdjacentChannelsAndAdvancesOnce() {
        val session = NoteEntrySession()
        val cursor = NoteEntrySession.Cursor(0, 2, 2, 0)
        assertEquals(cursor, session.press(0, cursor, 4, true))
        assertEquals(cursor.copy(channel = 3), session.press(4, cursor, 4, true))
        assertNull(session.press(7, cursor, 4, true))
        assertNull(session.release(0, cursor, 1, 64))
        assertNull(session.release(4, cursor, 1, 64))
        assertEquals(3, session.release(7, cursor, 1, 64))
    }

    @Test
    fun manualSelectionWinsOverPendingRelease() {
        val session = NoteEntrySession()
        val original = NoteEntrySession.Cursor(0, 10, 0, 0)
        val changed = original.copy(row = 3, channel = 1, revision = 1)
        assertEquals(original, session.press(0, original, 4, true))
        assertNull(session.press(4, changed, 4, true))
        assertNull(session.release(0, changed, 1, 64))
        assertNull(session.release(4, changed, 1, 64))
        assertEquals(changed, session.press(7, changed, 4, true))
    }

    @Test
    fun auditionDoesNotAdvanceAndVariableRowsAreBounded() {
        val session = NoteEntrySession()
        val cursor = NoteEntrySession.Cursor(2, 127, 0, 0)
        assertNull(session.press(0, cursor, 4, false))
        assertNull(session.release(0, cursor, 2, 128))
        assertEquals(cursor, session.press(0, cursor, 4, true))
        assertEquals(127, session.release(0, cursor, 2, 128))
    }
}
