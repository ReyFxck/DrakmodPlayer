package com.lossydragon.modplayer.player

import com.lossydragon.modplayer.composer.ModExporter
import com.lossydragon.modplayer.composer.NativePatternFile
import com.lossydragon.modplayer.composer.TrackerFormat
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/** Structural statistics of the user's local module, not a recording or a key classifier. */
internal data class MusicalProfile(
    val format: String,
    val channels: Int,
    val patterns: Int,
    val rows: Int,
    val notes: Int,
    val instruments: Int,
    val chordRows: Int,
    val pitches: List<Int>,
    val rhythm: List<Int>,
    val intervals: List<Int>,
    val patternHashes: List<String>,
    val samples: Set<String>,
    val truncated: Boolean
) {
    val density: Double get() = notes.toDouble() / rows.coerceAtLeast(1)

    fun similarity(other: MusicalProfile): Int {
        if (notes == 0 || other.notes == 0) return 0
        fun overlap(a: List<Int>, b: List<Int>): Double {
            val sumA = a.sum().toDouble()
            val sumB = b.sum().toDouble()
            if (sumA == 0.0 || sumB == 0.0) return 0.0
            return a.indices.sumOf { minOf(a[it] / sumA, b[it] / sumB) }
        }
        val rhythmScore = overlap(rhythm, other.rhythm)
        val pitchScore = overlap(pitches, other.pitches)
        val intervalScore = overlap(intervals, other.intervals)
        val densityScore = 1.0 - abs(density - other.density) /
            maxOf(density, other.density, 0.01)
        val instrumentScore = minOf(instruments, other.instruments).toDouble() /
            maxOf(instruments, other.instruments, 1)
        val score = pitchScore * 0.30 + rhythmScore * 0.30 + intervalScore * 0.20 +
            densityScore * 0.15 + instrumentScore * 0.05
        return (score * 100).roundToInt().coerceIn(0, 100)
    }
}

internal object ModuleProfiles {
    private const val MAX_CELLS = 1_048_576

    fun analyse(bytes: ByteArray): MusicalProfile {
        require(bytes.size <= NativePatternFile.MAX_FILE)
        val header = TrackerTitle.inspect(bytes)
        val native = if (header.format == TrackerFormat.MOD) null else NativePatternFile.open(bytes)
        val channels = native?.channels ?: header.channels
        val patterns = native?.patternCount ?: header.patterns
        val pitches = IntArray(12)
        val rhythm = IntArray(16)
        val intervals = IntArray(13)
        val instruments = mutableSetOf<Int>()
        val hashes = mutableListOf<String>()
        var rows = 0
        var notes = 0
        var chordRows = 0
        var cells = 0
        for (patternIndex in 0 until patterns) {
            val pattern = native?.pattern(patternIndex)
            val count = pattern?.rows ?: 64
            if (count * channels > MAX_CELLS - cells) break
            cells += count * channels
            val last = IntArray(channels) { -1 }
            val digest = MessageDigest.getInstance("SHA-256")
            for (row in 0 until count) {
                val chord = mutableSetOf<Int>()
                for (channel in 0 until channels) {
                    val note: Int
                    val instrument: Int
                    if (pattern != null) {
                        val cell = pattern.cell(row, channel)
                        val raw = cell.note ?: -1
                        note = when (header.format) {
                            TrackerFormat.XM -> if (raw in 1..96) raw - 1 else -1

                            TrackerFormat.IT -> if (raw in 0..119) raw else -1

                            TrackerFormat.S3M -> if (raw >= 0 && raw % 16 < 12 && raw / 16 < 10) {
                                raw / 16 * 12 + raw % 16
                            } else {
                                -1
                            }

                            else -> -1
                        }
                        instrument = cell.instrument ?: 0
                        digest.update(if (cell.note == null) 0.toByte() else 1.toByte())
                        digest.update(raw.toByte())
                        digest.update(instrument.toByte())
                        digest.update(if (cell.volume == null) 0.toByte() else 1.toByte())
                        digest.update((cell.volume ?: 0).toByte())
                        digest.update(if (cell.command == null) 0.toByte() else 1.toByte())
                        digest.update((cell.command ?: 0).toByte())
                        digest.update((cell.parameter ?: 0).toByte())
                    } else {
                        val cellIndex = (patternIndex * 64 + row) * channels + channel
                        val pos = 1084 + cellIndex * 4
                        val a = bytes[pos].toInt() and 255
                        val b = bytes[pos + 1].toInt() and 255
                        val c = bytes[pos + 2].toInt() and 255
                        val period = ((a and 15) shl 8) or b
                        note = ModExporter.periods.indexOf(period)
                        instrument = (a and 240) or (c shr 4)
                        digest.update(bytes, pos, 4)
                    }
                    if (instrument > 0) instruments.add(instrument)
                    if (note >= 0) {
                        notes++
                        pitches[note % 12]++
                        rhythm[row % 16]++
                        chord.add(note % 12)
                        if (last[channel] >= 0) {
                            intervals[abs(note - last[channel]).coerceAtMost(12)]++
                        }
                        last[channel] = note
                    }
                }
                if (chord.size >= 3) chordRows++
            }
            rows += count
            hashes.add(digest.digest().joinToString("") { "%02x".format(it) })
        }
        return MusicalProfile(
            header.format.name,
            channels,
            patterns,
            rows,
            notes,
            instruments.size,
            chordRows,
            pitches.toList(),
            rhythm.toList(),
            intervals.toList(),
            hashes,
            SampleFingerprints.decode(bytes).toSet(),
            hashes.size != patterns
        )
    }
}

