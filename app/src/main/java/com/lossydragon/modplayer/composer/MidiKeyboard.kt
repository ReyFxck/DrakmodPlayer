package com.lossydragon.modplayer.composer

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper

/** Explicit foreground MIDI input connection; the editor closes it when left. */
internal class MidiKeyboard(context: Context) {
    private val manager = context.getSystemService(MidiManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var device: MidiDevice? = null
    private var port: MidiOutputPort? = null
    private var generation = 0
    private val held = mutableSetOf<Int>()
    private var release: ((Int, Boolean) -> Unit)? = null

    @Suppress("DEPRECATION")
    fun connect(event: (Int, Boolean) -> Unit, result: (Boolean) -> Unit) {
        close()
        val service = manager
        val candidate = service?.devices?.firstOrNull { it.outputPortCount > 0 }
        if (service == null || candidate == null) {
            result(false)
            return
        }
        val token = generation
        service.openDevice(candidate, { opened ->
            if (token != generation) {
                opened?.close()
            } else if (opened == null) {
                result(false)
            } else {
                val output = opened.openOutputPort(0)
                if (output == null) {
                    opened.close()
                    result(false)
                } else {
                    device = opened
                    port = output
                    release = event
                    val decoder = MidiNotes { note, pressed ->
                        handler.post {
                            if (token == generation) {
                                if (pressed) held.add(note) else held.remove(note)
                                event(note, pressed)
                            }
                        }
                    }
                    output.connect(object : MidiReceiver() {
                        override fun onSend(
                            msg: ByteArray,
                            offset: Int,
                            count: Int,
                            timestamp: Long
                        ) {
                            decoder.accept(msg, offset, count)
                        }
                    })
                    result(true)
                }
            }
        }, handler)
    }

    fun close() {
        generation++
        held.forEach { release?.invoke(it, false) }
        held.clear()
        release = null
        runCatching { port?.close() }
        runCatching { device?.close() }
        port = null
        device = null
    }
}
