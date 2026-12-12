package com.lossydragon.modplayer.composer

import kotlinx.serialization.Serializable

@Serializable
data class XmEnvelopePoint(val tick: Int, val value: Int) {
    init {
        require(tick in 0..65535 && value in 0..64)
    }
}

@Serializable
data class XmEnvelope(
    val points: List<XmEnvelopePoint> = emptyList(),
    val enabled: Boolean = false,
    val sustain: Int = -1,
    val loopStart: Int = -1,
    val loopEnd: Int = -1
) {
    init {
        require(points.size <= 12)
        require(points.zipWithNext().all { (a, b) -> a.tick < b.tick })
        require(!enabled || points.isNotEmpty())
        require(sustain == -1 || sustain in points.indices)
        require((loopStart == -1 && loopEnd == -1) ||
            (loopStart in points.indices && loopEnd in loopStart until points.size))
    }

    val flags: Int get() = (if (enabled) 1 else 0) or
        (if (sustain >= 0) 2 else 0) or (if (loopStart >= 0) 4 else 0)
}

@Serializable
data class XmInstrumentSettings(
    val volume: XmEnvelope = XmEnvelope(),
    val pan: XmEnvelope = XmEnvelope(),
    val fadeout: Int = 0,
    val vibratoType: Int = 0,
    val vibratoSweep: Int = 0,
    val vibratoDepth: Int = 0,
    val vibratoRate: Int = 0,
    val panning: Int = 128,
    val relativeNote: Int = 0
) {
    init {
        require(fadeout in 0..65535)
        require(vibratoType in 0..3 && vibratoSweep in 0..255)
        require(vibratoDepth in 0..15 && vibratoRate in 0..63)
        require(panning in 0..255 && relativeNote in -96..95)
    }
}