/** Fixed-width title field; changes a copy and leaves every other byte untouched. */
internal data class TrackerTitle(
    val format: TrackerFormat,
    val title: String,
    val channels: Int,
    val patterns: Int,
    val offset: Int,
    val length: Int
) {
    fun rename(bytes: ByteArray, value: String): ByteArray {
        require(inspect(bytes) == this) { "Module changed" }
        require(value.length <= length && value.all { it.code in 32..126 }) {
            "Use up to $length printable ASCII characters"
        }
        return bytes.copyOf().apply {
            fill(0, offset, offset + length)
            value.toByteArray(Charsets.US_ASCII).copyInto(this, offset)
        }
    }

    companion object {
        fun inspect(bytes: ByteArray): TrackerTitle {
            fun matches(offset: Int, value: String) =
                offset + value.length <= bytes.size &&
                    bytes.copyOfRange(offset, offset + value.length).decodeToString() == value
            fun word(offset: Int) =
                (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)
            val format: TrackerFormat
            val offset: Int
            val length: Int
            val channels: Int
            val patterns: Int
            when {
                matches(0, "Extended Module: ") -> {
                    require(bytes.size >= 336 && word(58) == 0x104)
                    format = TrackerFormat.XM
                    offset = 17
                    length = 20
                    channels = word(68)
                    patterns = word(70)
                }

                matches(0, "IMPM") -> {
                    require(bytes.size >= 192)
                    format = TrackerFormat.IT
                    offset = 4
                    length = 26
                    channels = 64
                    patterns = word(38)
                }

                matches(44, "SCRM") -> {
                    require(bytes.size >= 96)
                    format = TrackerFormat.S3M
                    offset = 0
                    length = 28
                    channels = 32
                    patterns = word(36)
                }

                else -> {
                    require(bytes.size >= 1084)
                    val magic = bytes.copyOfRange(1080, 1084).decodeToString()
                    channels = when {
                        magic in setOf("M.K.", "M!K!", "FLT4", "4CHN") -> 4
                        magic.endsWith("CHN") -> magic.take(1).toIntOrNull() ?: 0
                        magic.endsWith("CH") -> magic.take(2).toIntOrNull() ?: 0
                        else -> 0
                    }
                    require(channels in 1..64) { "Unsupported module" }
                    val orders = bytes[950].toInt() and 255
                    require(orders in 1..128)
                    patterns = (0 until orders).maxOf { bytes[952 + it].toInt() and 255 } + 1
                    require(1084L + patterns * 64L * channels * 4 <= bytes.size)
                    format = TrackerFormat.MOD
                    offset = 0
                    length = 20
                }
            }
            require(channels in 1..64 && patterns in 1..256)
            val title = bytes.copyOfRange(offset, offset + length)
                .takeWhile { it != 0.toByte() }.toByteArray().decodeToString().trimEnd()
            return TrackerTitle(format, title, channels, patterns, offset, length)
        }
    }
}
