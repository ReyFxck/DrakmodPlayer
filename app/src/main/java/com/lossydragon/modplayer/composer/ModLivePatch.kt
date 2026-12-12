package com.lossydragon.modplayer.composer

/** Safe in-place MOD changes: no structural edit, sample change or timing/FX conversion. */
internal object ModLivePatch {
    data class Patch(val cells: IntArray, val bytes: ByteArray)

    fun build(previous: TrackerProject, current: TrackerProject): Patch? {
        if (previous.format != TrackerFormat.MOD || current.format != TrackerFormat.MOD ||
            previous.importedModule || current.importedModule ||
            previous.channelCount != current.channelCount ||
            previous.instrumentCount != current.instrumentCount ||
            previous.patterns.size != current.patterns.size ||
            previous.copy(patterns = current.patterns) != current
        ) {
            return null
        }
        val before = ModExporter.encode(previous)
        val after = ModExporter.encode(current)
        val count = (current.order.max() + 1) * TRACK_ROWS * current.channelCount
        val end = 1084 + count * 4
        if (before.size != after.size ||
            !(0 until 1084).all { before[it] == after[it] } ||
            !(end until before.size).all { before[it] == after[it] }
        ) {
            return null
        }
        val changes = ArrayList<Int>()
        repeat(count) { cell ->
            val offset = 1084 + cell * 4
            if ((0..3).all { before[offset + it] == after[offset + it] }) return@repeat
            if (changes.size >= 512) return null // avoid a long pause for bulk operations
            val oldFx = before[offset + 2].toInt() and 15
            val newFx = after[offset + 2].toInt() and 15
            if (oldFx !in listOf(0, 12) || newFx !in listOf(0, 12)) return null
            val oldArpeggio = oldFx == 0 && before[offset + 3].toInt() != 0
            val newArpeggio = newFx == 0 && after[offset + 3].toInt() != 0
            if (oldArpeggio || newArpeggio) return null
            var packed = 0
            repeat(4) { packed = (packed shl 8) or (after[offset + it].toInt() and 255) }
            changes.add(cell)
            changes.add(packed)
        }
        return Patch(changes.toIntArray(), after)
    }
}
