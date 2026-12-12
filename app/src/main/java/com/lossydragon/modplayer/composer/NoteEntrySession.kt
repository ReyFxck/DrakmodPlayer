package com.lossydragon.modplayer.composer

/** One physical key gesture anchors its notes to the cursor at the first press. */
internal class NoteEntrySession {
    data class Cursor(
        val pattern: Int,
        val row: Int,
        val channel: Int,
        val revision: Int
    )

    private val held = mutableSetOf<Int>()
    private var anchor: Cursor? = null
    private var written = 0

    fun press(pitch: Int, cursor: Cursor, channels: Int, record: Boolean): Cursor? {
        if (held.isEmpty()) {
            anchor = cursor
            written = 0
        }
        if (!held.add(pitch)) return null
        val start = anchor ?: return null
        if (!record || start != cursor || start.channel + written >= channels) return null
        return start.copy(channel = start.channel + written++)
    }

    /** Advance only once, after the last key, and never override a manual selection. */
    fun release(pitch: Int, cursor: Cursor, step: Int, rows: Int): Int? {
        if (!held.remove(pitch) || held.isNotEmpty()) return null
        val start = anchor
        anchor = null
        val advance = written > 0 && start == cursor
        written = 0
        return if (advance) (cursor.row + step).coerceIn(0, rows - 1) else null
    }
}
