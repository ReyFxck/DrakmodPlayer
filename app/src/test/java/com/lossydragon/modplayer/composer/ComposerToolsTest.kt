package com.lossydragon.modplayer.composer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerToolsTest {
    @Test
    fun generatedBaseNeverOverwritesExistingNotes() {
        val original = TrackerProject().withNote(0, 3, 2, 9, 3)
        for (format in TrackerFormat.entries) {
            val project = original.copy(format = format)
            val generated = ComposerTools.generate(project, 11, true, 2, 3)
            assertEquals(project.patterns[0], generated.patterns[0])
            assertEquals(listOf(0, 1), generated.order)
            assertTrue(generated.patterns[1].notes.any { it >= 0 })
            assertTrue(generated.patterns[1].notes.all(format::supportsNote))
            assertTrue(format.encode(generated).isNotEmpty())
        }
    }

    @Test
    fun synthIsDeterministicAndPulseWidthChangesWave() {
        val a = ComposerTools.synth(WaveShape.PULSE, 25, 0, false)
        val b = ComposerTools.synth(WaveShape.PULSE, 75, 0, false)
        assertTrue(a.loopEnabled)
        assertNotEquals(a.pcmBase64, b.pcmBase64)
        assertEquals(a, ComposerTools.synth(WaveShape.PULSE, 25, 0, false))
        assertEquals(8, a.pcm.count { it > 0 })
        assertEquals(24, b.pcm.count { it > 0 })
        assertTrue(!ComposerTools.synth(WaveShape.NOISE, 50, 0, false).loopEnabled)
    }

    @Test
    fun spectrumIsSilentForZerosAndDetectsWave() {
        assertTrue(ComposerTools.spectrum(ByteArray(64)).all { it == 0f })
        val wave = ComposerTools.synth(WaveShape.SINE, 50, 0, false)
        assertTrue(ComposerTools.spectrum(wave.pcm).max() > 0.5f)
    }

    @Test
    fun automationPreservesEffectsAndRejectsModCollisions() {
        val range = TrackerRange(0, 8, 0, 0)
        val project = TrackerProject().editPattern(0) { it.withEffect(4, 0, 0x201) }
        assertNull(ComposerTools.volumeRamp(project, 0, range, 0, 64))
        val xm = project.copy(format = TrackerFormat.XM)
        val result = ComposerTools.volumeRamp(xm, 0, range, 0, 64)!!
        assertEquals(0x201, result.patterns[0].effect(4, 0))
        assertEquals(32, result.patterns[0].volume(4, 0))
        assertEquals(64, result.patterns[0].volume(8, 0))
    }

    @Test
    fun spectrogramPreservesTimeAndFrequencyDimensions() {
        val signal = ComposerTools.synth(WaveShape.NOISE, 50, 0, true)
        val spectrum = ComposerTools.spectrogram(signal.pcm)
        assertEquals(48, spectrum.size)
        assertTrue(spectrum.all { it.size == 64 })
    }
}
