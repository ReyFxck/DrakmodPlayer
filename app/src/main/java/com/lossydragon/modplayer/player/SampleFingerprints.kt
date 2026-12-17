package com.lossydragon.modplayer.player

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Indexes actual signed PCM, not the displayed sample name. Canonical mono PCM MOD/XM/S3M/IT
 * layouts are supported; stereo, compression and synthesized patches are skipped. Hashes are exact (8-bit is promoted to 16-bit), not acoustic guesses.
 */
internal object SampleFingerprints {
    private const val MAX_BYTES = 20 * 1024 * 1024
    private const val MAX_HASHES = 64

    fun read(input: InputStream): List<String> {
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (data.size() > MAX_BYTES - count) return emptyList()
            data.write(buffer, 0, count)
        }
        return decode(data.toByteArray())
    }

    fun decode(bytes: ByteArray): List<String> {
        if (bytes.size > MAX_BYTES) return emptyList()
        return try {
            val b = Reader(bytes)
            val result = linkedSetOf<String>()
            when {
                b.matches(0, "Extended Module: ") -> xm(b, result)
                b.matches(44, "SCRM") -> s3m(b, result)
                b.matches(0, "IMPM") -> it(b, result)
                else -> mod(b, result)
            }
            result.take(MAX_HASHES)
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun mod(b: Reader, result: MutableSet<String>) {
        require(b.size >= 1084)
        val magic = b.text(1080, 4)
        val channels = when {
            magic in setOf("M.K.", "M!K!", "FLT4", "4CHN") -> 4
            magic.endsWith("CHN") -> magic.take(1).toIntOrNull() ?: 0
            magic.endsWith("CH") -> magic.take(2).toIntOrNull() ?: 0
            else -> 0
        }
        require(channels in 1..64)
        val orderCount = b.u8(950)
        require(orderCount in 1..128)
        val patterns = (0 until orderCount).maxOf { b.u8(952 + it) } + 1
        var offset = b.advance(1084, patterns * 64 * channels * 4)
        repeat(31) { index ->
            val length = b.be16(20 + index * 30 + 22) * 2
            val end = b.advance(offset, length)
            if (result.size < MAX_HASHES) {
                fingerprint(b, offset, length, false, false)?.let(result::add)
            }
            offset = end
        }
        // Do not interpret packed, malformed or nonstandard sample layouts as PCM.
        require(offset == b.size)
    }

    private fun xm(b: Reader, result: MutableSet<String>) {
        require(b.u8(37) == 26 && b.le16(58) == 0x104)
        val header = b.le32(60)
        require(header >= 276)
        val patternCount = b.le16(70)
        val instrumentCount = b.le16(72)
        require(patternCount <= 256 && instrumentCount <= 256)
        var offset = b.advance(60, header)
        repeat(patternCount) {
            val patternHeader = b.le32(offset)
            require(patternHeader >= 9 && b.u8(offset + 4) == 0)
            val packedSize = b.le16(offset + 7)
            offset = b.advance(b.advance(offset, patternHeader), packedSize)
        }
        repeat(instrumentCount) {
            val instrumentHeader = b.le32(offset)
            require(instrumentHeader >= 29)
            val count = b.le16(offset + 27)
            require(count <= 256)
            val next = b.advance(offset, instrumentHeader)
            if (count > 0) {
                require(instrumentHeader >= 33)
                val sampleHeader = b.le32(offset + 29)
                require(sampleHeader >= 40)
                var data = b.advance(next, sampleHeader.toLong() * count)
                repeat(count) { index ->
                    val sh = b.advance(next, sampleHeader.toLong() * index)
                    val length = b.le32(sh)
                    val type = b.u8(sh + 14)
                    // ADPCM/stereo are outside the canonical mono PCM subset.
                    require(b.u8(sh + 17) == 0 && type and 0xEC == 0)
                    val wide = type and 16 != 0
                    require(!wide || length % 2 == 0)
                    val end = b.advance(data, length)
                    if (result.size < MAX_HASHES) {
                        fingerprint(b, data, length, wide, true)?.let(result::add)
                    }
                    data = end
                }
                offset = data
            } else {
                offset = next
            }
        }
    }

    private fun s3m(b: Reader, result: MutableSet<String>) {
        require(b.size >= 96)
        val orders = b.le16(32)
        val count = b.le16(34)
        val ffi = b.le16(42)
        require(count <= 256 && orders <= 256 && ffi in 1..2)
        val table = b.advance(96, orders)
        b.advance(table, count * 2)
        repeat(count) { index ->
            if (result.size >= MAX_HASHES) return
            val header = b.le16(table + index * 2) * 16
            if (header == 0) return@repeat
            b.advance(header, 80)
            if (b.u8(header) != 1 || !b.matches(header + 76, "SCRS") ||
                b.u8(header + 30) != 0 || b.u8(header + 31) and 2 != 0
            ) {
                return@repeat
            }
            val wide = b.u8(header + 31) and 4 != 0
            val start = ((b.u8(header + 13) shl 16) or b.le16(header + 14)) * 16
            val bytes = b.le32(header + 16).toLong() * if (wide) 2 else 1
            if (bytes == 0L) return@repeat
            require(start > 0)
            b.advance(start, bytes)
            fingerprint(b, start, bytes.toInt(), wide, false, unsigned = ffi == 2)?.let(result::add)
        }
    }

    private fun it(b: Reader, result: MutableSet<String>) {
        require(b.size >= 192)
        val orders = b.le16(32)
        val instruments = b.le16(34)
        val count = b.le16(36)
        require(orders <= 256 && instruments <= 256 && count <= 256)
        val table = b.advance(b.advance(192, orders), instruments * 4)
        b.advance(table, count * 4)
        repeat(count) { index ->
            if (result.size >= MAX_HASHES) return
            val header = b.le32(table + index * 4)
            if (header == 0) return@repeat
            b.advance(header, 80)
            if (!b.matches(header, "IMPS")) return@repeat
            val flags = b.u8(header + 18)
            val convert = b.u8(header + 46)
            // Only little-endian raw mono PCM. Ignore compressed, stereo and special conversion flags.
            if (flags and 1 == 0 || flags and 12 != 0 || convert !in 0..1) return@repeat
            val wide = flags and 2 != 0
            val start = b.le32(header + 72)
            val bytes = b.le32(header + 48).toLong() * if (wide) 2 else 1
            if (bytes == 0L) return@repeat
            require(start > 0)
            b.advance(start, bytes)
            fingerprint(
                b,
                start,
                bytes.toInt(),
                wide,
                false,
                unsigned = convert == 0
            )?.let(result::add)
        }
    }

    /** Canonical signed 16-bit PCM; skip tiny and silent/constant samples. */
    private fun fingerprint(
        reader: Reader,
        offset: Int,
        length: Int,
        wide: Boolean,
        delta: Boolean,
        unsigned: Boolean = false
    ): String? {
        val stride = if (wide) 2 else 1
        if (length / stride < 32) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var count = 0
        var previous = 0
        var first = 0
        var changed = false
        for (i in 0 until length step stride) {
            val raw = if (wide) reader.le16(offset + i) else reader.u8(offset + i)
            val value = if (delta) previous + raw else raw
            previous = value and (if (wide) 65535 else 255)
            val canonical = if (unsigned) previous xor (if (wide) 32768 else 128) else previous
            val signed = if (wide) canonical.toShort().toInt() else canonical.toByte().toInt() shl 8
            if (i == 0) {
                first = signed
            } else if (first != signed) {
                changed = true
            }
            buffer[count++] = signed.toByte()
            buffer[count++] = (signed shr 8).toByte()
            if (count == buffer.size) {
                digest.update(buffer)
                count = 0
            }
        }
        if (!changed) return null
        digest.update(buffer, 0, count)
        return digest.digest().take(16).joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private class Reader(private val bytes: ByteArray) {
        val size: Int get() = bytes.size

        fun advance(offset: Int, length: Int): Int = advance(offset, length.toLong())

        fun advance(offset: Int, length: Long): Int {
            require(offset in 0..size && length in 0..(size - offset).toLong())
            return offset + length.toInt()
        }

        fun u8(offset: Int): Int {
            require(offset in bytes.indices)
            return bytes[offset].toInt() and 255
        }

        fun be16(offset: Int): Int = (u8(offset) shl 8) or u8(offset + 1)
        fun le16(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

        fun le32(offset: Int): Int {
            val value = le16(offset).toLong() or (le16(offset + 2).toLong() shl 16)
            require(value <= Int.MAX_VALUE)
            return value.toInt()
        }

        fun text(offset: Int, length: Int): String =
            bytes.copyOfRange(offset, advance(offset, length)).decodeToString()

        fun matches(offset: Int, value: String): Boolean =
            offset >= 0 && value.length <= size - offset && text(offset, value.length) == value
    }
}
