package com.lossydragon.modplayer.ui.screens.player.components.views

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PatternViewportTest {
    @Test
    fun fitsAllThirtyTwoChannelsIntoLandscapeViewport() {
        for (channels in listOf(4, 8, 16, 32, 64)) {
            for (width in listOf(640f, 720f, 800f, 1000f)) {
                val cell = PatternViewport.channelWidth(width, 26f, channels)
                assertEquals(width, 26f + cell * channels, 0.001f)
            }
        }
        assertEquals(0f, PatternViewport.channelWidth(20f, 26f, 32))
        assertEquals(0f, PatternViewport.channelWidth(800f, 26f, 0))
    }

    @Test
    fun zoomingOutClampsOldScrollOffset() {
        assertEquals(-66f, PatternViewport.clampOffset(-500f, 600f, 26f, 20f, 32))
        assertEquals(0f, PatternViewport.clampOffset(-500f, 800f, 26f, 20f, 32))
        assertEquals(-80f, PatternViewport.clampOffset(-80f, 600f, 26f, 30f, 32))
    }
}
