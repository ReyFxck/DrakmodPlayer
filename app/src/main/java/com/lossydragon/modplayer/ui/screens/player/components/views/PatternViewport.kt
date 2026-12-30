package com.lossydragon.modplayer.ui.screens.player.components.views

/** Layout math shared by the fit-to-width note overview and horizontal scrolling. */
internal object PatternViewport {
    fun channelWidth(viewport: Float, rowNumberWidth: Float, channels: Int): Float =
        if (channels > 0) ((viewport - rowNumberWidth) / channels).coerceAtLeast(0f) else 0f

    /** Scale both axes together, including the row-number gutter. */
    fun uniformScale(viewport: Float, logicalWidth: Float): Float =
        if (viewport > 0f && logicalWidth > 0f) {
            (viewport / logicalWidth).coerceAtMost(1f)
        } else {
            0f
        }

    /** The blank space at pattern edges keeps the active row stationary. */
    fun rowOffset(row: Int, rowHeight: Float, viewportHeight: Float): Float =
        viewportHeight / 2f - (row + 0.5f) * rowHeight

    fun clampOffset(
        offset: Float,
        viewport: Float,
        rowNumberWidth: Float,
        channelWidth: Float,
        channels: Int
    ): Float {
        val min = (viewport - rowNumberWidth - channelWidth * channels).coerceAtMost(0f)
        return offset.coerceIn(min, 0f)
    }
}

/** Fixed field positions prevent effects drifting when an octave uses two digits. */
internal data class PatternCellGeometry(
    val noteWidth: Float,
    val instrumentWidth: Float,
    val effectWidth: Float,
    val gap: Float,
    val hasSecondary: Boolean
) {
    val instrumentX = noteWidth + gap
    val effectX = instrumentX + instrumentWidth + gap
    val secondaryX = effectX + effectWidth + gap
    val width = if (hasSecondary) secondaryX + effectWidth else effectX + effectWidth
}
