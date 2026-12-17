package com.lossydragon.modplayer.composer

import org.junit.Assert.*
import org.junit.Test

class SampleProcessingTest {
    @Test
    fun fadingMaintainsNativeStereoFramesAndLoopPositions() {
        val pcm = byteArrayOf(10, -10, 20, -20, 30, -30, 40, -40)
        val source = SampleAsset.fromPcm("Stereo", pcm, channels = 2).copy(loopEnabled = true)
        val faded = source.fade(true, 2).fade(false, 2)
        assertArrayEquals(byteArrayOf(0, 0, 20, -20, 30, -30, 0, 0), faded.nativePcm)
        assertEquals(source.loopStart, faded.loopStart)
        assertEquals(source.loopEnd, faded.loopEnd)
        assertEquals(2, faded.channels)
        assertArrayEquals(pcm, source.nativePcm)
    }

    @Test
    fun removesDcFromBothSidesAtSixteenBits() {
        val pcm = byteArrayOf(10, 0, -10, -1, 20, 0, -20, -1)
        val source = SampleAsset.fromPcm("Stereo", pcm, bits = 16, channels = 2)
        val centered = source.removeDcOffset()
        assertArrayEquals(byteArrayOf(-5, -1, 5, 0, 5, 0, -5, -1), centered.nativePcm)
    }

    @Test
    fun loopSnapMaintainsAlignedValidLoop() {
        val source = SampleAsset.fromPcm("Loop", ByteArray(128) { if (it % 8 == 0) 0 else 100 })
            .copy(loopStart = 14, loopEnd = 78, loopEnabled = true)
        val adjusted = source.snapLoop()
        assertEquals(0, adjusted.loopStart % 2)
        assertEquals(0, adjusted.loopEnd % 2)
        assertTrue(adjusted.loopEnd - adjusted.loopStart >= 4)
        assertArrayEquals(source.nativePcm, adjusted.nativePcm)
    }
}
