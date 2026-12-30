package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream

/** FastTracker II XM 1.04 with variable-length patterns and one PCM sample per instrument. */
object XmExporter {
    fun encode(project: TrackerProject): ByteArray {
        require(project.customSamples.all { it.channels == 1 }) { "XM cannot preserve stereo PCM" }
        val events = nativeEvents(project, TrackerFormat.XM)
        val channels = project.channelCount
        require(channels <= TrackerFormat.XM.maxEditableChannels) {
            "XM supports up to 32 channels"
        }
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
            val custom = project.customSamples.getOrNull(index - project.factoryCount)
            val settings = custom?.xmSettings ?: XmInstrumentSettings()
            val layers = settings.layers.map { it.asset }
            if (sample.data.isEmpty() && layers.isEmpty()) {
                out.le(29, 4)
                out.ascii(sample.name, 22)
                out.write(0)
                out.le(0, 2)
            } else {
                out.le(263, 4)
                out.ascii(sample.name, 22)
                out.write(0)
                out.le(1 + layers.size, 2)
                out.le(40, 4)
                settings.keymap.forEach(out::write)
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

                val primaryVolume = if (project.instrumentMuted(index)) {
                    0
                } else {
                    project.instrumentVolume(index)
                }
                out.sampleHeader(sample, primaryVolume, settings)
                val nativeLayers = layers.map { layer ->
                    ModExporter.Instrument(
                        name = layer.name,
                        data = if (layer.emptySlot) ByteArray(0) else layer.pcm,
                        loop = layer.loopEnabled && !layer.emptySlot,
                        loopStart = layer.loopStart,
                        loopEnd = layer.loopEnd,
                        finetune = layer.finetune,
                        nativeData = if (layer.emptySlot) ByteArray(0) else layer.nativePcm,
                        bitsPerSample = layer.bitsPerSample,
                    )
                }
                nativeLayers.forEachIndexed { i, layer ->
                    val asset = layers[i]
                    out.sampleHeader(
                        layer,
                        if (project.instrumentMuted(index)) 0 else asset.volume,
                        asset.xmSettings,
                    )
                }
                out.sampleData(sample)
                nativeLayers.forEach { out.sampleData(it) }
            }
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.sampleHeader(
        sample: ModExporter.Instrument,
        volume: Int,
        settings: XmInstrumentSettings
    ) {
        val stride = sample.bitsPerSample / 8
        le(sample.nativeData.size, 4)
        le(if (sample.loop) sample.loopStart * stride else 0, 4)
        le(if (sample.loop) (sample.loopEnd - sample.loopStart) * stride else 0, 4)
        write(volume)
        write((sample.finetune * 16) and 255)
        write((if (sample.loop) 1 else 0) or (if (stride == 2) 16 else 0))
        write(settings.panning)
        write(settings.relativeNote and 255)
        write(0)
        ascii(sample.name, 22)
    }

    private fun ByteArrayOutputStream.sampleData(sample: ModExporter.Instrument) {
        val stride = sample.bitsPerSample / 8
        var previous = 0
        repeat(sample.data.size) { index ->
            val value = if (stride == 1) {
                sample.nativeData[index].toInt() and 255
            } else {
                (sample.nativeData[index * 2].toInt() and 255) or
                    ((sample.nativeData[index * 2 + 1].toInt() and 255) shl 8)
            }
            le(value - previous, stride)
            previous = value
        }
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
