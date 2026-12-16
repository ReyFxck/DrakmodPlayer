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
}
