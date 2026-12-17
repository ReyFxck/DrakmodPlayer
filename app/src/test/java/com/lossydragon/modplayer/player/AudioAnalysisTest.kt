package com.lossydragon.modplayer.player

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class AudioAnalysisTest {
    private fun wav(samples: IntArray, channels: Int = 2): ByteArray {
        val bytes = ByteArrayOutputStream()
        fun tag(text: String) = bytes.write(text.toByteArray(Charsets.US_ASCII))
        fun u16(value: Int) {
            bytes.write(value and 255)
            bytes.write(value shr 8 and 255)
        }
        fun u32(value: Int) {
            u16(value)
            u16(value shr 16)
        }
        tag("RIFF")
        u32(36 + samples.size * 2 + 10)
        tag("WAVE")
        tag("JUNK")
        u32(1)
        u16(0)
        tag("fmt ")
        u32(16)
        u16(1)
        u16(channels)
        u32(44100)
        u32(44100 * channels * 2)
        u16(channels * 2)
        u16(16)
        tag("data")
        u32(samples.size * 2)
        samples.forEach(::u16)
        return bytes.toByteArray()
    }

    @Test
    fun stereoPeaksRmsAndFullScaleAreMeasuredSeparately() {
        val file = File.createTempFile("analysis-", ".wav")
        try {
            file.writeBytes(wav(intArrayOf(-32768, 0, 32767, 0, 0, 16384, 0, -16384)))
            val result = analyseWav(file)
            assertEquals(44100, result.sampleRate)
            assertEquals(4L, result.frames)
            assertEquals(32768, result.channels[0].peak)
            assertEquals(16384, result.channels[1].peak)
            assertEquals(2L, result.channels[0].fullScaleSamples)
            assertEquals(0L, result.channels[1].fullScaleSamples)
            assertEquals(sqrt(2.0) * 8192, result.channels[1].rms, 0.001)
            assertEquals(0.0, result.channels[0].peakDbfs, 0.001)
            assertEquals(-6.0206, result.channels[1].peakDbfs, 0.001)
        } finally {
            file.delete()
        }
    }

    @Test
    fun silenceAndTruncatedRiff() {
        val file = File.createTempFile("analysis-", ".wav")
        try {
            val bytes = wav(IntArray(8), 1)
            file.writeBytes(bytes)
            assertTrue(analyseWav(file).channels.single().rmsDbfs.isInfinite())
            file.writeBytes(bytes.copyOf(bytes.size - 2))
            assertThrows(IllegalArgumentException::class.java) { analyseWav(file) }
        } finally {
            file.delete()
        }
    }
}
