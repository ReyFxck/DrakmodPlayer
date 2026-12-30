package com.lossydragon.modplayer.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicalProfileTest {
    private fun fixture(): ByteArray {
        val bytes = ByteArray(1084 + 64 * 4 * 4)
        "M.K.".encodeToByteArray().copyInto(bytes, 1080)
        bytes[950] = 1
        // Two independent synthetic test events, one semitone apart.
        byteArrayOf(1, 0xac.toByte(), 0x10, 0).copyInto(bytes, 1084)
        byteArrayOf(1, 0x94.toByte(), 0x10, 0).copyInto(bytes, 1100)
        return bytes
    }

    @Test
    fun renamingDoesNotChangePatternBytesOrStatistics() {
        val bytes = fixture()
        val title = TrackerTitle.inspect(bytes)
        val renamed = title.rename(bytes, "Test title")
        assertEquals("Test title", TrackerTitle.inspect(renamed).title)
        assertArrayEquals(bytes.copyOfRange(20, bytes.size), renamed.copyOfRange(20, renamed.size))
        val before = ModuleProfiles.analyse(bytes)
        val after = ModuleProfiles.analyse(renamed)
        assertEquals(2, before.notes)
        assertEquals(1, before.instruments)
        assertEquals(100, before.similarity(after))
        assertEquals(before.patternHashes, after.patternHashes)
    }
}
