package com.lossydragon.modplayer.player

import java.io.InputStream

/** Only formats with a documented, fixed header/order table. Unsupported containers are not guessed. */
internal fun readModuleOrders(input: InputStream): List<Int>? {
    val data = ByteArray(1084)
    var length = 0
    while (length < data.size) {
        val read = input.read(data, length, data.size - length)
        if (read <= 0) break
        length += read
    }
    fun u8(at: Int) = data[at].toInt() and 255
    fun u16(at: Int) = u8(at) or (u8(at + 1) shl 8)
    fun matches(at: Int, value: String) =
        length >= at + value.length && value.indices.all { data[at + it].toInt() == value[it].code }

    fun orders(start: Int, count: Int, max: Int, markers: Boolean): List<Int>? {
        if (count !in 1..max || start + count > length) return null
        val values = (start until start + count).map(::u8)
        // Keep the original positions of separators and end markers for S3M/IT.
        return if (markers) {
            values.map { value -> if (value >= 254) 253 - value else value }
        } else {
            values
        }
    }
    return when {
        matches(0, "Extended Module: ") && length >= 80 -> orders(80, u16(64), 256, false)

        matches(44, "SCRM") && length >= 96 -> orders(96, u16(32), 256, true)

        matches(0, "IMPM") && length >= 192 -> orders(192, u16(32), 256, true)

        length >= 1084 -> {
            val magic = String(data, 1080, 4, Charsets.US_ASCII)
            if (magic in setOf("M.K.", "M!K!", "FLT4", "4CHN", "6CHN", "8CHN") ||
                magic.matches(Regex("[1-9][0-9]?CH(N)?"))
            ) {
                orders(952, u8(950), 128, false)
            } else {
                null
            }
        }

        else -> null
    }
}
