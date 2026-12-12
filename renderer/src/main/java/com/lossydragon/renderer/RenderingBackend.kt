package com.lossydragon.renderer

enum class RenderingBackend(val id: Int) {
    INVALID(-1),
    OPENMPT(0),
    LIBXMP(1),
    ;

    /** Keep the selected decoder first, but allow every bundled decoder to try the file. */
    fun playbackOrder(): List<RenderingBackend> =
        if (this == LIBXMP) listOf(LIBXMP, OPENMPT) else listOf(OPENMPT, LIBXMP)

    companion object {
        fun fromId(id: Int): RenderingBackend = entries.firstOrNull { it.id == id } ?: OPENMPT
    }
}
