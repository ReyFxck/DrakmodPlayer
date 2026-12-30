package com.lossydragon.renderer

enum class RenderingBackend(val id: Int) {
    INVALID(-1),
    OPENMPT(0),
    LIBXMP(1),
    LEGACY(2)
    ;

    /** Keep the selected decoder first, but allow every bundled decoder to try the file. */
    fun playbackOrder(extension: String = ""): List<RenderingBackend> {
        val standard = if (this == LIBXMP) listOf(LIBXMP, OPENMPT) else listOf(OPENMPT, LIBXMP)
        return if (extension.lowercase().trimStart('.') in setOf("ahx", "hvl", "mus") ||
            this == LEGACY
        ) {
            listOf(LEGACY) + standard
        } else {
            standard + LEGACY
        }
    }

    companion object {
        fun fromId(id: Int): RenderingBackend = entries.firstOrNull { it.id == id } ?: OPENMPT
    }
}
