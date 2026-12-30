package com.lossydragon.modplayer.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class MidiFileImporterTest {
    private fun fixture(): ByteArray {
        val track = intArrayOf(
            0, 0x90, 60, 100,
            0, 64, 80, // running status, second simultaneous note
            0x83, 0x60, 0x80, 60, 0,
            0, 64, 0,
            0, 0xff, 0x2f, 0
        )
        return (
            intArrayOf(
                0x4d, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 0, 0, 1, 1, 0xe0,
                0x4d, 0x54, 0x72, 0x6b, 0, 0, 0, track.size
            ) + track
            ).map { it.toByte() }.toByteArray()
    }

    @Test
    fun simultaneousNotesAndReleaseRows() {
        val project = MidiFileImporter.decode(fixture())
        assertEquals(TrackerFormat.IT, project.format)
        val pattern = project.patterns.first()
        assertEquals(encodePitch(12), pattern.note(0, 0))
        assertEquals(encodePitch(16), pattern.note(0, 1))
        assertEquals(KEY_OFF_NOTE, pattern.note(4, 0))
        assertEquals(KEY_OFF_NOTE, pattern.note(4, 1))
        assertEquals(4, pattern.sample(0, 0))
        assertEquals(120, project.bpm)
    }

    @Test
    fun truncatedChunkIsRejected() {
        val data = fixture().copyOf(24)
        assertThrows(IllegalArgumentException::class.java) { MidiFileImporter.decode(data) }
    }
}
