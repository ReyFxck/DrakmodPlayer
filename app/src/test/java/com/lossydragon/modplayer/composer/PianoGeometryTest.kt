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

    @Test
    fun portraitUsesSevenFullWidthWhiteKeys() {
        assertEquals(1, PianoGeometry.octavesForWidth(360))
        assertEquals(2, PianoGeometry.octavesForWidth(800))
        assertEquals(7, PianoGeometry.whiteCount(1))
        for (octave in -4..6) {
            PianoGeometry.whites.forEachIndexed { i, semitone ->
                val x = (i + 0.5f) / 7
                assertEquals(
                    encodePitch(octave * 12 + semitone),
                    PianoGeometry.hit(x, 0.9f, octave, 1),
                )
            }
            PianoGeometry.blacks.forEach { (white, semitone) ->
                val x = (white + 1f) / 7
                assertEquals(
                    encodePitch(octave * 12 + semitone),
                    PianoGeometry.hit(x, 0.2f, octave, 1),
                )
            }
        }
        assertEquals(11, PianoGeometry.hit(0.999f, 0.9f, 0, 1))
        assertNull(PianoGeometry.hit(Float.NaN, 0.5f, 0, 1))
    }

    @Test
    fun rotationKeepsAllDisplayedNotesInFormatRange() {
        TrackerFormat.entries.forEach { format ->
            for (octaves in 1..2) {
                val range = PianoGeometry.octaveRange(format, octaves)
                for (octave in range) {
                    val first = PianoGeometry.hit(0f, 0.9f, octave, octaves)!!
                    val last = PianoGeometry.hit(0.999f, 0.9f, octave, octaves)!!
                    assertEquals(true, format.supportsNote(first))
                    assertEquals(true, format.supportsNote(last))
                }
            }
        }
    }

    @Test
    fun portraitViewportRevealsSelectedChannelWithoutUnnecessaryScroll() {
        assertEquals(0, PianoGeometry.revealOffset(30, 155, 340, 0, 190))
        assertEquals(65, PianoGeometry.revealOffset(280, 405, 340, 0, 190))
        assertEquals(65, PianoGeometry.revealOffset(280, 405, 340, 65, 190))
        assertEquals(30, PianoGeometry.revealOffset(30, 155, 340, 65, 190))
    }
}
