package com.lossydragon.modplayer.player

import com.lossydragon.renderer.RenderingBackend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DecoderOrderTest {
    @Test
    fun bothDecodersAreTriedWithPreferenceFirst() {
        val openmpt = RenderingBackend.OPENMPT
        val xmp = RenderingBackend.LIBXMP
        assertEquals(listOf(openmpt, xmp), openmpt.playbackOrder())
        assertEquals(listOf(xmp, openmpt), xmp.playbackOrder())
        assertEquals(listOf(openmpt, xmp), RenderingBackend.INVALID.playbackOrder())
    }
}
