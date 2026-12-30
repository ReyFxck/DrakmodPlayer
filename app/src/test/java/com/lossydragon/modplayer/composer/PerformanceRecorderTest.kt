package com.lossydragon.modplayer.composer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceRecorderTest {
    @Test
    fun quantizationRespectsExistingEventsAndBounds() {
        val recorder = PerformanceRecorder(0, 2, 1, 125, 6)
        val empty = TrackerPattern()
        val occupied = empty.withNote(2, 1, 12, 1).withEffect(2, 2, 0xF7D)
        assertEquals(2 to 3, recorder.target(1000L, occupied))
        assertEquals(3 to 1, recorder.target(1120L, occupied))
        assertEquals(4 to 1, recorder.target(1240L, occupied))
        assertNull(recorder.target(10000L, occupied))
    }

    @Test
    fun impulseTrackerPreservesThe64thChannel() {
        val project = TrackerProject(format = TrackerFormat.IT, sustainEmptyRows = true)
            .resizeChannels(64)
            .withNote(0, 7, 63, 12, 1)
        val bytes = ScreamExporter.it(project)
        val native = NativePatternFile.open(bytes)
        assertEquals(64, native.channels)
        assertEquals(60, native.pattern(0).cell(7, 63).note)
        assertEquals(1, native.pattern(0).cell(7, 63).instrument)
        val imported = ModuleImporter.decode(bytes)
        assertEquals(64, imported.channelCount)
        assertEquals(12, imported.patterns[0].note(7, 63))
    }
}
