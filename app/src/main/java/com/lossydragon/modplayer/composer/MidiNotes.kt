package com.lossydragon.modplayer.composer

/** MIDI 1.0 running-status decoder; only note events affect the editor. */
internal class MidiNotes(private val event: (Int, Boolean) -> Unit) {
    private var status = 0
    private var first = -1

    fun accept(bytes: ByteArray, offset: Int, count: Int) {
        for (i in offset until offset + count) {
            val byte = bytes[i].toInt() and 255
            if (byte >= 0xf8) continue
            if (byte >= 0x80) {
                status = if (byte < 0xf0) byte else 0
                first = -1
                continue
            }
            val type = status and 0xf0
            if (type == 0xc0 || type == 0xd0 || status == 0) continue
            if (first < 0) {
                first = byte
            } else {
                if (type == 0x80 || type == 0x90) {
                    val note = first - 48
                    if (note in -48..79) event(encodePitch(note), type == 0x90 && byte > 0)
                }
                first = -1
            }
        }
    }
}
