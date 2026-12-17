package com.lossydragon.modplayer.player

import com.lossydragon.modplayer.model.DiscoveryPlay
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.relatedSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SampleFingerprintsTest {
    private val pcm = ByteArray(64) { (it * 7 - 100).toByte() }

    private fun mod(sample: ByteArray): ByteArray {
        val data = ByteArray(1084 + 1024 + sample.size)
        "M.K.".encodeToByteArray().copyInto(data, 1080)
        data[950] = 1
        data[42] = (sample.size / 2 shr 8).toByte()
        data[43] = (sample.size / 2).toByte()
        sample.copyInto(data, 2108)
        return data
    }

    private fun xm(sample: ByteArray, wide: Boolean): ByteArray {
        val stride = if (wide) 2 else 1
        val length = sample.size * stride
        val data = ByteArray(336 + 243 + 40 + length)
        fun word(at: Int, value: Int) {
            data[at] = value.toByte()
            data[at + 1] = (value shr 8).toByte()
        }
        "Extended Module: ".encodeToByteArray().copyInto(data)
        data[37] = 26
        word(58, 0x104)
        word(60, 276)
        word(72, 1)
        word(336, 243)
        word(363, 1)
        word(365, 40)
        word(579, length)
        data[593] = if (wide) 16 else 0
        var previous = 0
        sample.forEachIndexed { i, value ->
            val current = value.toInt() * if (wide) 256 else 1
            val delta = current - previous
            if (wide) word(619 + i * stride, delta) else data[619 + i] = delta.toByte()
            previous = current
        }
        return data
    }

    private fun s3m(sample: ByteArray, unsigned: Boolean): ByteArray {
        val b = ByteArray(256 + sample.size)
        "SCRM".encodeToByteArray().copyInto(b, 44)
        b[34] = 1
        b[42] = if (unsigned) 2 else 1
        b[96] = 8
        b[128] = 1
        b[142] = 16
        b[144] = sample.size.toByte()
        "SCRS".encodeToByteArray().copyInto(b, 204)
        sample.forEachIndexed { i, v ->
            b[256 + i] =
                if (unsigned) (v.toInt() xor 128).toByte() else v
        }
        return b
    }

    private fun it(sample: ByteArray, unsigned: Boolean): ByteArray {
        val b = ByteArray(320 + sample.size)
        "IMPM".encodeToByteArray().copyInto(b)
        b[36] = 1
        b[193] = 1 // sample header at offset 256
        "IMPS".encodeToByteArray().copyInto(b, 256)
        // Move data beyond the 80-byte sample header.
        val data = b.copyOf(352 + sample.size)
        data[274] = 1
        data[302] = if (unsigned) 0 else 1
        data[304] = sample.size.toByte()
        data[328] = 96
        data[329] = 1
        sample.forEachIndexed { i, v ->
            data[352 + i] =
                if (unsigned) (v.toInt() xor 128).toByte() else v
        }
        return data
    }

    @Test
    fun matchesDecodedSamplesAcrossFormatsAndBitDepth() {
        val fromMod = SampleFingerprints.decode(mod(pcm))
        assertEquals(1, fromMod.size)
        assertEquals(fromMod, SampleFingerprints.decode(xm(pcm, false)))
        assertEquals(fromMod, SampleFingerprints.decode(xm(pcm, true)))
        assertEquals(fromMod, SampleFingerprints.decode(s3m(pcm, false)))
        assertEquals(fromMod, SampleFingerprints.decode(s3m(pcm, true)))
        assertEquals(fromMod, SampleFingerprints.decode(it(pcm, false)))
        assertEquals(fromMod, SampleFingerprints.decode(it(pcm, true)))
        assertTrue(SampleFingerprints.decode(mod(pcm.reversedArray())) != fromMod)
    }

    @Test
    fun rejectsTruncationAndIgnoresSilence() {
        assertTrue(SampleFingerprints.decode(mod(ByteArray(64))).isEmpty())
        assertTrue(SampleFingerprints.decode(mod(pcm).dropLast(1).toByteArray()).isEmpty())
        assertTrue(SampleFingerprints.decode(xm(pcm, true).dropLast(1).toByteArray()).isEmpty())
        assertTrue(SampleFingerprints.decode(ByteArray(0)).isEmpty())
        assertTrue(SampleFingerprints.decode(s3m(pcm, false).dropLast(1).toByteArray()).isEmpty())
        assertTrue(SampleFingerprints.decode(it(pcm, false).dropLast(1).toByteArray()).isEmpty())
    }

    @Test
    fun actualAudioMatchRanksAboveNameMatch() {
        val seed = Module(id = 1, filename = "a.mod", instruments = "Big Drum")
        val named = Module(id = 2, filename = "b.mod", instruments = "Big Drum")
        val audio = Module(id = 3, filename = "c.mod", instruments = "Different label")
        val records = listOf(
            DiscoveryPlay(seed, sampleHashes = listOf("123")),
            DiscoveryPlay(audio, sampleHashes = listOf("123")),
        )
        assertEquals(listOf(audio, named), relatedSamples(seed, records, listOf(named)))
    }
}
