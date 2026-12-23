package com.lossydragon.modplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioPresetTest {
    @Test
    fun replacesNamedStationAndPreservesFilters() {
        val first = RadioPreset("Demo", "SCENE", 1998, CatalogueFilter(format = "XM"))
        val second = RadioPreset("demo ", "MODLAND", 2005, CatalogueFilter(maxKiB = 1024))
        assertEquals(listOf(second), updateRadioPresets(listOf(first), second))
    }

    @Test
    fun savedStationsAreBounded() {
        var presets = emptyList<RadioPreset>()
        for (i in 0..60) {
            presets =
                updateRadioPresets(
                    presets,
                    RadioPreset("Station $i", "SCENE", null, CatalogueFilter())
                )
        }
        assertEquals(50, presets.size)
        assertEquals("Station 60", presets.first().name)
    }
}
