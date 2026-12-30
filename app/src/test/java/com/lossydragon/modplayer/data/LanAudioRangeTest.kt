package com.lossydragon.modplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanAudioRangeTest {
    @Test
    fun supportsBrowserSeekingAndRejectsInvalidRanges() {
        assertEquals(0L..99L, audioRange(null, 100))
        assertEquals(20L..29L, audioRange("bytes=20-29", 100))
        assertEquals(20L..99L, audioRange("bytes=20-", 100))
        assertEquals(90L..99L, audioRange("bytes=-10", 100))
        assertEquals(0L..99L, audioRange("bytes=-200", 100))
        assertNull(audioRange("bytes=100-", 100))
        assertNull(audioRange("bytes=30-20", 100))
        assertNull(audioRange("bytes=0-10,20-30", 100))
        assertNull(audioRange("bytes=0-9223372036854775808", 100))
    }
}
