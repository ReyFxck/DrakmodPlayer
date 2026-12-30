package com.lossydragon.modplayer.ui.screens.player.components.views

import kotlin.math.PI
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpectrumViewTest {

    @Test
    fun silenceHasNoEnergy() {
        assertTrue(spectrumBands(ShortArray(1024), 48000).all { it == 0f })
    }

    @Test
    fun lowResolutionStillMeasuresAllBands() {
        val random = kotlin.random.Random(42)
        val samples = ShortArray(1024) { random.nextInt(-16000, 16000).toShort() }
        val levels = spectrumBands(samples, 48000)
        assertTrue(levels.all { it.isFinite() && it > 0f })
        assertTrue(spectrumBands(ShortArray(8192), 48000).all { it == 0f })
    }

    @Test
    fun stereoWaveformPreservesIndependentChannels() {
        val samples = ShortArray(8192 * 2) { if (it % 2 == 0) 8192 else -16384 }
        val wave = stereoWaveform(samples, 48000)
        assertEquals(512, wave.size)
        assertTrue(wave.indices.step(2).all { wave[it] == 0.25f })
        assertTrue((1 until wave.size step 2).all { wave[it] == -0.5f })
        assertTrue(stereoWaveform(ShortArray(8192), 48000).all { it == 0f })
    }

    @Test
    fun highTonePeaksAboveLowTone() {
        fun tone(bin: Int): Int {
            val samples = ShortArray(1024) {
                (16000 * sin(2 * PI * bin * it / 1024)).toInt().toShort()
            }
            val bands = spectrumBands(samples, 48000)
            assertEquals(28, bands.size)
            return bands.indices.maxBy { bands[it] }
        }
        assertTrue(tone(100) > tone(5))
    }

    @Test
    fun phaseViewSeparatesMonoFromOppositeStereoPhase() {
        assertEquals(0f to 0.75f, stereoPhasePoint(0.75f, 0.75f))
        assertEquals(0.75f to 0f, stereoPhasePoint(0.75f, -0.75f))
        assertEquals(0f to 0f, stereoPhasePoint(0f, 0f))
    }

    @Test
    fun decibelScaleAndHighResolutionHistory() {
        assertEquals(0f, displayEnergy(0f))
        assertEquals(1f, displayEnergy(1f))
        assertTrue(displayEnergy(0.1f) > 0f)
        assertEquals(72, spectrumBands(ShortArray(8192), 48000, 72).size)
        assertEquals(
            listOf(0.5f, 0.9f),
            reduceBands(floatArrayOf(0.1f, 0.5f, 0.9f, 0.2f), 2).toList()
        )
    }
}
