package com.lossydragon.modplayer.ui.screens.player.components.views

/** Layout math shared by the fit-to-width note overview and horizontal scrolling. */
internal object PatternViewport {
    fun channelWidth(viewport: Float, rowNumberWidth: Float, channels: Int): Float =
        if (channels > 0) ((viewport - rowNumberWidth) / channels).coerceAtLeast(0f) else 0f

    data class FitPlan(val scale: Float, val lines: Int)

    /** A uniform fit, with a fixed two-line compact layout independent of pattern contents. */
    fun fitPlan(
        width: Float,
        details: Boolean,
        noteWidth: Float,
        compactWidth: Float,
        fullWidth: Float
    ): FitPlan {
        val available = (width - 2f).coerceAtLeast(1f)
        val lines = if (details && available < fullWidth * 0.72f) 2 else 1
        val required = when {
            !details -> noteWidth
            lines == 2 -> compactWidth
            else -> fullWidth
        }
        return FitPlan((available / required.coerceAtLeast(1f)).coerceIn(0.05f, 1f), lines)
    }

    fun rowOffset(
        row: Int,
        rows: Int,
        rowHeight: Float,
        viewportHeight: Float,
        userOffset: Float
    ): Float {
        val minimum = (viewportHeight - rows * rowHeight).coerceAtMost(0f)
        val centered = viewportHeight / 2f - (row + 0.5f) * rowHeight + userOffset
        return centered.coerceIn(minimum, 0f)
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
