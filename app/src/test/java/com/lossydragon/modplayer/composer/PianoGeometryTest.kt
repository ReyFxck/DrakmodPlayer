package com.lossydragon.modplayer.composer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PianoGeometryTest {
    @Test
    fun allWhiteAndBlackKeysMatchDisplayedNotes() {
        for (octave in -4..4) {
            repeat(2) { group ->
                PianoGeometry.whites.forEachIndexed { i, semitone ->
                    val x = (group * 7 + i + 0.5f) / 14
                    assertEquals(
                        encodePitch((octave + group) * 12 + semitone),
                        PianoGeometry.hit(x, 0.9f, octave),
                    )
                }
                PianoGeometry.blacks.forEach { (white, semitone) ->
                    val x = (group * 7 + white + 1f) / 14
                    assertEquals(
                        encodePitch((octave + group) * 12 + semitone),
                        PianoGeometry.hit(x, 0.2f, octave),
                    )
                }
            }
        }
    }

    @Test
    fun edgeTouchesCannotWrapToAnotherOctave() {
        assertNull(PianoGeometry.hit(-0.01f, 0.5f, 0))
        assertNull(PianoGeometry.hit(1f, 0.5f, 0))
        assertNull(PianoGeometry.hit(0.5f, 1f, 0))
        assertEquals(23, PianoGeometry.hit(0.999f, 0.9f, 0))
    }
}
