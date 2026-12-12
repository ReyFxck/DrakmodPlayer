package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream

/** FastTracker II XM 1.04 with 64-row patterns and one signed 8-bit sample per instrument. */
object XmExporter {
    fun encode(project: TrackerProject): ByteArray {
        // Reuse validated MOD event semantics, including tempo, sample memory and empty-row cuts.
        val mod = ModExporter.encode(project, includeVolumes = false)
        val channels = project.channelCount
        val patternCount = project.order.max() + 1
        val instruments = ModExporter.allInstruments(project)
        val out = ByteArrayOutputStream()
        out.ascii("Extended Module: ", 17)
        out.ascii(project.name, 20)
        out.write(0x1a)
        out.ascii("DrakTracker", 20)
        out.le(0x0104, 2)
        out.le(276, 4)
        out.le(project.order.size, 2)
        out.le(project.restartPosition.takeIf { it in project.order.indices } ?: 0, 2)
        out.le(channels, 2)
        out.le(patternCount, 2)
        out.le(instruments.size, 2)
        out.le(if (project.xmLinearFrequency) 1 else 0, 2)
        out.le(project.initialSpeed, 2)
        out.le(project.bpm, 2)
        repeat(256) { out.write(project.order.getOrElse(it) { 0 }) }
        repeat(patternCount) { pattern ->
            val cells = TRACK_ROWS * channels
            out.le(9, 4)
            out.write(0)
            out.le(TRACK_ROWS, 2)
            out.le(cells * 5, 2)
            repeat(cells) { cell ->
                val offset = 1084 + (pattern * cells + cell) * 4
                val a = mod[offset].toInt() and 255
                val b = mod[offset + 1].toInt() and 255
                val c = mod[offset + 2].toInt() and 255
                val d = mod[offset + 3].toInt() and 255
                val period = ((a and 15) shl 8) or b
                val note = if (period == 0) 0 else ModExporter.periods.indexOf(period) + 37
                out.write(note)
                out.write((a and 0xf0) or (c shr 4))
                val volume = project.patterns[pattern].volume(cell / channels, cell % channels)
                out.write(if (volume >= 0) 0x10 + volume else 0)
                out.write(c and 15)
                out.write(d)
            }
        }
        instruments.forEachIndexed { index, sample ->
            if (sample.data.isEmpty()) {
                out.le(29, 4)
                out.ascii(sample.name, 22)
                out.write(0)
                out.le(0, 2)
            } else {
                out.le(263, 4)
                out.ascii(sample.name, 22)
                out.write(0)
                out.le(1, 2)
                out.le(40, 4)
                repeat(230) { out.write(0) }
                val stride = sample.bitsPerSample / 8
                out.le(sample.nativeData.size, 4)
                out.le(if (sample.loop) sample.loopStart * stride else 0, 4)
                out.le(if (sample.loop) (sample.loopEnd - sample.loopStart) * stride else 0, 4)
                out.write(
                    if (project.instrumentMuted(index)) 0 else project.instrumentVolume(index)
                )
                out.write((sample.finetune * 16) and 255)
                out.write((if (sample.loop) 1 else 0) or (if (stride == 2) 16 else 0))
                out.write(128)
                out.write(0)
                out.write(0)
                out.ascii(sample.name, 22)
                var previous = 0
                repeat(sample.data.size) { index ->
                    val value = if (stride == 1) {
                        sample.nativeData[index].toInt() and 255
                    } else {
                        (sample.nativeData[index * 2].toInt() and 255) or
                            ((sample.nativeData[index * 2 + 1].toInt() and 255) shl 8)
                    }
                    out.le(value - previous, stride)
                    previous = value
                }
            }
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.le(value: Int, count: Int) {
        repeat(count) { write(value ushr (it * 8) and 255) }
    }

    private fun ByteArrayOutputStream.ascii(value: String, count: Int) {
        repeat(count) { index ->
            write(value.getOrNull(index)?.code?.takeIf { it in 32..126 } ?: 0)
        }
    }
}
