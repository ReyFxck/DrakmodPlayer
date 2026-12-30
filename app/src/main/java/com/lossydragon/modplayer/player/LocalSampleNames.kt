package com.lossydragon.modplayer.player

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Read only instrument/sample names from bounded, documented module headers. No playback. */
internal fun localSampleNames(input: InputStream): List<String> {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        if (output.size() > 20 * 1024 * 1024 - count) return emptyList()
        output.write(buffer, 0, count)
    }
    val data = output.toByteArray()
    fun u8(at: Int): Int = data[at].toInt() and 255
    fun u16(at: Int): Int = u8(at) or (u8(at + 1) shl 8)
    fun u32(at: Int): Int = (u16(at) or (u16(at + 2) shl 16)).also { require(it >= 0) }
    fun advance(at: Int, amount: Long): Int = (at.toLong() + amount).also {
        require(at >= 0 && amount >= 0 && it <= data.size)
    }.toInt()
    fun name(at: Int, length: Int): String {
        advance(at, length.toLong())
        return String(data, at, length, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
    }
    fun magic(at: Int, value: String) = at >= 0 && data.size - at >= value.length &&
        value.indices.all { data[at + it].toInt() == value[it].code }
    return runCatching {
        buildList {
            when {
                magic(0, "Extended Module: ") -> {
                    require(u16(58) == 0x104)
                    var at = advance(60, u32(60).toLong())
                    repeat(u16(70).also { require(it <= 256) }) {
                        val header = u32(at)
                        require(header >= 9)
                        at = advance(advance(at, header.toLong()), u16(at + 7).toLong())
                    }
                    repeat(u16(72).also { require(it <= 256) }) {
                        val header = u32(at)
                        require(header >= 29)
                        add(name(at + 4, 22))
                        val count = u16(at + 27)
                        require(count <= 256)
                        val next = advance(at, header.toLong())
                        if (count == 0) {
                            at = next
                        } else {
                            require(header >= 33)
                            val size = u32(at + 29)
                            require(size >= 40)
                            var end = advance(next, size.toLong() * count)
                            repeat(count) { index ->
                                val sample = advance(next, size.toLong() * index)
                                add(name(sample + 18, 22))
                                end = advance(end, u32(sample).toLong())
                            }
                            at = end
                        }
                    }
                }

                magic(44, "SCRM") -> {
                    val orders = u16(32)
                    val count = u16(34)
                    require(orders <= 256 && count <= 256)
                    repeat(count) {
                        val at = u16(96 + orders + 2 * it) * 16
                        if (at > 0 && u8(at) != 0) add(name(at + 48, 28))
                    }
                }

                magic(0, "IMPM") -> {
                    val orders = u16(32)
                    val instruments = u16(34)
                    val samples = u16(36)
                    require(orders <= 256 && instruments <= 256 && samples <= 256)
                    repeat(instruments + samples) {
                        val at = u32(192 + orders + 4 * it)
                        if (magic(
                                at,
                                if (it <
                                    instruments
                                ) {
                                    "IMPI"
                                } else {
                                    "IMPS"
                                }
                            )
                        ) {
                            add(name(at + 32 - if (it < instruments) 0 else 12, 26))
                        }
                    }
                }

                data.size >= 1084 -> {
                    val signature = name(1080, 4)
                    require(
                        signature in setOf("M.K.", "M!K!", "FLT4", "4CHN") ||
                            signature.matches(Regex("[1-9][0-9]?CH(N)?"))
                    )
                    repeat(31) { add(name(20 + it * 30, 22)) }
                }
            }
        }.filter { it.isNotBlank() }.distinct().take(512)
    }.getOrDefault(emptyList())
}
