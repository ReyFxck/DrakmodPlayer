package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream

/** FastTracker II XM 1.04 with variable-length patterns and one PCM sample per instrument. */
object XmExporter {
    fun encode(project: TrackerProject): ByteArray {
        require(project.customSamples.all { it.channels == 1 }) { "XM cannot preserve stereo PCM" }
        val events = nativeEvents(project, TrackerFormat.XM)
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
            val rows = project.patterns[pattern].rowCount
            val cells = events[pattern]
            out.le(9, 4)
            out.write(0)
            out.le(rows, 2)
            out.le(cells.size * 5, 2)
            cells.forEach { event ->
                out.write(
                    when {
                        event.note == KEY_OFF_NOTE -> 97
                        event.note < 0 -> 0
                        else -> pitchSemitone(event.note) + 37
                    }
                )
                out.write(event.sample)
                out.write(if (event.volume >= 0) 0x10 + event.volume else 0)
                out.write(event.effect and 255)
                out.write(event.parameter)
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
                val settings = project.customSamples.getOrNull(index - project.factoryCount)
                    ?.xmSettings ?: XmInstrumentSettings()
                repeat(96) { out.write(0) }
                listOf(settings.volume, settings.pan).forEach { envelope ->
                    repeat(12) { point ->
                        val value = envelope.points.getOrNull(point)
                        out.le(value?.tick ?: 0, 2)
                        out.le(value?.value ?: 0, 2)
                    }
                }
                out.write(settings.volume.points.size)
                out.write(settings.pan.points.size)
                listOf(settings.volume, settings.pan).forEach { envelope ->
                    out.write(envelope.sustain.coerceAtLeast(0))
                    out.write(envelope.loopStart.coerceAtLeast(0))
                    out.write(envelope.loopEnd.coerceAtLeast(0))
                }
                out.write(settings.volume.flags)
                out.write(settings.pan.flags)
                out.write(settings.vibratoType)
                out.write(settings.vibratoSweep)
                out.write(settings.vibratoDepth)
                out.write(settings.vibratoRate)
                out.le(settings.fadeout, 2)
                repeat(22) { out.write(0) }
                val stride = sample.bitsPerSample / 8
                out.le(sample.nativeData.size, 4)
                out.le(if (sample.loop) sample.loopStart * stride else 0, 4)
                out.le(if (sample.loop) (sample.loopEnd - sample.loopStart) * stride else 0, 4)
                out.write(
                    if (project.instrumentMuted(index)) 0 else project.instrumentVolume(index)
                )
                out.write((sample.finetune * 16) and 255)
                out.write((if (sample.loop) 1 else 0) or (if (stride == 2) 16 else 0))
                out.write(settings.panning)
                out.write(settings.relativeNote and 255)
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
