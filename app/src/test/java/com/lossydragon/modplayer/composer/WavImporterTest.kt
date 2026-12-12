package com.lossydragon.modplayer.composer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WavImporterTest {
    private fun wav(
        pcm: ByteArray,
        bits: Int,
        channels: Int = 1,
        rate: Int = MOD_SAMPLE_RATE,
        format: Int = 1
    ): ByteArray {
        val align = channels * (bits / 8)
        val padding = pcm.size % 2
        return ByteBuffer.allocate(44 + pcm.size + padding).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".encodeToByteArray())
            putInt(capacity() - 8)
            put("WAVEfmt ".encodeToByteArray())
            putInt(16)
            putShort(format.toShort())
            putShort(channels.toShort())
            putInt(rate)
            putInt(rate * align)
            putShort(align.toShort())
            putShort(bits.toShort())
            put("data".encodeToByteArray())
            putInt(pcm.size)
            put(pcm)
        }.array()
    }

    @Test
    fun unsigned8BitIsConvertedToSignedModSamples() {
        val audio = byteArrayOf(0, 128.toByte(), 255.toByte(), 64)
        val sample = WavImporter.decode(wav(audio, 8), "Wave")
        assertArrayEquals(byteArrayOf(-128, 0, 127, -64), sample.pcm)
        assertEquals(4, sample.size)
        assertEquals(4, sample.loopEnd)
        assertEquals(false, sample.loopEnabled)
    }

    @Test
    fun stereo16BitIsMixedToMonoAndResampled() {
        val pcm = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(2) {
                putShort(16384)
                putShort(0)
            }
            repeat(2) {
                putShort(-16384)
                putShort(0)
            }
        }.array()
        val sample = WavImporter.decode(wav(pcm, 16, 2, MOD_SAMPLE_RATE * 2), "Stereo")
        assertArrayEquals(byteArrayOf(32, -32), sample.pcm)
    }

    @Test
    fun stereoWavCanPreserveIndependentChannels() {
        val pcm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(16384)
            putShort(-16384)
            putShort(1234)
            putShort(-1234)
        }.array()
        val sample = WavImporter.decode(wav(pcm, 16, 2), "Stereo", 16, preserveStereo = true)
        assertEquals(2, sample.channels)
        assertEquals(2, sample.size)
        assertArrayEquals(pcm, sample.nativePcm)
        val reversed = sample.reverse()
        assertArrayEquals(pcm.copyOfRange(4, 8) + pcm.copyOfRange(0, 4), reversed.nativePcm)
        assertEquals(sample, Json.decodeFromString<SampleAsset>(Json.encodeToString(sample)))
    }

    @Test
    fun floatingPointWavIsConvertedAndInvalidFilesAreRejected() {
        val pcm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.5f)
            putFloat(-0.5f)
        }.array()
        val sample = WavImporter.decode(wav(pcm, 32, format = 3), "Float")
        assertArrayEquals(byteArrayOf(64, -64), sample.pcm)
        assertThrows(IllegalArgumentException::class.java) {
            WavImporter.decode(ByteArray(44), "Unknown")
        }
        assertThrows(IllegalArgumentException::class.java) {
            WavImporter.decode(wav(pcm, 32, format = 3).copyOf(45), "Truncated")
        }
    }

    @Test
    fun sampleLoopCropNormalizeAndProjectRoundTrip() {
        val original = SampleAsset.fromPcm("Sample", byteArrayOf(-8, 0, 16, -16, 0, 8, 1, 2))
        val sample = original.withLoopStart(2).withLoopEnd(6).cropToLoop().normalize()
            .copy(loopEnabled = true, finetune = -2)
        assertArrayEquals(byteArrayOf(127, -127, 0, 63), sample.pcm)
        assertEquals(0, sample.loopStart)
        assertEquals(4, sample.loopEnd)
        val project = TrackerProject().addSample(sample).withNote(0, 1, 2, 12, 5)
        val decoded = Json.decodeFromString<TrackerProject>(Json.encodeToString(project))
        assertEquals(project, decoded)
        assertArrayEquals(sample.pcm, decoded.customSamples.single().pcm)
        assertTrue(ModExporter.audition(project, 4, 12).any { it.toInt() != 0 })
    }

    @Test
    fun modUsesImportedInstrumentHeaderAndHighInstrumentBits() {
        val sample = SampleAsset.fromPcm("Wave", byteArrayOf(1, 2, 3, 4, 5, 6))
            .copy(loopEnabled = true, loopStart = 2, loopEnd = 6, finetune = -2, volume = 35)
        var project = TrackerProject()
        repeat(12) { project = project.addSample(sample) }
        project = project.withNote(0, 1, 0, 12, 16)
        val mod = ModExporter.encode(project)
        val header = 20 + 15 * 30
        assertArrayEquals(
            byteArrayOf(0, 3, 14, 35, 0, 1, 0, 2),
            mod.copyOfRange(header + 22, header + 30),
        )
        val noteOffset = 1084 + 16
        assertArrayEquals(
            byteArrayOf(0x11, 0xac.toByte(), 0, 0),
            mod.copyOfRange(noteOffset, noteOffset + 4),
        )
        assertArrayEquals(sample.pcm, mod.copyOfRange(mod.size - sample.size, mod.size))
    }

    @Test
    fun onlyUnusedSamplesCanBeRemovedAndLaterSlotsAreRenumbered() {
        val sample = SampleAsset.fromPcm("Wave", byteArrayOf(1, 2))
        val project = TrackerProject().addSample(sample).addSample(sample)
            .withNote(0, 4, 1, 12, 6)
        val updated = project.removeSample(4)
        assertEquals(5, updated.patterns[0].sample(4, 1))
        assertEquals(project, project.removeSample(5))
        assertEquals(5, updated.instrumentCount)
    }
}
