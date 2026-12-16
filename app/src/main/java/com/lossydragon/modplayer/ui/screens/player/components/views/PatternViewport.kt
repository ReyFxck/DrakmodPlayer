package com.lossydragon.modplayer.ui.screens.player.components.views

/** Layout math shared by the fit-to-width note overview and horizontal scrolling. */
internal object PatternViewport {
    fun channelWidth(viewport: Float, rowNumberWidth: Float, channels: Int): Float =
        if (channels > 0) ((viewport - rowNumberWidth) / channels).coerceAtLeast(0f) else 0f

    fun detailLineCount(stacked: Boolean, secondary: Boolean): Int =
        if (!stacked) {
            1
        } else if (secondary) {
            4
        } else {
            3
        }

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
