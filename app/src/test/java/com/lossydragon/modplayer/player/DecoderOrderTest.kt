package com.lossydragon.modplayer.player

import com.lossydragon.renderer.RenderingBackend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DecoderOrderTest {
    @Test
    fun allDecodersAreTriedWithPreferenceFirst() {
        val openmpt = RenderingBackend.OPENMPT
        val xmp = RenderingBackend.LIBXMP
        val legacy = RenderingBackend.LEGACY
        assertEquals(listOf(openmpt, xmp, legacy), openmpt.playbackOrder())
        assertEquals(listOf(xmp, openmpt, legacy), xmp.playbackOrder())
        assertEquals(listOf(openmpt, xmp, legacy), RenderingBackend.INVALID.playbackOrder())
        assertEquals(listOf(legacy, openmpt, xmp), openmpt.playbackOrder("HVL"))
        assertEquals(listOf(legacy, xmp, openmpt), xmp.playbackOrder("mus"))
    }
}
