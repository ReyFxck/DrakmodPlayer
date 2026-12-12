package com.lossydragon.modplayer.composer

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModExporterTest {
    private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 255

    private fun ByteArray.u16(index: Int): Int = (u8(index) shl 8) or u8(index + 1)

    @Test
    fun validHeaderAndSampleLengths() {
        val bytes = ModExporter.encode(TrackerProject())
        assertEquals("M.K.", bytes.copyOfRange(1080, 1084).decodeToString())
        assertEquals(1, bytes.u8(950))
        assertEquals(4096, bytes.u16(42) * 2)
        assertEquals(48, bytes.u8(45))
        assertEquals(32, bytes.u16(20 + 2 * 30 + 22) * 2)
        assertEquals(32, bytes.u16(20 + 2 * 30 + 28) * 2)
        val sampleBytes = (0 until 31).sumOf { bytes.u16(20 + it * 30 + 22) * 2 }
        assertEquals(1084 + 1024 + sampleBytes, bytes.size)
    }

    @Test
    fun encodesNoteAndTempo() {
        val project = TrackerProject(bpm = 150).withNote(0, 0, 0, 12)
        val bytes = ModExporter.encode(project)
        assertArrayEquals(
            byteArrayOf(0x01, 0xac.toByte(), 0x1f, 150.toByte()),
            bytes.copyOfRange(1084, 1088),
        )
        // Empty melodic rows cut the looped sample instead of sustaining forever.
        assertEquals(0x0c, bytes.u8(1084 + 2 * 4 + 2))
    }

    @Test
    fun muteAndOrderAreExported() {
        val project = TrackerProject().addPattern().copy(order = listOf(1, 0, 1))
            .withVolume(2, 25).toggleMute(2)
        val bytes = ModExporter.encode(project)
        assertEquals(3, bytes.u8(950))
        assertArrayEquals(byteArrayOf(1, 0, 1), bytes.copyOfRange(952, 955))
        assertEquals(0, bytes.u8(20 + 2 * 30 + 25))
        assertEquals(1084 + 2048 + ModExporter.instruments.sumOf { it.data.size }, bytes.size)
    }

    @Test
    fun projectRoundTripPreservesNotesAndMixer() {
        val project = TrackerProject.starter().addPattern().withNote(1, 63, 3, 35)
            .withVolume(2, 20).toggleMute(1)
        val decoded = Json.decodeFromString<TrackerProject>(Json.encodeToString(project))
        assertEquals(project, decoded)
        assertArrayEquals(ModExporter.encode(project), ModExporter.encode(decoded))
        assertEquals("B4", noteName(35))
    }

    @Test
    fun arrangementCanRepeatMoveAndRemovePatterns() {
        val project = TrackerProject().withNote(0, 4, 2, 19).duplicatePattern(0)
        assertEquals(project.patterns[0], project.patterns[1])
        val arranged = project.appendOrder(0).moveOrder(1, -1).removeOrder(2)
        assertEquals(listOf(1, 0), arranged.order)
        val bytes = ModExporter.encode(arranged)
        assertArrayEquals(byteArrayOf(1, 0), bytes.copyOfRange(952, 954))
        assertEquals(listOf(0), TrackerProject().removeOrder(0).order)
    }

    @Test
    fun invalidProjectsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { TrackerProject(bpm = 1) }
        assertThrows(IllegalArgumentException::class.java) { TrackerPattern(listOf(1)) }
        assertThrows(IllegalArgumentException::class.java) {
            TrackerProject().withNote(0, 0, 0, 36)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TrackerProject(order = listOf(2))
        }
    }

    @Test
    fun instrumentsAuditionProducesPcm() {
        val pcm = ModExporter.audition(2, 12, 40)
        assertEquals(5512, pcm.size)
        assertTrue(pcm.any { it.toInt() != 0 })
        assertTrue(ModExporter.audition(2, 12, 0).all { it.toInt() == 0 })
    }
}
